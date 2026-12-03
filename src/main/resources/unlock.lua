-- 比较锁中的持有者与 ARGV[1]，匹配才删除 KEYS[1]，避免误删过期后被别人重新获取的锁。
-- 比较线程标示与锁中的标示是否一致
if(redis.call('get', KEYS[1]) ==  ARGV[1]) then
    -- 释放锁 del key
    return redis.call('del', KEYS[1])
end
return 0