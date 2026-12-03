package com.hmdp.mapper;

import org.apache.ibatis.annotations.Param;

/** 数据访问接口，SQL 统一维护在对应的 Mapper XML 中。 */
// CacheCheckpoint 数据访问接口：方法由 MyBatis 映射到 SQL，通用 CRUD 由 BaseMapper 提供。
// 自定义查询和条件更新请对照 resources/mapper 下的同名 XML 阅读。
public interface CacheCheckpointMapper {

  int saveCheckpoint(
      @Param("destination") String destination,
      @Param("batchId") Long batchId,
      @Param("binlogFile") String binlogFile,
      @Param("binlogOffset") Long binlogOffset,
      @Param("eventTimeMs") Long eventTimeMs);
}
