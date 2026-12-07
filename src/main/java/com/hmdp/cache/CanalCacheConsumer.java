package com.hmdp.cache;

import com.alibaba.otter.canal.client.CanalConnector;
import com.alibaba.otter.canal.client.CanalConnectors;
import com.alibaba.otter.canal.protocol.CanalEntry;
import com.alibaba.otter.canal.protocol.Message;
import com.hmdp.service.ICacheCheckpointService;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
// 消费 Canal 的数据库变更批次，驱动缓存失效并保存消费检查点。
// 批次确认顺序影响故障后的重放，因此失效操作必须能承受重复执行。
public class CanalCacheConsumer {
  // 这个类的职责：从 Canal 领取数据库变更，交给缓存处理器处理，处理成功后再确认。

  @Resource
  private ICacheCheckpointService cacheCheckpointService;   // 把消费进度写入数据库，供排查和观察
 // 项目把“从数据变化推导出缓存操作”的过程叫投影 projector 就是投影
  private final CacheChangeProjector projector;   // 分析变更，决定让哪些缓存失效、哪些数据需要重新加载
  private final RedissonClient redisson;         // 使用 Redis 分布式锁，协调多个应用实例
  private final MeterRegistry metrics;          // 记录连接状态、成功批次数、延迟等监控数据

  // 下面是配置项： 配置项：去哪里连接 Canal
  // 这种语法表示：读取 hmdp.cdc.enabled 配置；没有配置时，使用冒号后面的默认值 fals
  // 下面的语法都一样，读取定义好的配置，没有配置时，使用冒号后面的默认值
  @Value("${hmdp.cdc.enabled:false}")   // 是否开启消费者
  private boolean enabled;             

  @Value("${hmdp.cdc.host:127.0.0.1}")  // 	Canal 服务的地址
  private String host;

  @Value("${hmdp.cdc.port:11111}")   // Canal 服务的端口
  private int port;

  @Value("${hmdp.cdc.destination:example}")  // 	要连接的 Canal 实例名称
  private String destination;

  @Value("${hmdp.cdc.schema:hmdp}")      // 要关注的 MySQL 数据库名称
  private String schema;
  
  // 设计两个状态变量：供监控查看
  private final AtomicLong connected = new AtomicLong();  // `0` 表示未连接或未就绪，`1` 表示连接并完成订阅初始化。
  private final AtomicLong lastPoll = new AtomicLong();    // 记录最近一次完成拉取调用的时间。

