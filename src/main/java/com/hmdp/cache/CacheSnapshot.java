package com.hmdp.cache;

// 缓存值的快照：携带 JSON、过期时间及是否允许继续缓存的标识。

//   这个类的设计事参考了不可变对象的设计
//   写完值后，只能读，不能改，要想加新值，就要创建一个新兑现
//   第一：类使用 final。
//   第二：构造方法私有，只能在类内创建实例。
//   第三：所有成员变量使用 final，并且私有。
//   第四：提供一个静态的获取实例的方法，不提供setter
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
