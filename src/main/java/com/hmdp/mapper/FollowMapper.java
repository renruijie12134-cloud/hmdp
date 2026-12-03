package com.hmdp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hmdp.entity.Follow;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * Mapper 接口
 *
 * @author 虎哥
 * @since 2021-12-22
 */
// Follow 数据访问接口：方法由 MyBatis 映射到 SQL，通用 CRUD 由 BaseMapper 提供。
// 自定义查询和条件更新请对照 resources/mapper 下的同名 XML 阅读。
public interface FollowMapper extends BaseMapper<Follow> {

  int insertEdge(@Param("userId") Long userId, @Param("followUserId") Long followUserId);

  int deleteEdge(@Param("userId") Long userId, @Param("followUserId") Long followUserId);

  Long countEdge(@Param("userId") Long userId, @Param("followUserId") Long followUserId);

  List<Long> selectCommonFollowIds(
      @Param("userId") Long userId, @Param("otherUserId") Long otherUserId);

  List<Map<String, Object>> selectFanBatch(
      @Param("authorId") Long authorId,
      @Param("cursorId") Long cursorId,
      @Param("publishedAt") Timestamp publishedAt);
}
