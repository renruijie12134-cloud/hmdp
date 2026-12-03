package com.hmdp.utils;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.hmdp.cache.CacheReadTrace;
import com.hmdp.cache.CacheSnapshot;
import com.hmdp.cache.MemcacheStore;
import com.hmdp.cache.RequestCacheScope;
import com.hmdp.reliability.RedisScripts;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Slf4j
@Component
// 统一店铺详情缓存入口：请求内缓存 → Caffeine → Memcache → Redis → 数据库。
// 回源使用互斥锁；回填同时核对版本和锁持有者，防止失效前启动的旧查询重新污染缓存。
public class CacheClient {
  private static final long REBUILD_WAIT_SECONDS = 2;
  private static final long REBUILD_LOCK_SECONDS = 10;
  private static final int RETRY_BASE_MILLIS = 20;
  private static final int RETRY_JITTER_MILLIS = 20;
  private final StringRedisTemplate redis;
  private final MemcacheStore shared;
  private final AtomicLong generation = new AtomicLong();
  private final LoadingCache<LoadRequest, CacheSnapshot> local =
      Caffeine.newBuilder()
          .maximumSize(10000)
          .expireAfterWrite(5, TimeUnit.SECONDS)
          .recordStats()
          .build(this::loadLayers);
  private final ThreadPoolExecutor rebuild =
      new ThreadPoolExecutor(
          2,
          4,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(100),
          r -> {
            Thread t = new Thread(r, "cache-rebuild");
            t.setDaemon(true);
            return t;
          },
          new ThreadPoolExecutor.AbortPolicy());
  private static final DefaultRedisScript<Long> UNLOCK = RedisScripts.number("unlock.lua");
  private static final DefaultRedisScript<Long> FILL = RedisScripts.number("cache-fill.lua");
  private static final DefaultRedisScript<Long> INVALIDATE =
      RedisScripts.number("cache-invalidate.lua");

  @Value("${hmdp.cache.enabled:true}")
  private boolean enabled = true;// 表示缓存是否启用

  private MeterRegistry metrics;

  public CacheClient(StringRedisTemplate redis) {
    this(redis, new MemcacheStore());
  }

  @Autowired
  public CacheClient(StringRedisTemplate redis, MemcacheStore shared) {
    this.redis = redis;
    this.shared = shared;
  }

  @Autowired
  public void bindMetrics(MeterRegistry registry) {
    metrics = registry;
    CaffeineCacheMetrics.monitor(registry, local, "business_details");
  }

  // 容器关闭前释放后台线程或连接，避免资源继续占用。
  @PreDestroy
  public void close() {
    rebuild.shutdownNow();
  }

  /**
   * 递增整个本地缓存命名空间的世代，后续请求改用新世代查询。
   *
   * <p>旧加载即使晚到，也只能写入旧世代；这是逻辑失效，不是按单个 key 立即删除全部对象。
   */
  public void advanceLocalCacheGeneration() {
    generation.incrementAndGet();
  }

  public CacheStats stats() {
    return local.stats();
  }

  // 推进本地缓存世代，再通过 Lua 递增共享版本并删除 Redis 旧值。
  public void invalidate(String key) {
    advanceLocalCacheGeneration();// 更新本地缓存世代号
    redis.execute(INVALIDATE, Arrays.asList(key, key + ":version"));// 递增共享版本并删除 Redis 旧值，随后广播旧值失效
  }

  // 使用 SCAN 分批遍历命名空间逐项失效，避免一次性 KEYS 阻塞 Redis。
  public void invalidatePrefix(String prefix) {
    advanceLocalCacheGeneration();
    redis.execute(
        (RedisCallback<Object>)
            connection -> {
              try (Cursor<byte[]> cursor =
                  connection.scan(
                      ScanOptions.scanOptions().match(prefix + "*").count(200).build())) {
                while (cursor.hasNext()) {
                  String key = new String(cursor.next(), StandardCharsets.UTF_8);
                  if (key.endsWith(":version")) {
                    key = key.substring(0, key.length() - 8);
                  }
                  // Use another pooled connection; mutation during SCAN may
                  // repeat a key, which is harmless.
                  invalidate(key);
                }
              } catch (RuntimeException failure) {
                throw new IllegalStateException("缓存命名空间失效失败", failure);
              }
              return null;
            });
  }

  private String queryCacheVersion(String key) {
    String value = redis.opsForValue().get(key + ":version");
    return value == null ? "0" : value;
  }

  private void recordCacheReadOutcome(String layer, String result) {
    CacheReadTrace.record(layer, result);
    if (metrics != null) {
      metrics.counter("hmdp.cache.requests", "layer", layer, "result", result).increment();
    }
  }

