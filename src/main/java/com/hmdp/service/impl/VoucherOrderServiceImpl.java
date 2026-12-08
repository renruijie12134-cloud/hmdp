package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.enums.OrderStatus;
import com.hmdp.enums.VoucherType;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IOrderLifecycleService;
import com.hmdp.service.ISeckillService;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 服务实现类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
// 优惠券订单业务：普通券同步建单，秒杀先由 Lua 受理，再异步落库。
// 返回秒杀订单号只说明请求已受理，正式状态需继续查询；锁、条件扣库存与事务共同保护建单。
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder>
    implements IVoucherOrderService {

  @Value("${citylens.payment.mock-enabled:false}")
  private boolean mockPaymentEnabled;

  @Resource
  private ISeckillVoucherService seckillVoucherService;

  @Resource
  private IVoucherService voucherService;

  @Resource
  private RedisIdWorker redisIdWorker;

  @Resource
  private RedissonClient redissonClient;

  @Resource
  private StringRedisTemplate stringRedisTemplate;

  @Resource
  private TransactionTemplate transactionTemplate;

  @Resource
  private IOrderLifecycleService lifecycle;

  private static final DefaultRedisScript<Long> SECKILL_SCRIPT;

  static {
    SECKILL_SCRIPT = new DefaultRedisScript<>();
    SECKILL_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
    SECKILL_SCRIPT.setResultType(Long.class);
  }

  @Resource
  private ISeckillService coordinator;

  @Override
  // 异步履约的落库入口，复用订单创建流程，由下层负责锁与事务。
  public void persistSeckill(VoucherOrder order) {
  // 异步履约，把数据写入数据库
    createVoucherOrder(order);
  }

  // 按用户获取分布式锁，在事务中核对资格、处理重复订单、条件扣库存并落单。
  protected void createVoucherOrder(VoucherOrder voucherOrder) {
    Long userId = voucherOrder.getUserId();
    Long voucherId = voucherOrder.getVoucherId();
    RLock lock = redissonClient.getLock("lock:order:" + userId);  // 加锁，让同一用户的订单创建尽量串行执行。
    if (!lock.tryLock()) {
      // 拿不到锁时抛异常，把任务保留下来重试。不能直接认定这个用户下单失败
      throw new IllegalStateException("订单锁忙，保留消息重试");
    }
    try {
      // 把回调内的数据库操作放入同一事务；正常返回提交，抛出运行时异常回滚。
      /*
      锁定并检查预约
          ↓
      检查订单是否已存在
          ↓
      扣减数据库库存
          ↓
      保存正式订单
          ↓
      把预约标记为 SUCCESS
      */
      transactionTemplate.execute(
          status -> {
            if (coordinator != null && !coordinator.lockReservationForFulfillment(voucherOrder)) {
              return null;
            }
            VoucherOrder existing = getById(voucherOrder.getId());
            // 已有记录时核对身份或复用订单，避免消息重投、按钮重复点击导致重复建单。
            if (existing != null) {
              if (!userId.equals(existing.getUserId())
                  || !voucherId.equals(existing.getVoucherId())) {
                throw new IllegalStateException("订单号冲突");
              }
              if (coordinator != null) {
                coordinator.markReservationSuccessful(voucherOrder.getId());
              }
              return null;
            }
            if (query().eq("user_id", userId).eq("voucher_id", voucherId).count() > 0) {
              throw new IllegalStateException("资格对应的订单号不一致，保留消息核对");
            }
            boolean deducted =
                seckillVoucherService
                    .update()
                    // 让数据库直接执行库存减一，结合后续 stock > 0 条件防止并发超卖。
                    .setSql("stock = stock - 1")
                    .eq("voucher_id", voucherId)
                    // 把库存大于零与减一放在同一 UPDATE 中，避免先查后改的竞争窗口。
                    .gt("stock", 0)
                    .update();
            if (!deducted) {
              throw new IllegalStateException("库存不足，保留消息核对");
            }
            Voucher voucher = voucherService.getById(voucherId);
            if (voucher == null) {
              throw new IllegalStateException("商品不存在，保留消息核对");
            }
            // 正式写单前冻结券信息，后续展示和金额核验优先使用下单时数据。
            snapshot(voucherOrder, voucher);
            voucherOrder.setStatus(initialOrderStatus(voucher));
            if (!save(voucherOrder)) {
              throw new IllegalStateException("订单写入失败，回滚库存");
            }
            if (coordinator != null) {
              coordinator.markReservationSuccessful(voucherOrder.getId());
            }
            return null;
          });
    } finally {
      // 在 finally 中释放当前持有的分布式锁，使异常路径也能退出临界区。
      lock.unlock();
    }
  }

  @Autowired(required = false)
  private MeterRegistry metrics;

  @Override
  // 由 Lua 原子检查活动、库存和重复资格，并写入异步订单消息；成功后返回受理编号。
  public Result seckillVoucher(Long voucherId) {
    // 秒杀入口，利用LUA判断用户是否具备购买资格，有资格的话就把相关信息写到Redis stream中
    // Redis stream中的数据由SeckillServiceImpl.java创建的线程作为消费者处理
    if (voucherId == null || voucherId <= 0) {
      return Result.fail("秒杀券参数无效");
    }
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    Long userId = UserHolder.getUser().getId();
    long orderId = redisIdWorker.nextId("order");// 提前生成一个订单号
    // 1.执行lua脚本
    long started = System.nanoTime();
    Long result;
    try {
      result =
          stringRedisTemplate.execute(
              SECKILL_SCRIPT,
            Arrays.asList(
              "seckill:stock:" + voucherId, // 剩余可预占库存
              "seckill:order:" + voucherId, // 已有资格的用户 Set
              "stream.orders", // 后台待处理消息
              "seckill:activity:" + voucherId, // 活动状态、起止时间
              "seckill:requests:" + voucherId, // 用户与订单号的对应关系
              "seckill:request:" + orderId), // 本次请求状态
              voucherId.toString(),
              userId.toString(),
              String.valueOf(orderId));
    } catch (RuntimeException unavailable) {
      if (metrics != null) {
        metrics.counter("hmdp.seckill.admissions", "result", "transport_error").increment();
      }
      return Result.fail("订单服务暂时不可用，请稍后查询订单状态");
    } finally {
      if (metrics != null) {
        metrics
            .timer("hmdp.seckill.admission")
            .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
      }
    }
    if (metrics != null) {
      metrics
          .counter("hmdp.seckill.admissions", "result", admissionMetricLabel(result))
          .increment();
    }
    if (result == null) {
      return Result.fail("订单服务暂时不可用");
    }
    int admissionCode = result.intValue();
    // 2.判断结果是否为0
    if (admissionCode != 0) {
      // 2.1.不为0 ，代表没有购买资格
      // 重复资格不是新建失败：先寻找原订单号，让客户端继续查询同一次请求。
      if (admissionCode == 2) {
        Object original =
            stringRedisTemplate
                .opsForHash()
                .get("seckill:requests:" + voucherId, userId.toString());
        if (original != null) {
          // 找到原订单号，就返回原编号
          return Result.ok(Long.parseLong(original.toString()));
        }
        VoucherOrder existing =
            query()
                .eq("user_id", userId)
                .eq("voucher_id", voucherId)
                .orderByDesc("create_time")
                .last("LIMIT 1")
                .one();
        // 已有记录时核对身份或复用订单，避免消息重投、按钮重复点击导致重复建单。
        if (existing != null) {
          return Result.ok(existing.getId());
        }
        return Result.fail("已有抢购资格，请查询处理状态");
      }
      return Result.fail(
          admissionCode == 1 ? "库存不足" : admissionCode == 3 ? "活动尚未就绪、已暂停或不在购买时段" : "活动数据异常，请稍后重试");
    }
    // 3.返回订单id
    return Result.ok(orderId);
  }

  @Override
  // 串行处理当前用户的普通券下单，复用已有有效订单，新建时冻结券信息并登记生命周期。
  // 普通券下单
  // 串行指的是同一用户的多个请求间的串行
  public Result orderOrdinaryVoucher(Long voucherId) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    Long userId = UserHolder.getUser().getId();
    RLock lock = redissonClient.getLock("lock:order:ordinary:" + userId);
    if (!lock.tryLock()) {
      return Result.fail("订单正在处理，请稍后查询");
    }
    try {
      // 把回调内的数据库操作放入同一事务；正常返回提交，抛出运行时异常回滚。
      return transactionTemplate.execute(
          // 开启数据库事务
          // 这里创建订单、设置到期时间、登记后续事件，都要放进同一个事务。
          tx -> {
            // 为用户与券创建稳定的数据库锁定槽位，随后即使还没有订单也能锁行。
            baseMapper.insertOrdinarySlot(userId, voucherId);
            // 锁定数据库槽位，补充分布式锁失效等情况下的并发保护。
            baseMapper.lockOrdinarySlot(userId, voucherId);
            Voucher voucher = voucherService.getById(voucherId);  // 用户要买券，首先我要查一下，这个券在不在
            if (voucher == null
                || voucher.getStatus() == null
                || voucher.getStatus() != 1
                || voucher.getType() == null
                || !VoucherType.ORDINARY.matches(voucher.getType())) {
              return Result.fail("普通券不存在或已下架");
            }
            VoucherOrder existing =     // 查询同样的订单是否已经存在了
                query()
                    .eq("user_id", userId)
                    .eq("voucher_id", voucherId)
                    .ne("status", OrderStatus.CANCELLED.getCode()) // cancelled 表示“已取消”
                    .orderByDesc("create_time")
                    .last("LIMIT 1")
                    .one();
            // 已有记录时核对身份或复用订单，避免消息重投、按钮重复点击导致重复建单。
            if (existing != null) {  // 一定程度上，这也实现了幂等
              return Result.ok(existing.getId());
            }
            // 数据库中无相关订单
            // 创建订单并保存快照
            VoucherOrder order = new VoucherOrder();
            // 前面三行填写订单号、用户和券
            order.setId(redisIdWorker.nextId("order"));
            order.setUserId(userId);
            order.setVoucherId(voucherId);
            // snapshot() 保存下单时这个券的信息，防止以后店家修改券而影响你现在买的券的信息
            snapshot(order, voucher);
            // 免费券直接领取；付费券只创建待支付订单，不能冒充支付成功。
            order.setStatus(initialOrderStatus(voucher));
            if (!save(order)) {
              return Result.fail("创建订单失败");
            }
            // 随后登记创建事件和到期任务
            /*
            登记事件只是把记录写进数据库，但并不等于此刻已经发出了消息。
            项目之后会由 Relay 投递消息。这种做法叫 Outbox，可以先理解为“数据库里的待发送箱”。
            */
            lifecycle.registerOrderCreatedEventAndDeadline(order.getId());
            return Result.ok(order.getId());
          });
    } finally {
      // 在 finally 中释放当前持有的分布式锁，使异常路径也能退出临界区。
      lock.unlock();
    }
  }

  @Override
  // 查询订单后核对当前用户归属，优先使用下单快照组装展示详情。
  public Result queryMyOrder(Long orderId) {
    // 用户查询自己的某条订单详情
    VoucherOrder order = getById(orderId);
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    if (order == null || !UserHolder.getUser().getId().equals(order.getUserId())) {
      return Result.fail("订单不存在");
    }
    Map<String, Object> detail = BeanUtil.beanToMap(order);
    Voucher voucher = voucherService.getById(order.getVoucherId());
    if (voucher != null) {
      // 优先显示订单快照；旧订单没有快照时，再兼容读取当前券的信息。
      detail.put(
          "voucherType",
          order.getVoucherTypeSnapshot() == null
              ? voucher.getType()
              : order.getVoucherTypeSnapshot());
      detail.put(
          "payValue",
          order.getPayValueSnapshot() == null
              ? voucher.getPayValue()
              : order.getPayValueSnapshot());
      detail.put("shopId", voucher.getShopId());
      detail.put(
          "voucherTitle",
          order.getTitleSnapshot() == null ? voucher.getTitle() : order.getTitleSnapshot());
    }
    return Result.ok(detail);
  }

  @Override
  public Result queryMyVoucherOrder(Long voucherId) {
    // 查询当前用户对某张券的最新订单，没有排除已取消订单。
    VoucherOrder order =
        query()
            // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
            .eq("user_id", UserHolder.getUser().getId())
            .eq("voucher_id", voucherId)
            .orderByDesc("create_time")
            .last("LIMIT 1")
            .one();
    return Result.ok(order);
  }

  @Override
  // 分页读取本人订单，批量加载券资料，避免逐个订单重复查询优惠券。
  public Result queryMyOrders(Integer page, boolean heldOnly) {
    // 分页查询本人订单，每页 20 条；`heldOnly=true` 时只查询状态为 2 的订单。
    if (page == null || page < 1 || page > 10000) {
      return Result.fail("分页参数无效");
    }
    LambdaQueryChainWrapper<VoucherOrder> query =
        // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
        lambdaQuery().eq(VoucherOrder::getUserId, UserHolder.getUser().getId());
    if (heldOnly) {
      query.eq(VoucherOrder::getStatus, OrderStatus.PAID.getCode());
    }
    Page<VoucherOrder> result =
        query
            .orderByDesc(VoucherOrder::getCreateTime)
            .orderByDesc(VoucherOrder::getId)
            .page(new Page<>(page, 20));
    Map<Long, Voucher> vouchers =
        result.getRecords().isEmpty()
            ? Collections.emptyMap()
            : voucherService
                .listByIds(
                    result.getRecords().stream()
                        .map(VoucherOrder::getVoucherId)
                        .collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(Voucher::getId, v -> v));
    List<Map<String, Object>> items = new ArrayList<>();
    for (VoucherOrder order : result.getRecords()) {
      Voucher voucher = vouchers.get(order.getVoucherId());
      Map<String, Object> item = new HashMap<>();
      // 以字符串传递 Long 订单号，避免浏览器 Number 丢失大整数精度。
      item.put("order_id", order.getId().toString());
      item.put("voucher_id", order.getVoucherId());
      item.put("status", order.getStatus());
      item.put("created_at", order.getCreateTime());
      if (voucher != null) {
        item.put("shop_id", voucher.getShopId());
        item.put(
            "title",
            order.getTitleSnapshot() == null ? voucher.getTitle() : order.getTitleSnapshot());
        item.put(
            "pay_cents",
            order.getPayValueSnapshot() == null
                ? voucher.getPayValue()
                : order.getPayValueSnapshot());
        item.put(
            "voucher_type",
            order.getVoucherTypeSnapshot() == null
                ? voucher.getType()
                : order.getVoucherTypeSnapshot());
        item.put(
            "rules",
            order.getRulesSnapshot() == null ? voucher.getRules() : order.getRulesSnapshot());
      }
      items.add(item);
    }
    return Result.ok(items, result.getTotal());
  }

  @Override
  // 仅在演示支付开关开启时执行；核对归属和金额，再按待付款状态条件更新。
  public Result payMockOrder(Long orderId, Long expectedPayCents) {
    if (!mockPaymentEnabled) {
      return Result.fail("本地模拟支付未启用");
    }
    // 把回调内的数据库操作放入同一事务；正常返回提交，抛出运行时异常回滚。
    return transactionTemplate.execute(
        tx -> {
          // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
          Long userId = UserHolder.getUser().getId();
          VoucherOrder order = getById(orderId);
          if (order == null || !userId.equals(order.getUserId())) {
            return Result.fail("订单不存在");
          }
          Voucher voucher = voucherService.getById(order.getVoucherId());
          Long payable =
              order.getPayValueSnapshot() == null
                  ? (voucher == null ? null : voucher.getPayValue())
                  : order.getPayValueSnapshot();
          if (payable == null || payable <= 0 || !payable.equals(expectedPayCents)) {
            return Result.fail("支付金额不匹配，请重新查询");
          }
          if (OrderStatus.PAID.matches(order.getStatus())) {
            // 已经付款时，重复请求返回成功。
            return Result.ok(orderId.toString());
          }
          if (!OrderStatus.UNPAID.matches(order.getStatus())) {
            return Result.fail("订单不是待支付状态");
          }
          boolean changed =
              update()
                  .set("status", OrderStatus.PAID.getCode())
                  .set("pay_time", LocalDateTime.now())
                  .eq("id", orderId)
                  .eq("user_id", userId)
                  .eq("status", OrderStatus.UNPAID.getCode())
                  // 付款条件同时检查到期时间，避免与超时关闭竞争时把过期订单改为已付款。
                  .apply("(expire_at IS NULL OR expire_at > NOW(3))")
                  .update();
          if (!changed) {
            VoucherOrder latest = getById(orderId);
            if (latest == null
                || !userId.equals(latest.getUserId())
                || !OrderStatus.PAID.matches(latest.getStatus())) {
              return Result.fail("订单状态已变化，请刷新后重试");
            }
          }
          if (changed) {
            lifecycle.registerOrderPaidEvent(orderId, userId);
          }
          return Result.ok(orderId.toString());
        });
  }

  @Override
  // 核对本人未付款普通券订单，以条件更新取消，并登记关闭事件。
  public Result cancelUnpaidOrdinaryOrder(Long orderId) {
  // 主动取消：关闭这笔未付款订单

    // 把回调内的数据库操作放入同一事务；正常返回提交，抛出运行时异常回滚。
    return transactionTemplate.execute(
        tx -> {
          // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
          Long userId = UserHolder.getUser().getId();
          VoucherOrder order = getById(orderId);
          if (order == null || !userId.equals(order.getUserId())) {
            return Result.fail("订单不存在");
          }
          Voucher voucher = voucherService.getById(order.getVoucherId());
          if (voucher == null
              || voucher.getType() == null
              || !VoucherType.ORDINARY.matches(voucher.getType())
              || voucher.getPayValue() == null
              || voucher.getPayValue() <= 0) {
            return Result.fail("仅支持取消未支付的普通券订单");
          }
          if (OrderStatus.CANCELLED.matches(order.getStatus())) {
            return Result.ok(orderId);
          }
          if (!OrderStatus.UNPAID.matches(order.getStatus())) {
            return Result.fail("订单不是待支付状态");
          }
          boolean changed =
              update()
                  .set("status", OrderStatus.CANCELLED.getCode())
                  .eq("id", orderId)
                  .eq("user_id", userId)
                  .eq("status", OrderStatus.UNPAID.getCode())
                  .update();
          if (changed) {
            lifecycle.registerOrderClosedEvent(orderId, userId);
          }
          return changed ? Result.ok(orderId) : Result.fail("订单状态已变化，请刷新后重试");
        });
  }

  // 免费券直接进入已领取状态，付费券创建为待付款；此处没有真实支付网关。
  private static int initialOrderStatus(Voucher voucher) {
    boolean freeVoucher = voucher.getPayValue() != null && voucher.getPayValue() == 0L;
    return freeVoucher ? OrderStatus.PAID.getCode() : OrderStatus.UNPAID.getCode();
  }

  // 把 Lua 受理返回码映射为有限的指标标签，便于统计入口结果。
  private static String admissionMetricLabel(Long result) {
    if (result == null) {
      return "unavailable";
    }
    if (result == 0) {
      return "accepted";
    }
    if (result == 1) {
      return "sold_out";
    }
    if (result == 2) {
      return "duplicate";
    }
    return result == 3 ? "inactive" : "invalid";
  }

  // 冻结下单时的店铺、价格、标题、规则与券类型，避免后续改券影响订单含义。
  private static void snapshot(VoucherOrder order, Voucher voucher) {
    order.setShopIdSnapshot(voucher.getShopId());
    order.setPayValueSnapshot(voucher.getPayValue());
    order.setTitleSnapshot(voucher.getTitle());
    order.setRulesSnapshot(voucher.getRules());
    order.setVoucherTypeSnapshot(voucher.getType());
  }
}
