package com.hmdp.service;

// CacheCheckpoint 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface ICacheCheckpointService {
  void saveCheckpoint(
      String destination, Long batchId, String binlogFile, Long binlogOffset, Long eventTimeMs);
}
