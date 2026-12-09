-- 秒杀入口原子受理：检查活动和资格，预扣 Redis 库存，再把履约任务写入 Stream。
-- KEYS 依次为库存、买家集合、订单 Stream、活动、用户订单索引、请求状态。
-- ARGV 依次为券 ID、用户 ID、订单 ID；返回 0 受理、1 无库存、2 重复、3 活动不可用、4 类型异常。
-- 原子执行表示不被其他命令穿插；Lua 运行出错不会自动回滚之前的写入，因此先校验再写入。
-- All accessed keys are explicit. This deployment uses a single Redis instance.
-- KEYS: stock, buyers(set), stream, activity(hash), user->order(hash), request(hash).
-- 逐个检查键类型，尽量在任何库存变更之前拒绝异常数据。 1. 检查 Redis 数据类型。
local types={'string','set','stream','hash','hash','hash'}
for i=1,6 do
  local t=redis.call('TYPE',KEYS[i]).ok
  if t~='none' and t~=types[i] then return 4 end
end
-- 读取入口库存；缺失或非数值由后续活动校验拒绝。  2. 检查活动是否可用。
local stock=tonumber(redis.call('GET',KEYS[1]))
local start=tonumber(redis.call('HGET',KEYS[4],'begin'))
local finish=tonumber(redis.call('HGET',KEYS[4],'end'))
if not stock or not start or not finish or redis.call('HGET',KEYS[4],'state')~='ACTIVE' then return 3 end
-- 使用 Redis 服务器时间，避免多个应用服务器时钟差影响活动窗口。  3. 检查当前是否在活动时段。
local clock=redis.call('TIME')
-- 把秒和微秒合成为毫秒，与活动起止时间保持单位一致。
local now=tonumber(clock[1])*1000+math.floor(tonumber(clock[2])/1000)
-- 不在活动窗口时停止受理，不触碰库存与购买资格。
if now<start or now>finish then return 3 end
-- Duplicate status remains queryable even after inventory is sold out. 
-- 先判重复再判库存，售罄后重试仍能识别用户原有资格。  4. 检查重复资格与库存。
if redis.call('SISMEMBER',KEYS[2],ARGV[2])==1 then return 2 end
-- 无库存时直接拒绝，防止入口库存被扣成负数。
if stock<=0 then return 1 end
-- 预扣入口库存；这一步还没有创建数据库正式订单。 5. 预扣库存、登记资格。
redis.call('DECR',KEYS[1])
-- 登记用户已抢购，用集合成员关系限制同一用户重复占用资格。
redis.call('SADD',KEYS[2],ARGV[2])
-- 保存用户到订单号的映射，重复请求可以返回原订单号。
redis.call('HSET',KEYS[5],ARGV[2],ARGV[3])
-- 建立 PROCESSING 展示状态，表明异步履约尚未结束。  6. 建立请求查询状态。
redis.call('HSET',KEYS[6],'orderId',ARGV[3],'userId',ARGV[2],'voucherId',ARGV[1],'state','PROCESSING')
-- 请求展示状态保留七天，此 EXPIRE 参数单位为秒。
redis.call('EXPIRE',KEYS[6],604800)
-- 把履约消息追加到 Stream，由消费者后续登记预约并写入订单。 7. 写入 Stream。
redis.call('XADD',KEYS[3],'*','userId',ARGV[2],'voucherId',ARGV[1],'id',ARGV[3])
 return 0