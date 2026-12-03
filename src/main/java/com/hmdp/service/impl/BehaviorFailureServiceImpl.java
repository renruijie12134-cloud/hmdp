package com.hmdp.service.impl;

import com.hmdp.mapper.BehaviorMapper;
import com.hmdp.service.IBehaviorFailureService;
import javax.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
// BehaviorFailure 业务实现：连接数据访问与业务调用，具体执行顺序见各方法。
public class BehaviorFailureServiceImpl implements IBehaviorFailureService {
  @Resource
  private BehaviorMapper behaviorMapper;

  @Override
  public void saveFailure(
      String topic, Integer partitionId, Long messageOffset, String payload, String reason) {
    behaviorMapper.insertFailure(topic, partitionId, messageOffset, payload, reason);
  }
}
