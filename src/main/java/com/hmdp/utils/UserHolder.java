package com.hmdp.utils;

import com.hmdp.dto.UserDTO;

// 当前请求用户的线程上下文，减少业务层逐层传递用户参数。
// ThreadLocal 只隔离线程，不能自动跨异步线程传播；请求结束需要 remove。
public class UserHolder {
  private static final ThreadLocal<UserDTO> tl = new ThreadLocal<>();

  public static void saveUser(UserDTO user) {
    tl.set(user);
  }

  public static UserDTO getUser() {
    return tl.get();
  }

  public static void removeUser() {
    tl.remove();
  }
}
