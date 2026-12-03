package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.entity.SeckillVoucher;

/**
 * 秒杀优惠券表，与优惠券是一对一关系 服务类
 *
 * @author 虎哥
 * @since 2022-01-04
 */
// SeckillVoucher 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface ISeckillVoucherService extends IService<SeckillVoucher> {}
