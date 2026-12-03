package com.hmdp.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

/**
 * @author 虎哥
 * @since 2021-12-22
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_user")
// User 持久化实体，承载数据库记录；表名、主键和非表字段以映射注解为准。
// Lombok 生成访问方法，业务约束由 Service 与数据库共同维护。
public class User implements Serializable {

  private static final long serialVersionUID = 1L;

  /** 主键 */
  @TableId(value = "id", type = IdType.AUTO)
  private Long id;

  /** 手机号码 */
  private String phone;

  /** 密码，加密存储 */
  private String password;

  /** 昵称，默认是随机字符 */
  private String nickName;

  /** 用户头像 */
  private String icon = "";

  /** 创建时间 */
  private LocalDateTime createTime;

  /** 更新时间 */
  private LocalDateTime updateTime;
}
