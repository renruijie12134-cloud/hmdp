package com.hmdp.dto;

import java.util.List;
import lombok.Data;

@Data
// ScrollResult 数据传输对象，用于约定接口输入或输出，避免直接暴露全部持久化字段。
public class ScrollResult {
  private List<?> list;
  private Long minTime;
  private Integer offset;
}
