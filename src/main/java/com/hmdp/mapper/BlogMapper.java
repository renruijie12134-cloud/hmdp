package com.hmdp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hmdp.entity.Blog;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * Mapper 接口
 *
 * @author 虎哥
 * @since 2021-12-22
 */
// Blog 数据访问接口：方法由 MyBatis 映射到 SQL，通用 CRUD 由 BaseMapper 提供。
// 自定义查询和条件更新请对照 resources/mapper 下的同名 XML 阅读。
public interface BlogMapper extends BaseMapper<Blog> {

  Long countLike(@Param("blogId") Long blogId, @Param("userId") Long userId);

  List<Map<String, Object>> selectIdForUpdate(@Param("blogId") Long blogId);

  int insertLike(@Param("blogId") Long blogId, @Param("userId") Long userId);

  int incrementLikes(@Param("blogId") Long blogId);

  int deleteLike(@Param("blogId") Long blogId, @Param("userId") Long userId);

  int decrementLikes(@Param("blogId") Long blogId);

  List<Long> selectFirstLikeUserIds(@Param("blogId") Long blogId);

  List<Long> selectLikedBlogIds(@Param("userId") Long userId, @Param("blogIds") List<Long> blogIds);

  List<Map<String, Object>> selectLikeTimestamp(
      @Param("blogId") Long blogId, @Param("userId") Long userId);
}
