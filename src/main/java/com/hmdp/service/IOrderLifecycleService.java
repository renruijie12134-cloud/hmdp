package com.hmdp.service;

/** 订单创建、支付和超时关闭。 */
// OrderLifecycle 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IOrderLifecycleService {
  void registerOrderCreatedEventAndDeadline(long orderId);

  void registerOrderPaidEvent(long orderId, long userId);

  void registerOrderClosedEvent(long orderId, long userId);

  boolean closeExpiredOrdinaryOrder(long orderId);

  void expireOverdueOrders();
}
