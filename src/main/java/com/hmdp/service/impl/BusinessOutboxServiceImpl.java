package com.hmdp.service.impl;

import com.hmdp.mapper.BusinessOutboxMapper;
import com.hmdp.service.IBusinessOutboxService;
import com.hmdp.service.IOutboxRelayService;
import com.hmdp.utils.CacheClient;
import java.sql.Timestamp;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Service
// 在业务事务中登记待执行事件，使业务变更和后续工作一起持久化。
// Outbox 解决提交后进程退出导致的任务丢失；跨数据库、Redis、消息系统仍依靠重试与幂等收敛。
public class BusinessOutboxServiceImpl implements IBusinessOutboxService {

  @Resource
  private BusinessOutboxMapper businessOutboxMapper;

  @Resource
  private ObjectProvider<IOutboxRelayService> relay;

  private final CacheClient cache;

  public BusinessOutboxServiceImpl(CacheClient cache) {
    this.cache = cache;
  }

  @Override
  public void appendBusinessEvent(String kind, long aggregateId, Long userId) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("Outbox 必须与业务写入同事务");
    }
    businessOutboxMapper.insertEvent(kind, aggregateId, userId);
  }

  @Override
  public void appendMediaDeletionEvent(String path, long userId) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("图片删除事件需要业务事务");
    }
    businessOutboxMapper.insertMediaDeletion(userId, userId, path);
  }

  @Override
  public void appendShopCacheInvalidation(long shopId) {
    appendBusinessEvent("SHOP_INVALIDATE", shopId, null);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              cache.invalidate("cache:shop:" + shopId);
            } catch (RuntimeException e) {
              log.warn("提交后失效失败，Outbox 将重试", e);
            }
          }
        });
  }

  @Override
  public void appendOrderExpirationEvent(long orderId, Long userId, Timestamp deadline) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("订单截止时间事件需要业务事务");
    }
    businessOutboxMapper.insertDeadline(orderId, userId, deadline);
  }

  // 由调度器周期触发；fixedDelay 表示上次执行结束后再等待指定间隔。
  @Scheduled(fixedDelay = 1000)
  @Override
  public void relayOutboxBatch() {
    relay.getObject().relayOutboxBatch();
  }
}
