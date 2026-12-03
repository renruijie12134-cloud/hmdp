package com.hmdp.service;

import com.hmdp.dto.Result;

// Operations 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IOperationsService {
  Result queryReservationsForReview();

  Result querySeckillDeadLetters();

  Result queryUnfinishedBusinessEvents();

  Result retryBusinessEvent(long eventId);

  Result queryMessageFailures();

  Result queryUnsentAnalyticsEvents();

  Result queryAnalyticsFailures();

  Result retryAnalyticsEvent(String eventId);

  Result queryInventoryReconciliationReport(long voucherId);

  Result publishActivity(long voucherId);

  Result recoverActivity(long voucherId);

  Result retryReservation(long orderId);

  Result markReservationFailedAndCompensateRedis(long orderId);
}
