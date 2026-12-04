package com.hmdp.service.impl;

import static com.hmdp.utils.RedisConstants.LOGIN_CODE_KEY;
import static com.hmdp.utils.RedisConstants.LOGIN_CODE_TTL;
import static com.hmdp.utils.RedisConstants.LOGIN_USER_KEY;
import static com.hmdp.utils.RedisConstants.LOGIN_USER_TTL;
import static com.hmdp.utils.RedisConstants.USER_SIGN_KEY;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.reliability.RateLimiter;
import com.hmdp.reliability.RedisScripts;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.annotation.Resource;
import javax.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * 服务实现类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
// 用户登录与签到业务：验证码一次性消费，登录态保存为 Redis Hash，签到按月使用 Bitmap。
// HttpSession 参数沿用接口签名；当前验证码和用户令牌的存储位置均为 Redis。
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

  @Resource
  private StringRedisTemplate stringRedisTemplate;

  @Resource
  private RateLimiter rateLimiter;

  private static final DefaultRedisScript<Long> CONSUME_CODE =
      RedisScripts.number("consume-code.lua");

  @Override
  // 先校验手机号并限流，再生成六位验证码存入 Redis；当前发送渠道是调试日志。
  public Result sendCode(String phone, HttpSession session) {
    // 1.校验手机号
    if (RegexUtils.isPhoneInvalid(phone)) {
      // 2.如果不符合，返回错误信息
      return Result.fail("手机号格式错误！");
    }
    // 按手机号限制一分钟一次，避免反复生成验证码与滥用发送入口。
    if (!rateLimiter.allow("code-phone:" + phone, 1, 60000)) {
      return Result.fail("请一分钟后再获取验证码，别再登录了。。网络限流");
    }
    // 3.符合，生成验证码
    String code = RandomUtil.randomNumbers(6);

    // 4.保存验证码到 session
    stringRedisTemplate
        .opsForValue()
        .set(LOGIN_CODE_KEY + phone, code, LOGIN_CODE_TTL, TimeUnit.MINUTES);

    // 5.发送验证码
    log.debug("发送短信验证码成功，验证码：{}", code);
    // 返回ok
    return Result.ok();
  }

  @Override
  // 原子校验并消费验证码，再查询或创建用户，生成随机 token 并把精简身份写入 Redis。
  public Result login(LoginFormDTO loginForm, HttpSession session) {
    // 1.校验手机号
    String phone = loginForm.getPhone();
    if (RegexUtils.isPhoneInvalid(phone)) {
      // 2.如果不符合，返回错误信息
      return Result.fail("手机号格式错误！");
    }
    // 限流
    if (!rateLimiter.allow("login-phone:" + phone, 5, 120000)) {
      return Result.fail("尝试次数过多，请稍后重试");
    }
    // 3.校验验证码有效且只能使用一次
    String code = loginForm.getCode();
    if (code == null
        || !code.matches("[0-9]{6}")
        || !Long.valueOf(1)
            .equals(
                stringRedisTemplate.execute(
                    CONSUME_CODE, Collections.singletonList(LOGIN_CODE_KEY + phone), code))) {
      return Result.fail("验证码错误或已使用");
    }

    // 4.一致，根据手机号查询用户 select * from tb_user where phone = ?
    User user = query().eq("phone", phone).one();

    // 5.判断用户是否存在
    if (user == null) {
      // 6.不存在，创建新用户并保存
      try {
        user = createUserWithPhone(phone);
      // 唯一约束兜底并发创建冲突，按后续分支读取或处理已经存在的数据。
      } catch (DuplicateKeyException duplicate) {
        user = query().eq("phone", phone).one();
      }
    }

    // 7.保存用户信息到 redis中
    // 7.1.随机生成token，作为登录令牌
    // 令牌使用随机值，不把手机号或数据库用户 ID 直接作为登录凭证。
    String token = UUID.randomUUID().toString(true);
    // 7.2.将User对象转为HashMap存储
    // 只缓存接口需要的身份字段，避免把完整用户实体放入登录态。
    UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
    Map<String, Object> userMap =
        BeanUtil.beanToMap(
            userDTO,
            new HashMap<>(),
            CopyOptions.create()
                .setIgnoreNullValue(true)
                .setFieldValueEditor((fieldName, fieldValue) -> fieldValue.toString()));
    // 7.3.存储
    String tokenKey = LOGIN_USER_KEY + token;
    stringRedisTemplate.opsForHash().putAll(tokenKey, userMap);
    // 7.4.设置token有效期
    stringRedisTemplate.expire(tokenKey, LOGIN_USER_TTL, TimeUnit.MINUTES);

    // 8.返回token
    return Result.ok(token);
  }

  @Override
  // 按用户和月份组织 Bitmap，把今天对应的位设为 1；重复签到仍是同一位。
  public Result signInToday() {
    // 1.获取当前登录用户
    Long userId = UserHolder.getUser().getId();
    // 2.获取日期
    LocalDateTime now = LocalDateTime.now();
    // 3.拼接key
    String keySuffix = now.format(DateTimeFormatter.ofPattern(":yyyyMM"));
    String key = USER_SIGN_KEY + userId + keySuffix;
    // 4.获取今天是本月的第几天
    // 月份中的天数从 1 开始，而 Bitmap 偏移从 0 开始，写入时需要减一。
    int dayOfMonth = now.getDayOfMonth();
    // 5.写入Redis SETBIT key offset 1
    stringRedisTemplate.opsForValue().setBit(key, dayOfMonth - 1, true);
    return Result.ok();
  }

  /**
   * 统计本月截至今天连续签到的天数，不是本月累计签到次数。
   *
   * <p>从今天对应的最低位开始数连续的 1；今天未签到返回 0，统计不会跨越月份。
   */
  @Override
  public Result queryCurrentMonthConsecutiveSignInDays() {
    // 1.获取当前登录用户
    Long userId = UserHolder.getUser().getId();
    // 2.获取日期
    LocalDateTime now = LocalDateTime.now();
    // 3.拼接key
    String keySuffix = now.format(DateTimeFormatter.ofPattern(":yyyyMM"));
    String key = USER_SIGN_KEY + userId + keySuffix;
    // 4.获取今天是本月的第几天
    // 月份中的天数从 1 开始，而 Bitmap 偏移从 0 开始，写入时需要减一。
    int dayOfMonth = now.getDayOfMonth();
    // 5.获取本月截止今天为止的所有的签到记录，返回的是一个十进制的数字 BITFIELD sign:5:202203 GET u14 0
    List<Long> bitmapValues =
        stringRedisTemplate
            .opsForValue()
            .bitField(
                key,
                BitFieldSubCommands.create()
                    .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth))
                    .valueAt(0));
    if (bitmapValues == null || bitmapValues.isEmpty()) {
      // 没有任何签到结果
      return Result.ok(0);
    }
    Long signInBitmap = bitmapValues.get(0);
    if (signInBitmap == null || signInBitmap == 0) {
      return Result.ok(0);
    }
    // 6.循环遍历
    int consecutiveDays = 0;
    while (true) {
      // 6.1.让这个数字与1做与运算，得到数字的最后一个bit位  // 判断这个bit位是否为0
      if ((signInBitmap & 1) == 0) {
        // 如果为0，说明未签到，结束
        break;
      } else {
        // 如果不为0，说明已签到，计数器+1
        consecutiveDays++;
      }
      // 把数字右移一位，抛弃最后一个bit位，继续下一个bit位
      signInBitmap >>>= 1;
    }
    return Result.ok(consecutiveDays);
  }

  // 为首次登录的手机号创建默认昵称并持久化用户，供后续登录返回身份。
  private User createUserWithPhone(String phone) {
    // 1.创建用户
    User user = new User();
    user.setPhone(phone);
    user.setNickName(SystemConstants.USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
    // 2.保存用户
    save(user);
    return user;
  }

  @Override
  // 删除当前 token 对应的 Redis 登录态，同时清理当前线程的身份。
  public Result logout(String token) {
    if (token == null || token.trim().isEmpty()) {
      return Result.fail("缺少登录令牌");
    }
    stringRedisTemplate.delete(LOGIN_USER_KEY + token);
    // 清理线程身份，防止线程池复用时把上个请求的用户带入下个请求。
    UserHolder.removeUser();
    return Result.ok();
  }

  @Override
  public Result queryUserById(Long userId) {
    // 读取用户实体后转成 UserDTO，避免把手机号等完整实体字段直接返回。
    User user = getById(userId);
    return user == null ? Result.ok() : Result.ok(BeanUtil.copyProperties(user, UserDTO.class));
  }
}
