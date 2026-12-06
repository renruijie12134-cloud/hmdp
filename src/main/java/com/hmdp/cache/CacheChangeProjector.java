package com.hmdp.cache;

import com.alibaba.otter.canal.protocol.CanalEntry;
import com.google.protobuf.InvalidProtocolBufferException;
import com.hmdp.entity.Shop;
import com.hmdp.entity.Voucher;
import com.hmdp.service.IShopService;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.CacheClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
// 把数据库行变更转换成缓存失效操作，覆盖店铺详情、分类与券目录等相关缓存。
/*
* | 表 | 当前处理方式 |
| `tb_shop` | 失效店铺详情；非删除事件再查询当前数据库重建 |
| `tb_voucher` | 失效券元数据、旧新店铺的券列表；非删除事件重建券元数据 |
| `tb_seckill_voucher` | 不把数据库库存直接覆盖到 Redis 秒杀执行库存 |
* 这个项目不仅删除缓存，店铺和券元数据还会主动尝试从当前数据库重新加载。
* */
public class CacheChangeProjector {
  /*
  Canal 告诉它“哪张表、哪一行发生了变化”，它把这个消息翻译成“哪些缓存应该失效，哪些数据需要重新加载”。
  */
  private static final Set<String> WATCHED_TABLES = // 只关注三张表
      Collections.unmodifiableSet(
          new HashSet<>(Arrays.asList("tb_shop", "tb_voucher", "tb_seckill_voucher")));
          // 注意：在关注名单里，不代表一定会修改缓存。 后面你会看到，秒杀表虽然通过筛选，但不会在这里覆盖 Redis 执行库存。
  // 两个 TTL 常量：重建缓存时用多久
  private static final long CDC_SHOP_TTL_MINUTES = 20;  // 店铺缓存通过这条 CDC 路径重建时，基础有效期是 20 分钟。
  private static final long VOUCHER_METADATA_TTL_MINUTES = 10;// 券元数据缓存重建时，基础有效期是 10 分钟。

  private final CacheClient cache;  // 负责操作缓存
  private final ObjectProvider<IShopService> shopServiceProvider; // 负责在需要时取得店铺 Service
  private final ObjectProvider<IVoucherService> voucherServiceProvider; // 负责在需要时取得优惠券 Service
  private final MeterRegistry metrics; //  负责记录监控数据

  @Value("${hmdp.cdc.schema:hmdp}")
  private String schema;  // 读取要监听的数据库名称，没配置时默认是 hmdp

  public CacheChangeProjector(
      CacheClient cache,
      ObjectProvider<IShopService> shopServiceProvider,
      ObjectProvider<IVoucherService> voucherServiceProvider,
      MeterRegistry metrics) {
    this.cache = cache;
    this.shopServiceProvider = shopServiceProvider;
    this.voucherServiceProvider = voucherServiceProvider;
    this.metrics = metrics;
  }

  public boolean isRelevantEntry(CanalEntry.Entry entry) {
    // 判断这个事件归不归我管
    return entry.getEntryType() == CanalEntry.EntryType.ROWDATA   // 是承载表变更内容的条目
        && schema.equals(entry.getHeader().getSchemaName())  // 来自我们关注的数据库
        && WATCHED_TABLES.contains(entry.getHeader().getTableName());  // 	来自三张目标表之一
  }

  /**
   * 仅处理指定数据库和表的变更，失效相关元数据缓存并按需回源。
   *
   * <p>活动执行库存和购买资格由秒杀流程维护，CDC 不用数据库快照覆盖 Redis 执行状态。
   */
  public void projectEntryChanges(CanalEntry.Entry entry) throws InvalidProtocolBufferException {
    // 处理一个事件的入口
    log.debug(
        "CDC entry: {} {}.{} type={}",
        entry.getEntryType(),
        entry.getHeader().getSchemaName(),
        entry.getHeader().getTableName(),
        entry.getHeader().getEventType());
    if (!isRelevantEntry(entry)) {
      // 不归这个类管的事件，直接结束，不操作缓存。
      return;
    }
    // 归这个类管的事件
    //  取得表名。
    String table = entry.getHeader().getTableName();
    // 把消息正文解析成 RowChange 对象。`entry.getStoreValue()` 中存的是序列化后的字节，需要解析后才能读取变更内容。
    CanalEntry.RowChange change = CanalEntry.RowChange.parseFrom(entry.getStoreValue());
    if (change.getIsDdl()) {
      // DDL 分支：表结构变了，按范围失效
      invalidateTableMetadata(table);
      metrics.counter("hmdp.cdc.ddl", "table", table).increment();
      return;
    }
    // 普通变更分支（DML分支）
    // 先记录行数和事件类型，然后逐行调用 projectRow()。
    log.debug("CDC row count={} event={}", change.getRowDatasCount(), change.getEventType());
    for (CanalEntry.RowData row : change.getRowDatasList()) {
      projectRow(table, change.getEventType(), row);
      metrics.counter("hmdp.cdc.rows", "table", table).increment();
    }
  }