  /**
   * 把传入时长统一换算为毫秒，并增加不足基准 TTL 10% 的随机抖动。
   *
   * <p>分散同批缓存的过期时间，减少集中回源；返回值始终以毫秒为单位。
   */
  private long calculateTtlMillisWithJitter(Long duration, TimeUnit durationUnit) {
    long baseTtlMillis = durationUnit.toMillis(duration);
    return baseTtlMillis + ThreadLocalRandom.current().nextLong(Math.max(1, baseTtlMillis / 10));
  }

  public void set(String key, Object value, Long duration, TimeUnit durationUnit) {
    invalidate(key);
    redis
        .opsForValue()
        .set(
            key,
            JSONUtil.toJsonStr(value),
            calculateTtlMillisWithJitter(duration, durationUnit),
            TimeUnit.MILLISECONDS);
  }

  // 把业务数据和逻辑截止时间一起写入缓存，供逻辑过期读取策略使用。
  public void setWithLogicalExpire(String key, Object value, Long duration, TimeUnit durationUnit) {
    RedisData data = new RedisData();
    data.setData(value);
    data.setExpireTime(LocalDateTime.now().plusSeconds(durationUnit.toSeconds(duration)));
    invalidate(key);
    redis.opsForValue().set(key, JSONUtil.toJsonStr(data));
  }

  private <R> R decode(String json, Class<R> type) {
    JSONObject object = JSONUtil.parseObj(json);
    if (object.containsKey("expireTime") && object.containsKey("data")) {
      return JSONUtil.toBean(object.getJSONObject("data"), type);
    }
    return JSONUtil.toBean(object, type);
  }

  private boolean isUsableCachePayload(String json) {
    if (json.isEmpty()) {
      return true;
    }
    try {
      JSONObject object = JSONUtil.parseObj(json);
      return !object.containsKey("expireTime")
          || LocalDateTime.parse(object.getStr("expireTime")).isAfter(LocalDateTime.now());
    } catch (RuntimeException corrupt) {
      return false;
    }
  }

  // 读取 Redis JSON 并检查逻辑有效性和剩余 TTL，构造供上层复用的快照。
  private CacheSnapshot readRedisSnapshot(String key) {
    String json = redis.opsForValue().get(key);
    if (json == null) {
      recordCacheReadOutcome("redis", "miss");
      return null;
    }
    if (!isUsableCachePayload(json)) {
      // Redis中的数据已过期或被删除，需要重新加载
      invalidate(key);
      return null;
    }
    Long ttlMillis = redis.getExpire(key, TimeUnit.MILLISECONDS);
    if (ttlMillis != null && ttlMillis == -2) {
      return null;
    }
    recordCacheReadOutcome("redis", "hit");
    return new CacheSnapshot(
        json,
        System.currentTimeMillis() + (ttlMillis == null || ttlMillis < 0 ? 30000 : ttlMillis),
        true);
  }

  // 先读取版本对应的 Memcache，再查 Redis；均未命中时进入互斥回源流程。
  private CacheSnapshot loadLayers(LoadRequest request) {
    String key = request.key;
    // 记录当前共享版本，后续缓存读取或回填都与该版本关联。
    String revision = queryCacheVersion(key);// 先去 Redis 获取共享版本号
    CacheSnapshot cached = shared.get(key, revision);// 去 Memcache 获取缓存数据
    if (cached != null && isUsableCachePayload(cached.json)) {
      recordCacheReadOutcome("memcache", "hit");
      return cached;
    }
    recordCacheReadOutcome("memcache", "miss");
    cached = readRedisSnapshot(key);
    if (cached != null) {
      shared.put(key, revision, cached);// 将缓存数据写入 Memcache
      return cached;
    }
    return awaitOrRebuild(request); // 两层都没有，进入重建协调，访问数据库
  }

  // 尝试获取带 owner 的重建锁；未抢到则短暂等待并重读 Redis，到限时后停止等待。
  private CacheSnapshot awaitOrRebuild(LoadRequest request) {
    /*
    尝试抢 Redis 重建锁
    ├─ 成功 → 二次检查缓存 → 必要时查数据库并回填
    └─ 失败 → 等待并轮询 Redis，尝试复用其他实例的重建结果
     */
    String key = request.key;
    String lockKey = "lock:cache:" + key;
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(REBUILD_WAIT_SECONDS);
    do {
      // 每次抢锁生成独立 owner，释放锁和回填都要核对归属。
      String owner = UUID.randomUUID().toString();
      if (Boolean.TRUE.equals(
          redis
              .opsForValue()
              .setIfAbsent(lockKey, owner, REBUILD_LOCK_SECONDS, TimeUnit.SECONDS))) {
        return rebuildUnderLock(request, lockKey, owner);
      }
      String polledVersion = queryCacheVersion(key);
      CacheSnapshot cached = readRedisSnapshot(key);
      if (cached != null) {
        shared.put(key, polledVersion, cached);
        return cached;
      }
      pauseBeforeRetry();
    } while (System.nanoTime() < deadline);
    throw new IllegalStateException("热点数据正在重建，请稍后重试");
  }

