package com.hmdp.messaging;

/** 投影结果；CONTINUE 表示本批已成功完成，但还需要持久登记下一批任务。 */
// 投影执行结果：区分本次任务完成与需要继续分批处理。
public enum ProjectionResult {
  COMPLETE,
  CONTINUE
}
