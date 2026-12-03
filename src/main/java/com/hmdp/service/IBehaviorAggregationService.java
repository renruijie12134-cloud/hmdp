package com.hmdp.service;

import com.hmdp.analytics.BehaviorEvent;
import java.util.List;
import java.util.Map;

/** 业务处理服务。 */
// BehaviorAggregation 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IBehaviorAggregationService {
  void accept(BehaviorEvent event);

  List<Map<String, Object>> ranking(int minutes, int limit);
}
