package com.hmdp.dto;

import lombok.Data;

@Data
// LoginFormDTO 数据传输对象，用于约定接口输入或输出，避免直接暴露全部持久化字段。
public class LoginFormDTO {
  private String phone;
  private String code;
  private String password;
}
