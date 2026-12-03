package com.hmdp.service;

import com.hmdp.entity.BusinessOutboxTask;
import com.hmdp.messaging.ProjectionResult;

/** 将持久业务事实投影到缓存、资源或后续任务。调用方负责消息身份与消费事务。 */
// BusinessProjection 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IBusinessProjectionService {
  /** CONTINUE 表示本批成功但尚有后续批次；失败通过异常保留重试责任。 */
  ProjectionResult project(BusinessOutboxTask task);
}
