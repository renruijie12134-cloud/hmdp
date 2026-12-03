package com.hmdp.service;

// BehaviorFailure 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IBehaviorFailureService {
  void saveFailure(
      String topic, Integer partitionId, Long messageOffset, String payload, String reason);
}
