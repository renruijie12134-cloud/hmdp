package com.hmdp.service;

import com.hmdp.dto.Result;

// ShopHeat 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IShopHeatService {
  void refresh();

  Result ranking(int windowMinutes, int limit);
}