  private void invalidateTableMetadata(String table) {
    // invalidatePrefix() 表示按前缀查找相关缓存并逐项失效。项目底层使用 SCAN 分批遍历。
    if ("tb_shop".equals(table)) {
      cache.invalidatePrefix("cache:shop:");
    }
    if ("tb_voucher".equals(table)) {
      cache.invalidatePrefix("cache:voucher-meta:");
      cache.invalidatePrefix("cache:voucher-list:");
    }
  }

  private void projectRow(String table, CanalEntry.EventType eventType, CanalEntry.RowData row) {
    // 整理前后数据，决定走哪个业务分支
    Map<String, String> before = mapColumnValues(row.getBeforeColumnsList());
    Map<String, String> after = mapColumnValues(row.getAfterColumnsList());
    Map<String, String> identity = after.isEmpty() ? before : after;
    if ("tb_shop".equals(table)) {
      projectShopChange(parseRowId(identity, "id"), eventType);
    } else if ("tb_voucher".equals(table)) {
      projectVoucherChange(parseRowId(identity, "id"), eventType, before, after);
    }
    // 注意：这里没有 tb_seckill_voucher 分支。因此监听到秒杀表事件，也不会在这里把库存写回 Redis。
    // 活动库存与窗口实时查库；CDC 不覆盖 Redis 的执行库存或购买资格。
  }

  private void projectShopChange(long shopId, CanalEntry.EventType eventType) {
    cache.invalidate("cache:shop:" + shopId);
    if (eventType != CanalEntry.EventType.DELETE) {
      cache.queryWithMutex(
          "cache:shop:",
          shopId,
          Shop.class,
          id -> shopServiceProvider.getObject().getById(id),
          CDC_SHOP_TTL_MINUTES,
          TimeUnit.MINUTES);
    }
  }

  private void projectVoucherChange(
    // 这个的券的处理比较特殊，因为一张券可能影响多个缓存
      long voucherId,
      CanalEntry.EventType eventType,
      Map<String, String> before,
      Map<String, String> after) {
    cache.invalidate("cache:voucher-meta:" + voucherId);
    // 券换店后旧、新店铺都需要失效；这里只对当前行的关联店铺去重。
    Set<String> shopIds = new HashSet<>();
    shopIds.add(before.get("shop_id"));
    shopIds.add(after.get("shop_id"));
    shopIds.remove(null); // 新增时可能没有 before，删除时可能没有 after，对应 get("shop_id") 会返回 null。它不是实际店铺 ID，需要移除。
    for (String shopId : shopIds) {
      cache.invalidate("cache:voucher-list:" + Long.parseLong(shopId));
    }
    if (eventType != CanalEntry.EventType.DELETE) {
    // 注意细节，这里主动加载的是券元数据，店铺券列表只失效。
      cache.queryWithMutex(
          "cache:voucher-meta:",
          voucherId,
          Voucher.class,
          id -> voucherServiceProvider.getObject().getById(id),
          VOUCHER_METADATA_TTL_MINUTES,
          TimeUnit.MINUTES);
    }
  }

  private static Map<String, String> mapColumnValues(List<CanalEntry.Column> columns) {
  // 把 Canal 的列整理成 Map
    Map<String, String> result = new HashMap<>();
    for (CanalEntry.Column column : columns) {
      if (!column.getIsNull()) {
        result.put(column.getName(), column.getValue());
      }
    }
    return result;
  }

  private static long parseRowId(Map<String, String> row, String key) {
  // 必须明确知道处理谁
    String value = row.get(key);
    if (value == null) {
      throw new IllegalStateException("binlog 缺少完整主键: " + key);
    }
    return Long.parseLong(value);
  }
}
