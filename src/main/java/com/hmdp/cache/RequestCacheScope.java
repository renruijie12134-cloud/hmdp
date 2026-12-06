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
  private final Map<String, CacheSnapshot> previous; //保存当前线程原来关联的 Map。

  private RequestCacheScope() {
    previous = CURRENT.get();  // 保存当前线程原来关联的 Map。
    CURRENT.set(new HashMap<>());  // 为当前线程设置一个新的 Map。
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
    // 退出作用域，移除或恢复旧环境
    if (previous == null) {
      // 情况一：进入前没有旧作用域。
      CURRENT.remove();
    } else {
      // 情况二：进入前已有外层作用域。
      CURRENT.set(previous);
      // 直接将 previous 设置回 CURRENT，CURRENT 之前里保存的缓存快照还在堆里，
      // 但 CURRENT 已经切换回 previous，所以 CURRENT 之前的缓存快照就无法再通过 CURRENT 获取了
      // 这些在堆里的缓存快照就无法再通过 CURRENT 获取了，从而避免了缓存快照的内存泄漏
      // 这些在堆里的缓存对象也不会一直存在，切换或移除当前线程的 Map 关联后，
      // 如果旧 Map 及其中对象不再被其他存活引用链引用，它们才具备被垃圾回收的条件。
    }
  }
}
