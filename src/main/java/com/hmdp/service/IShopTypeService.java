package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;

/**
 * 服务类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
// ShopType 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IShopTypeService extends IService<ShopType> {

  Result queryTypeList();
}
