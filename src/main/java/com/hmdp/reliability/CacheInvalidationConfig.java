package com.hmdp.reliability;

import com.hmdp.utils.CacheClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
// 订阅 Redis 缓存失效通知，推动当前实例本地缓存世代变化。
public class CacheInvalidationConfig {
  @Bean
  public RedisMessageListenerContainer cacheInvalidations(
      RedisConnectionFactory connection, CacheClient cache) {
    RedisMessageListenerContainer listener = new RedisMessageListenerContainer();
    listener.setConnectionFactory(connection);
    listener.addMessageListener(
        (message, pattern) -> cache.advanceLocalCacheGeneration(),
        new ChannelTopic("hmdp.cache.invalidate"));
    return listener;
  }
}
