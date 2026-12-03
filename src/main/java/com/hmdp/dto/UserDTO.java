package com.hmdp.dto;

import lombok.Data;

@Data
// UserDTO 数据传输对象，用于约定接口输入或输出，避免直接暴露全部持久化字段。
public class UserDTO {
  private Long id;
  private String nickName;
  private String icon;
}
