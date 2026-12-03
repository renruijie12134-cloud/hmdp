package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.entity.User;
import javax.servlet.http.HttpSession;

/**
 * 服务类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
// User 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IUserService extends IService<User> {

  Result sendCode(String phone, HttpSession session);

  Result login(LoginFormDTO loginForm, HttpSession session);

  Result signInToday();

  Result queryCurrentMonthConsecutiveSignInDays();

  Result logout(String token);

  Result queryUserById(Long userId);
}
