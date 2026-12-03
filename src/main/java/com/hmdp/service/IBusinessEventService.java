package com.hmdp.service;

import com.hmdp.messaging.BusinessEvent;

/** 业务处理服务。 */
// BusinessEvent 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IBusinessEventService {
  void consume(BusinessEvent event, String group);

  boolean recordConsumptionFailure(
      BusinessEvent event,
      String group,
      String brokerId,
      String payload,
      RuntimeException failure,
      int deliveries);
}