  private final ExecutorService worker =  // 创建一个只有一个工作线程的线程池，注意这个线程池里只有一个线程，所以用这个线程池里的线程运行的任务都是串行的
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "cache-canal");
            t.setDaemon(true);  // 设为守护线程，它本身不会阻止 JVM 退出
            return t;
          });
  private volatile boolean running;   // 控制后台循环是否继续。，，什么后台循环
  private volatile CanalConnector active;    // 保存当前 Canal 连接，应用关闭时可以主动断开。

  public CanalCacheConsumer(
      CacheChangeProjector projector, RedissonClient redisson, MeterRegistry metrics) {
    this.projector = projector;
    this.redisson = redisson;
    this.metrics = metrics;
    metrics.gauge("hmdp.cdc.connected", connected);  // 注册一个监控指标，让监控系统可以查看 connected 的当前值
    metrics.gauge( // 注册一个监控指标，让监控系统可以查看 lastPoll 的当前值，其值计算方式为：距离上次拉取已经过去多少秒
        "hmdp.cdc.poll.age.seconds",
        lastPoll,
        value ->
            value.get() == 0    // 还没拉取过时返回 0；`Math.max(0, ...)` 防止时间变化造成负数。
                ? 0
                : Math.max(0, (System.currentTimeMillis() - value.get()) / 1000.0));
  }

  // 依赖注入完成后执行初始化，此时可使用容器提供的依赖。
  @PostConstruct  // 表示：对象创建并完成依赖注入后，Spring 自动调用这个方法。
  public void start() {
  /*
  应用准备好后启动消费
  */
    metrics.gauge("hmdp.cdc.enabled", enabled ? 1 : 0);
    if (enabled) {
    // 消费者是否启用，启用后才能继续
      if (!schema.matches("[A-Za-z0-9_]+")) {
        throw new IllegalArgumentException("CDC schema 名称只允许字母、数字和下划线");
      }
      running = true;  // 设置运行状态，然后让后台线程执行 consume()。
      worker.submit(this::consume); // 让后台线程池里的单线程执行consume
    }
  }

  private void consume() {
  /*
  为什么需要锁
  假设你启动两份魔改点评应用，两份都会创建这个消费者。这个锁用于协调它们，尽量让一个实例承担当前 destination 的消费工作。
  锁在消费期间持续持有，并不是每领取一批就释放一次。
  
  connect()：连接 Canal。
  subscribe(...)：订阅指定数据库下的三张表。
  rollback()：把当前订阅中尚未确认的读取进度退回，准备重新领取。
  connected.set(1)：更新连接状态。
  */
    while (running && !Thread.currentThread().isInterrupted()) {
    // 外层循环：负责拿锁、连接和重连
      RLock leader = redisson.getLock("lock:cache-cdc:" + destination);// 注意，此时只是拿到对象，还没真正取得锁。
      try {
        if (!leader.tryLock()) {// 尝试取得锁
          Thread.sleep(1000);
          continue;
        }
        // 创建 Canal 连接对象，指定地址、端口、实例名。最后两个空字符串是连接 Canal 时传入的用户名和密码参数。
        CanalConnector connector =   
            CanalConnectors.newSingleConnector(
                new InetSocketAddress(host, port), destination, "", "");
        active = connector;   //  // 保存当前 Canal 连接，应用关闭时可以主动断开。
        try {
          connector.connect();
          connector.subscribe(schema + "\\.(tb_shop|tb_voucher|tb_seckill_voucher)"); // 只订阅这三个表
          connector.rollback();
          connected.set(1);
          while (running && !Thread.currentThread().isInterrupted()) {
            // 内循环，持续拉取批次
            // 拉取但暂不确认，确保失效操作与检查点成功前仍可重放本批次。
            // 向 Canal 领取一批消息，指定批次大小为 200、等待超时为 1 秒，但先不确认处理成功。
            Message batch = connector.getWithoutAck(200, 1L, TimeUnit.SECONDS); // “先把这一批变化交给我，但先别认为我已经处理成功。”
            /*
            处理流程是：
            拉取一批变化
                ↓
            逐条处理缓存
                ↓
            保存检查点
                ↓
            ACK：确认这一批处理成功
                       */
            lastPoll.set(System.currentTimeMillis());
            if (batch.getId() < 0 || batch.getEntries().isEmpty()) {
            // 没拿到有效批次，或内容为空：稍等再取
              Thread.sleep(100);
              continue;
            }
            // 有内容：交给 processBatch() 处理。
            processBatch(connector, batch);
          }
        } finally {
        // 离开当前连接的消费过程时，尝试断开连接并更新状态。
          connected.set(0);
          connector.disconnect();
          active = null;
        }
      } catch (InterruptedException e) {
        // 恢复中断标记，让上层循环或调用者能够感知取消信号。
        Thread.currentThread().interrupt();
      } catch (RuntimeException e) {
        connected.set(0);
        metrics.counter("hmdp.cdc.connections", "result", "error").increment();
        if (running) {
          log.warn("Canal 暂不可用，将重连: {}", e.getMessage());
        }
        try {
          Thread.sleep(1000);
        } catch (InterruptedException interrupted) {
          // 恢复中断标记，让上层循环或调用者能够感知取消信号。
          Thread.currentThread().interrupt();
        }
      } finally {
        try {
          if (leader.isHeldByCurrentThread()) {
            leader.unlock();
          }
        } catch (RuntimeException unlockFailure) {
          log.warn("CDC 主节点锁释放失败，将由租约回收");
        }
      }
    }
  }

  void processBatch(CanalConnector connector, Message batch) {
    /*
    逐条交给投影器，投影器逐条处理
    */
    try {
      // 之所以用try,是因为这个处理批次，在处理是可能某一步处理失败
      // 这就需要在 catch  中做处理了  
      boolean relevant = false;  // 这一批是否包含本项目关注的目标事件。
      for (CanalEntry.Entry entry : batch.getEntries()) {
        if (projector.isRelevantEntry(entry)) {
          relevant = true;
        }
        projector.projectEntryChanges(entry);// 做具体处理。不相关的事件，它内部会直接返回，因此这里可以对每个条目都调用。
      }
      // Checkpoint writes themselves produce transaction boundaries in binlog.
      // Ack batches containing only excluded tables without writing another checkpoint.
      if (!relevant) {
        // 没有相关事件：直接确认,不保存检查点
        connector.ack(batch.getId());
        metrics.counter("hmdp.cdc.batches", "result", "ignored").increment();
        return;
      }
      // 保存检查点，再 ACK
      CanalEntry.Header tail = batch.getEntries().get(batch.getEntries().size() - 1).getHeader();  // 头部可以理解为事件的“标签”，包含日志文件名、位置、时间等信息。
      // 先持久保存已处理的日志位置，再确认 Canal 批次；中途失败允许重新执行失效。
      cacheCheckpointService.saveCheckpoint(
          destination,
          batch.getId(),   // 把进度写入项目的检查点表，记录“这次处理到了哪里”
          tail.getLogfileName(),
          tail.getLogfileOffset(),
          tail.getExecuteTime());
      connector.ack(batch.getId());  // 然后正式向 Canal 确认。
      metrics.counter("hmdp.cdc.batches", "result", "success").increment();
      if (tail.getExecuteTime() > 0) {
        metrics
            .timer("hmdp.cdc.event.delay")
            .record(
                Math.max(0, System.currentTimeMillis() - tail.getExecuteTime()),
                TimeUnit.MILLISECONDS);
      }
    } catch (Exception failure) {
      // 批次失败：回退，等待重试
      // 代码会尝试回退这一批的消费进度，再抛异常，让外层走断开、重连流程。这一批后续可能重新领取。
      metrics.counter("hmdp.cdc.batches", "result", "retry").increment();
      // 让本批次后续重新投递，不能越过尚未成功处理的变更。
      connector.rollback(batch.getId());
      throw new IllegalStateException("缓存 CDC 批次失败，保留位点重放", failure);
    }
  }

  // 容器关闭前释放后台线程或连接，避免资源继续占用。
  @PreDestroy // Spring 销毁对象前调用。
  public void stop() {
  /*
  应用关闭时收尾
  */
    running = false;
    worker.shutdownNow();
    CanalConnector connector = active;
    if (connector != null) {
      try {
        connector.disconnect();
      } catch (RuntimeException ignored) {
      }
    }
    try {
      worker.awaitTermination(2, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      // 恢复中断标记，让上层循环或调用者能够感知取消信号。
      Thread.currentThread().interrupt();
    }
  }
}
