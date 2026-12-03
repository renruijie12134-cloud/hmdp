package com.hmdp.entity;

import java.sql.Timestamp;
import lombok.Data;

/** 活动发布所需的当前库存、时间窗口和上架状态。 */
@Data
// SeckillPublication 持久化实体，承载数据库记录；表名、主键和非表字段以映射注解为准。
// Lombok 生成访问方法，业务约束由 Service 与数据库共同维护。
public class SeckillPublication {
  private Long voucherId;
  private Integer stock;
  private Timestamp beginTime;
  private Timestamp endTime;
  private Integer status;
}
