package com.hmdp.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
// 创建 Redisson 客户端，供订单等业务使用跨实例互斥锁。
public class RedissonConfig {

  @Bean
  public RedissonClient redissonClient(
      @Value("${spring.redis.host}") String host,
      @Value("${spring.redis.port:6379}") int port,
      @Value("${spring.redis.password:}") String password) {
    Config config = new Config();
    config.useSingleServer().setAddress("redis://" + host + ":" + port);
    if (password != null && !password.isEmpty()) {
      config.useSingleServer().setPassword(password);
    }
    return Redisson.create(config);
  }
}
