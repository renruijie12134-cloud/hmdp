package com.hmdp.service;

import com.hmdp.entity.BusinessOutboxTask;
import java.util.List;

/** 持久业务任务的租约认领与投递；网络发送在认领事务提交之后执行。 */
// OutboxRelay 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IOutboxRelayService {
  List<BusinessOutboxTask> claimOutboxBatch(String leaseOwner);

  void relayOutboxBatch();

  void redriveUnconsumedEvents();

  void refreshMetrics();
}
