package com.hmdp.utils;

import java.time.LocalDateTime;
import lombok.Data;

@Data
// 逻辑过期缓存包装：业务数据与逻辑过期时间一起序列化，不等同于 Redis 物理 TTL。
public class RedisData {
  private LocalDateTime expireTime;
  private Object data;
}
