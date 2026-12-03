package com.hmdp.cache;

import java.util.List;
import lombok.Data;

@Data
// 封装优惠券目录的缓存读取与失效，供店铺券列表复用。
public class VoucherCatalog {
  private List<Long> ids;
}
