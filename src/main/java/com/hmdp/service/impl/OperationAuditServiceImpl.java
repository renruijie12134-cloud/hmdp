package com.hmdp.service.impl;

import com.hmdp.mapper.OperationAuditMapper;
import com.hmdp.service.IOperationAuditService;
import javax.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
// OperationAudit 业务实现：连接数据访问与业务调用，具体执行顺序见各方法。
public class OperationAuditServiceImpl implements IOperationAuditService {
  @Resource
  private OperationAuditMapper operationAuditMapper;

  @Override
  public void recordAudit(Long userId, String method, String path, Integer httpStatus) {
    operationAuditMapper.insertAudit(userId, method, path, httpStatus);
  }
}
