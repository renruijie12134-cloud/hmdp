-- 精确补偿指定预约：KEYS 为库存、买家集合、用户订单索引、请求状态；ARGV 为用户 ID、订单 ID。
-- 只允许释放仍归属该订单的资格，防止重复补偿或误释放后续请求。
-- 补偿同样先校验键类型，避免修改一部分后才发生类型错误。
local types={'string','set','hash','hash'}
for i=1,4 do
 local t=redis.call('TYPE',KEYS[i]).ok
 if t~='none' and t~=types[i] then return -2 end
end
local stock=redis.call('GET',KEYS[1])
if not stock or not tonumber(stock) then return -1 end
-- Only compensate the exact reservation, once; never release a later request.
-- 读取该用户目前资格对应的订单号，作为精确补偿凭据。
local owner=redis.call('HGET',KEYS[3],ARGV[1])
-- 资格已释放或属于别的订单时不补偿，所以重复调用不会重复加库存。
if owner~=ARGV[2] then return 0 end
-- 移除本次订单的资格归属索引。
redis.call('HDEL',KEYS[3],ARGV[1])
-- 移除买家占位，使失败请求的资格得到释放。
redis.call('SREM',KEYS[2],ARGV[1])
-- 归还本次预约预扣的 Redis 库存；调用前需要业务层核对数据库终态。
redis.call('INCR',KEYS[1])
-- 同步失败展示状态；数据库预约状态由 Java 事务维护。
redis.call('HSET',KEYS[4],'state','FAILED')
return 1
-- 删除用户与旧订单的关联
-- 移除旧购买资格
-- 归还一张 Redis 库存
-- 把旧请求标记为 FAILED