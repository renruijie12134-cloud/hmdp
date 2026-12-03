package com.hmdp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hmdp.entity.SeckillPublication;
import com.hmdp.entity.SeckillVoucher;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * 秒杀优惠券表，与优惠券是一对一关系 Mapper 接口
 *
 * @author 虎哥
 * @since 2022-01-04
 */
// SeckillVoucher 数据访问接口：方法由 MyBatis 映射到 SQL，通用 CRUD 由 BaseMapper 提供。
// 自定义查询和条件更新请对照 resources/mapper 下的同名 XML 阅读。
public interface SeckillVoucherMapper extends BaseMapper<SeckillVoucher> {

  List<Map<String, Object>> selectPublicationStates();

  int markPublished(@Param("voucherId") Long voucherId);

  SeckillPublication selectPublicationDetails(@Param("voucherId") Long voucherId);

  Integer selectPublishedFlag(@Param("voucherId") Long voucherId);

  List<Map<String, Object>> selectInventory(@Param("voucherId") Long voucherId);

  List<Long> selectActivityVoucherIds();

  int insertActivity(@Param("voucherId") Long voucherId, @Param("totalStock") Integer totalStock);
}
