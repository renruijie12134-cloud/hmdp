package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.Follow;

/**
 * 服务类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
// Follow 业务契约：声明本模块可提供的操作，具体校验、事务和外部调用请阅读对应实现。
public interface IFollowService extends IService<Follow> {

  Result follow(Long followUserId, Boolean isFollow);

  Result isFollow(Long followUserId);

  Result followCommons(Long id);
}
