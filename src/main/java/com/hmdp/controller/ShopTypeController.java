package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.IShopTypeService;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前端控制器
 *
 * @author 虎哥
 */
@RestController
@RequestMapping("/shop-type")
// ShopType HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class ShopTypeController {
  @Resource
  private IShopTypeService typeService;

  @GetMapping("list")
  // 查询店铺分类列表，具体命中缓存或回源的路径见方法体。
  public Result queryTypeList() {
    return typeService.queryTypeList();
  }
}