  // 持锁后二次查缓存，再执行数据库加载；仅版本与 owner 均有效时允许写回。
  private CacheSnapshot rebuildUnderLock(LoadRequest request, String lockKey, String owner) {
    String key = request.key;
    try {
      // 记录当前共享版本，后续缓存读取或回填都与该版本关联。
      String revision = queryCacheVersion(key);
      CacheSnapshot cached = readRedisSnapshot(key);
      if (cached != null) {
        shared.put(key, revision, cached);
        return cached;
      }
      revision = queryCacheVersion(key);
      recordCacheReadOutcome("mysql", "load");
      // 真正执行调用方提供的数据加载函数；本项目详情路径在这里回源 MySQL。
      String json = request.source.get();
      long ttlMillis =
          json.isEmpty()
              ? calculateTtlMillisWithJitter(RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES)
              : request.ttlMillis;
      // 同时校验加载前版本与锁 owner；旧加载可返回给本次请求，但不能污染后续缓存。
      Long written =
          redis.execute(
              FILL,
              Arrays.asList(key, lockKey, key + ":version"),
              json,
              String.valueOf(ttlMillis),
              revision,
              owner);
      CacheSnapshot loaded =
          new CacheSnapshot(
              json, System.currentTimeMillis() + ttlMillis, Long.valueOf(1).equals(written));
      // 回填被版本或 owner 屏障拒绝时，只返回本次结果，不再传播到上层缓存。
      if (loaded.cacheable) {
        shared.put(key, revision, loaded);
      } else {
        recordCacheReadOutcome("fill", "fenced");
      }
      return loaded;
    } finally {
      redis.execute(UNLOCK, Collections.singletonList(lockKey), owner);
    }
  }

  // 在重试之间增加小幅随机等待，避免竞争者同时再次冲击 Redis。
  private void pauseBeforeRetry() {
    try {
      Thread.sleep(RETRY_BASE_MILLIS + ThreadLocalRandom.current().nextInt(RETRY_JITTER_MILLIS));
    } catch (InterruptedException interrupted) {
      // 恢复中断标记，让上层循环或调用者能够感知取消信号。
      Thread.currentThread().interrupt();
      throw new IllegalStateException("缓存查询已中断", interrupted);
    }
  }

  /**
   * 保留原教学入口；当前委托给统一的多层缓存和互斥回源实现。
   *
   * <p>方法名源于早期缓存穿透示例，实际读取策略请以 queryWithMutex 为准。
   */
  public <R, ID> R queryWithPassThrough(
      String prefix,
      ID id,
      Class<R> type,
      Function<ID, R> source,
      Long duration,
      TimeUnit durationUnit) {
    return queryWithMutex(prefix, id, type, source, duration, durationUnit);
  }

  // 先查请求内和 JVM 缓存，未命中再进入共享缓存与带锁回源，最后反序列化结果。
  public <R, ID> R queryWithMutex(
      String prefix,
      ID id,
      Class<R> type,
      Function<ID, R> source,// 缓存无法提供数据时，通过什么方法如何获取源数据
      Long duration, // 缓存有效期，单位为 durationUnit
      TimeUnit durationUnit) {
    if (!enabled) {
      // 缓存未启用时，直接回源，查数据库
      recordCacheReadOutcome("mysql", "load");
      return source.apply(id);
    }
    String key = prefix + id;
    long cacheGeneration = generation.get();  // generation.get() 是原子操作，get:获取当前世代
    // 把本地世代纳入请求缓存键，失效后不再读取旧世代快照。
    String scopeKey = key + "@" + cacheGeneration;
    // 尝试从请求缓存中获取快照，这个请求缓存是当前请求独占的，避免了线程安全问题，这个缓存放在ThreadLocal中
    // 它在ThreadLocal中,建立了一个Map，用于按照键值对去存放或者去元素，
    // 因为键的设计中包含了世代信息，所以这个缓存是世代隔离的，可以避免不同世代之间的缓存互相覆盖，旧世代的缓存不会覆盖新世代的缓存所
    CacheSnapshot snapshot = RequestCacheScope.get(scopeKey);
    if (snapshot != null && snapshot.fresh()) {
      // fresh用于判断当前获取的这个缓存是否过期
      recordCacheReadOutcome("scope", "hit");
    } else {
      recordCacheReadOutcome("scope", "miss");
      // 请求缓存未命中，开始查询本地缓存
      LoadRequest request =
          new LoadRequest(
              key,
              cacheGeneration,
              calculateTtlMillisWithJitter(duration, durationUnit),
              () -> {
                R value = source.apply(id);
                return value == null ? "" : JSONUtil.toJsonStr(value);
              });
      snapshot = local.getIfPresent(request);// 没找到时，返回	返回 null
      if (snapshot != null && snapshot.fresh()) {
        recordCacheReadOutcome("jvm", "hit");
      } else {
        if (snapshot != null) {
          // 找到了，但是快照自身已经过期，先移除
          local.invalidate(request);
        }
        recordCacheReadOutcome("jvm", "miss");
        snapshot = local.get(request);
      }
      if (!snapshot.cacheable) {
        // 本次加载结果不允许保留在缓存中
        local.invalidate(request);

      } else if (cacheGeneration == generation.get()) {
        // 结果允许缓存，且加载期间没有发生本地世代变化
        RequestCacheScope.put(scopeKey, snapshot);
      }
    }
    return snapshot.json.isEmpty() ? null : decode(snapshot.json, type);
  }

