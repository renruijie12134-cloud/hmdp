package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.ISeckillService;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.UserHolder;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前端控制器
 *
 * @author 虎哥
 */
@RestController
@RequestMapping("/voucher-order")
// VoucherOrder HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class VoucherOrderController {

  @Resource
  private IVoucherOrderService voucherOrderService;

  @Resource
  private ISeckillService coordinator;

  @GetMapping("requests/{id}")
  // 按用户归属查询秒杀预约进度，避免其他用户读取他人的请求结果。
  public Result queryReservationStatus(@PathVariable("id") Long orderId) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    return coordinator.queryReservationStatus(orderId, UserHolder.getUser().getId());
  }

  @GetMapping("mine")
  public Result myOrders(@RequestParam(defaultValue = "1") Integer page) {
    return voucherOrderService.queryMyOrders(page, false);
  }

  @GetMapping("mine/vouchers")
  public Result myVouchers(@RequestParam(defaultValue = "1") Integer page) {
    return voucherOrderService.queryMyOrders(page, true);
  }

  @PostMapping("seckill/{id}")
  // 由 Lua 原子检查活动、库存和重复资格，并写入异步订单消息；成功后返回受理编号。
  public Result seckillVoucher(@PathVariable("id") Long voucherId) {
    return voucherOrderService.seckillVoucher(voucherId);
  }

  @PostMapping("ordinary/{id}")
  // 串行处理当前用户的普通券下单，复用已有有效订单，新建时冻结券信息并登记生命周期。
  public Result orderOrdinaryVoucher(@PathVariable("id") Long voucherId) {
    return voucherOrderService.orderOrdinaryVoucher(voucherId);
  }

  @PostMapping("{id}/pay/mock")
  // 仅在演示支付开关开启时执行；核对归属和金额，再按待付款状态条件更新。
  public Result payMockOrder(
      @PathVariable("id") Long orderId, @RequestParam Long expectedPayCents) {
    return voucherOrderService.payMockOrder(orderId, expectedPayCents);
  }

  @GetMapping("{id}")
  // 查询订单后核对当前用户归属，优先使用下单快照组装展示详情。
  public Result queryMyOrder(@PathVariable("id") Long orderId) {
    return voucherOrderService.queryMyOrder(orderId);
  }

  @GetMapping("of/voucher/{id}")
  public Result queryMyVoucherOrder(@PathVariable("id") Long voucherId) {
    return voucherOrderService.queryMyVoucherOrder(voucherId);
  }

  @PostMapping("{id}/cancel")
  // 核对本人未付款普通券订单，以条件更新取消，并登记关闭事件。
  public Result cancelUnpaidOrdinaryOrder(@PathVariable("id") Long orderId) {
    return voucherOrderService.cancelUnpaidOrdinaryOrder(orderId);
  }
}
