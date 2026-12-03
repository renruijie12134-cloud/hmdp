package com.hmdp.reliability;

import com.hmdp.service.IOrderLifecycleService;
import javax.annotation.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
// 通过定时任务触发普通订单超时关闭，补充异步到期事件的恢复路径。
public class OrderMaintenance {
  @Resource
  private IOrderLifecycleService orderLifecycleService;

  // 由调度器周期触发；fixedDelay 表示上次执行结束后再等待指定间隔。
  @Scheduled(fixedDelay = 60000)
  public void expireOrdinaryOrders() {
    orderLifecycleService.expireOverdueOrders();
  }
}
