package com.hmdp.cache;

// 缓存值的快照：携带 JSON、过期时间及是否允许继续缓存的标识。
public final class CacheSnapshot {
  public final String json;
  public final long expiresAt;
  public final boolean cacheable;

  public CacheSnapshot(String json, long expiresAt, boolean cacheable) {
    this.json = json;//缓存的数据内容
    this.expiresAt = expiresAt;// 快照过期时间
    this.cacheable = cacheable;// 这次加载的结果是否允许继续缓存
  }
  // 判断快照缓存是否过期
  public boolean fresh() {
    return expiresAt > System.currentTimeMillis();
  }
}
