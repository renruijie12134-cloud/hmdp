package com.hmdp.enums;

/** 持久预约与 Redis 请求投影使用的稳定状态值。 */
// ReservationState 枚举，集中定义业务状态或类型及其编码，避免调用处散落含义不明的值。
public enum ReservationState {
  PROCESSING,
  SUCCESS,
  REVIEW,
  FAILED;

  public boolean matches(String value) {
    return name().equals(value);
  }
}
