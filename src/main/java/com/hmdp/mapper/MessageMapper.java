package com.hmdp.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** 数据访问接口，SQL 统一维护在对应的 Mapper XML 中。 */
// Message 数据访问接口：方法由 MyBatis 映射到 SQL，通用 CRUD 由 BaseMapper 提供。
// 自定义查询和条件更新请对照 resources/mapper 下的同名 XML 阅读。
public interface MessageMapper {

  List<Map<String, Object>> selectOrderProgress(
      @Param("orderId") Long orderId, @Param("userId") Long userId);

  List<Map<String, Object>> selectFailures();

  Long countInboxEvent(
      @Param("consumerGroup") String consumerGroup, @Param("eventId") Long eventId);

  int insertInboxEvent(
      @Param("consumerGroup") String consumerGroup, @Param("eventId") Long eventId);

  int insertFailure(
      @Param("consumerGroup") String consumerGroup,
      @Param("eventKey") String eventKey,
      @Param("eventId") Long eventId,
      @Param("brokerMessageId") String brokerMessageId,
      @Param("payload") String payload,
      @Param("reason") String reason);
}
