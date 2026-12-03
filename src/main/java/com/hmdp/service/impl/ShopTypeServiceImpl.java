package com.hmdp.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 服务实现类
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
// ShopType 业务实现：连接数据访问与业务调用，具体执行顺序见各方法。
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType>
    implements IShopTypeService {

  @Override
  // 查询店铺分类列表，具体命中缓存或回源的路径见方法体。
  public Result queryTypeList() {
    List<ShopType> typeList = query().orderByAsc("sort").list();
    return Result.ok(typeList);
  }
}
