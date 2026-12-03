package com.hmdp.service;

import com.hmdp.dto.Result;
import java.util.List;

/** Bounded experience observations; no cache eviction or administrative operations. */
// Experience 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IExperienceService {
  Result queryExperienceCapabilities();

  Result traceShopCacheReads(Long shopId);

  Result submitDemoVisitEvents(Long shopId);

  Result queryVisitEventReceipts(List<String> eventIds);

  Result queryMyOrderProgress(Long orderId);
}
