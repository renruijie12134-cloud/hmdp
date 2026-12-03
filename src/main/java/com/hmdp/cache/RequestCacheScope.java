package com.hmdp.cache;

import java.util.HashMap;
import java.util.Map;

/**
 * Never inherit request data into consumer/background threads. Values are immutable JSON snapshots.
 */
// 用 ThreadLocal 保存同一次请求内的缓存快照，避免请求中重复访问下层。
// 作用域结束必须清理线程上下文，因为 Servlet 工作线程会被后续请求复用。
public final class RequestCacheScope implements AutoCloseable {
  private static final ThreadLocal<Map<String, CacheSnapshot>> CURRENT = new ThreadLocal<>();
  private final Map<String, CacheSnapshot> previous;

  private RequestCacheScope() {
    previous = CURRENT.get();
    CURRENT.set(new HashMap<>());
  }

  public static RequestCacheScope open() {
    return new RequestCacheScope();
  }

  public static CacheSnapshot get(String key) {
    Map<String, CacheSnapshot> map = CURRENT.get();
    return map == null ? null : map.get(key);
  }

  public static void put(String key, CacheSnapshot value) {
    Map<String, CacheSnapshot> map = CURRENT.get();
    if (map != null && map.size() < 256) {
      map.put(key, value);
    }
  }

  public static boolean active() {
    return CURRENT.get() != null;
  }

  @Override
  public void close() {
    // 用于清理线程上下文，因为线程池复用线程时不会清理线程上下文
    if (previous == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(previous);
    }
  }
}
