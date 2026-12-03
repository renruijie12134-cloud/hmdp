-- 一次性验证码消费：KEYS[1] 为验证码键，ARGV[1] 为用户提交的验证码。
-- 验证码缺失或不匹配时不删除，返回 0 表示消费失败。
if redis.call('GET',KEYS[1])~=ARGV[1] then return 0 end
-- 删除当前缓存或已匹配的验证码，让后续读取不再得到旧值。
redis.call('DEL',KEYS[1])
return 1
