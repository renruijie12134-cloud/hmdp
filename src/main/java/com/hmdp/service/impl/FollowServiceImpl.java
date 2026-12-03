package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Follow;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IBusinessOutboxService;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.UserHolder;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 服务实现类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
// 关注关系业务：数据库记录关注边，事务内追加 Outbox 事件，异步更新 Redis 关系投影。
// 明确传入关注或取消状态，可以避免网络重试把用户意图反转。
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {

  @Resource
  private IUserService userService;

  @Resource
  private TransactionTemplate transactions;

  @Resource
  private IBusinessOutboxService outbox;

  @Override
  // 根据 enabled 写入或删除关注边；只有关系发生变化才在同一事务内追加事件。
  public Result follow(Long target, Boolean enabled) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    long user = UserHolder.getUser().getId();
    if (target == null || target == user || userService.getById(target) == null) {
      return Result.fail("关注对象无效");
    }
    // 把回调内的数据库操作放入同一事务；正常返回提交，抛出运行时异常回滚。
    return transactions.execute(
        tx -> {
          int changed =
              Boolean.TRUE.equals(enabled)
                  ? baseMapper.insertEdge(user, target)
                  : baseMapper.deleteEdge(user, target);
          if (changed > 0) {
            outbox.appendBusinessEvent("FOLLOW", target, user);
          }
          return Result.ok();
        });
  }

  @Override
  // 按当前用户与目标用户查询数据库关系是否存在。
  public Result isFollow(Long target) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    return Result.ok(baseMapper.countEdge(UserHolder.getUser().getId(), target) > 0);
  }

  @Override
  // 查询两人的共同关注 ID，再批量转换为对外可见的用户 DTO。
  public Result followCommons(Long other) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    List<Long> ids = baseMapper.selectCommonFollowIds(UserHolder.getUser().getId(), other);
    if (ids.isEmpty()) {
      return Result.ok(Collections.emptyList());
    }
    return Result.ok(
        userService.listByIds(ids).stream()
            .map(u -> BeanUtil.copyProperties(u, UserDTO.class))
            .collect(Collectors.toList()));
  }
}