  private static final class LoadRequest {
    /*
     LoadRequest 同时承担两种职责：
      - 作为 Caffeine 的缓存 key。
      - 携带加载所需的信息：TTL 和数据来源。
    不过，判断两个 LoadRequest 是不是同一个缓存 key，只比较业务 key 和世代号：
    TTL 和 source 不参与 equals()、hashCode()。

    虽然每次都执行：new LoadRequest(...)
    只要业务 key 和世代相同，Caffeine 就会认为它们指向同一条缓存。
    * */
    final String key;
    final long cacheGeneration;
    final long ttlMillis;

    final Supplier<String> source;

    LoadRequest(String key, long cacheGeneration, long ttlMillis, Supplier<String> source) {
      this.key = key;
      this.cacheGeneration = cacheGeneration;
      this.ttlMillis = ttlMillis;
      this.source = source;// 查不到数据时，通过 source 获取数据
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof LoadRequest
          && key.equals(((LoadRequest) other).key)
          && cacheGeneration == ((LoadRequest) other).cacheGeneration;
    }

    @Override
    public int hashCode() {
      return 31 * key.hashCode() + Long.hashCode(cacheGeneration);
    }
  }

  // 逻辑过期后先返回旧值，由抢到锁的线程异步重建，降低热点请求等待时间。
  public <R, ID> R queryWithLogicalExpire(
      String prefix,
      ID id,
      Class<R> type,
      Function<ID, R> source,
      Long duration,
      TimeUnit durationUnit) {
    String key = prefix + id;
    String json = redis.opsForValue().get(key);

    if (json == null || json.isEmpty()) {
      return queryWithMutex(prefix, id, type, source, duration, durationUnit);
    }
    JSONObject object;
    try {
      object = JSONUtil.parseObj(json);
    } catch (RuntimeException corrupt) {
      invalidate(key);
      return queryWithMutex(prefix, id, type, source, duration, durationUnit);
    }
    if (!object.containsKey("expireTime")) {
      return decode(json, type);
    }
    R value = decode(json, type);
    if (LocalDateTime.parse(object.getStr("expireTime")).isAfter(LocalDateTime.now())) {
      // 逻辑过期路径允许返回旧值，把刷新成本留给后台重建任务。
      return value;
    }
    String lockKey = "lock:cache:" + key;
    // 每次抢锁生成独立 owner，释放锁和回填都要核对归属。
    String owner = UUID.randomUUID().toString();

    if (Boolean.TRUE.equals(
        redis.opsForValue().setIfAbsent(lockKey, owner, 10, TimeUnit.SECONDS))) {
      // 记录当前共享版本，后续缓存读取或回填都与该版本关联。
      String revision = queryCacheVersion(key);
      try {
        rebuild.execute(
            () -> {
              try {
                R fresh = source.apply(id);
                RedisData data = new RedisData();
                data.setData(fresh);
                data.setExpireTime(
                    LocalDateTime.now().plusSeconds(durationUnit.toSeconds(duration)));
                redis.execute(
                    FILL,
                    Arrays.asList(key, lockKey, key + ":version"),
                    fresh == null ? "" : JSONUtil.toJsonStr(data),
                    String.valueOf(calculateTtlMillisWithJitter(duration * 2, durationUnit)),
                    revision,
                    owner);
                advanceLocalCacheGeneration();
              } catch (RuntimeException e) {
                log.warn("缓存重建失败: {}", key, e);
              } finally {
                redis.execute(UNLOCK, Collections.singletonList(lockKey), owner);
              }
            });
      } catch (RejectedExecutionException full) {
        redis.execute(UNLOCK, Collections.singletonList(lockKey), owner);
      }
    }
    // 逻辑过期路径允许返回旧值，把刷新成本留给后台重建任务。
    return value;
  }
}
