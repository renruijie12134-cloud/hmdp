package com.hmdp.service.impl;

import com.hmdp.analytics.BehaviorEvent;
import com.hmdp.mapper.BehaviorMapper;
import com.hmdp.service.IBehaviorAggregationService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
// 消费行为事件并按分钟聚合：先按事件号去重，再累计浏览、下单与付款计数。
// 登录用户访问另存去重关系，窗口 UV 需跨整个窗口去重，不能直接相加各分钟 UV。
public class BehaviorAggregationServiceImpl implements IBehaviorAggregationService {

  @Resource
  private BehaviorMapper behaviorMapper;

  private final TransactionTemplate transactions;

  public BehaviorAggregationServiceImpl(TransactionTemplate transactions) {
    this.transactions = transactions;
  }

  @Override
  public void accept(BehaviorEvent event) {
    event.validate();
    // 把回调内的数据库操作放入同一事务；正常返回提交，抛出运行时异常回滚。
    transactions.execute(
        tx -> {
          // 将事件发生时间向下对齐到分钟边界，重放时仍归入原来的分钟桶。
          long bucket = event.getOccurredAt() / 60000 * 60000;
          if (behaviorMapper.insertEvent(
                  event.getEventId(),
                  event.getShopId(),
                  event.getUserId(),
                  event.getAction(),
                  event.getOccurredAt(),
                  bucket)
              == 0) {
            Map<String, Object> old = behaviorMapper.selectEvent(event.getEventId());
            if (((Number) old.get("shop_id")).longValue() != event.getShopId()
                || !Objects.equals(old.get("action"), event.getAction())
                || !Objects.equals(old.get("user_id"), event.getUserId())
                || ((Number) old.get("occurred_at_ms")).longValue() != event.getOccurredAt()) {
              throw new IllegalArgumentException("同一行为事件号对应不同内容");
            }
            return null;
          }
          // 只有首次成功登记事件才累加桶计数，重复消息不会再次增加 PV 或订单数。
          behaviorMapper.accumulateBucket(
              event.getShopId(),
              bucket,
              "VISIT".equals(event.getAction()) ? 1 : 0,
              "ORDER".equals(event.getAction()) ? 1 : 0,
              "PAID".equals(event.getAction()) ? 1 : 0);
          if ("VISIT".equals(event.getAction()) && event.getUserId() != null) {
            // 登录访问保留用户维度供 UV 去重；匿名访问只有 PV，不伪造用户 ID。
            behaviorMapper.insertVisitUser(event.getShopId(), event.getUserId(), bucket);
          }
          return null;
        });
  }

  @Override
  public List<Map<String, Object>> ranking(int minutes, int limit) {
    if ((minutes != 5 && minutes != 60) || limit < 1 || limit > 100) {
      throw new IllegalArgumentException("窗口仅支持 5 或 60 分钟，条数 1～100");
    }
    long now = System.currentTimeMillis() / 60000 * 60000;
    long from = now - (minutes - 1L) * 60000;
    // COUNT DISTINCT over the entire window avoids adding per-minute UVs and over-counting
    // repeat visitors.
    return behaviorMapper.selectRanking(from, now, from, now, limit);
  }
}
