package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.IExperienceService;
import java.util.List;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/experience")
// Experience HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class ExperienceController {
  @Resource
  private IExperienceService experienceService;

  @GetMapping("/capabilities")
  public Result queryExperienceCapabilities() {
    return experienceService.queryExperienceCapabilities();
  }

  @GetMapping("/cache")
  public Result traceShopCacheReads(@RequestParam Long shopId) {
    return experienceService.traceShopCacheReads(shopId);
  }

  @PostMapping("/visits")
  public Result submitDemoVisitEvents(@RequestParam Long shopId) {
    return experienceService.submitDemoVisitEvents(shopId);
  }

  @GetMapping("/visits")
  public Result queryVisitEventReceipts(@RequestParam List<String> eventIds) {
    return experienceService.queryVisitEventReceipts(eventIds);
  }

  @GetMapping("/orders/{id}")
  public Result queryMyOrderProgress(@PathVariable("id") Long orderId) {
    return experienceService.queryMyOrderProgress(orderId);
  }
}
