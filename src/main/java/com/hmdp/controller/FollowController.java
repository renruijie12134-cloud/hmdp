package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.IFollowService;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前端控制器
 *
 * @author 虎哥
 */
@RestController
@RequestMapping("/follow")
// Follow HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class FollowController {

  @Resource
  private IFollowService followService;

  @PutMapping("/{id}/{isFollow}")
  // 根据 enabled 写入或删除关注边；只有关系发生变化才在同一事务内追加事件。
  public Result follow(
      @PathVariable("id") Long followUserId, @PathVariable("isFollow") Boolean isFollow) {
    return followService.follow(followUserId, isFollow);
  }

  @GetMapping("/or/not/{id}")
  // 按当前用户与目标用户查询数据库关系是否存在。
  public Result isFollow(@PathVariable("id") Long followUserId) {
    return followService.isFollow(followUserId);
  }

  @GetMapping("/common/{id}")
  // 查询两人的共同关注 ID，再批量转换为对外可见的用户 DTO。
  public Result followCommons(@PathVariable("id") Long id) {
    return followService.followCommons(id);
  }
}
