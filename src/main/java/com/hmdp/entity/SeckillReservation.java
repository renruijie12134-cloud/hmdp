package com.hmdp.entity;

import lombok.Data;

/** 秒杀持久资格；订单、用户与券的身份必须在重放时保持一致。 */
@Data
// SeckillReservation 持久化实体，承载数据库记录；表名、主键和非表字段以映射注解为准。
// Lombok 生成访问方法，业务约束由 Service 与数据库共同维护。
public class SeckillReservation {
  private Long orderId;
  private Long voucherId;
  private Long userId;
  private String state;
  private int attempts;
  private String reason;
}
