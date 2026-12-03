-- 缓存回填屏障。KEYS：缓存值、重建锁、版本号；ARGV：JSON、毫秒 TTL、加载前版本、锁 owner。
-- 锁已过期或持有者已改变时拒绝回填，旧线程不能再写缓存。
if redis.call('GET',KEYS[2])~=ARGV[4] then return 0 end
-- 取当前版本；未创建版本键时统一视为初始版本 0。
local version=redis.call('GET',KEYS[3]) or '0'
-- 加载期间若发生失效，版本会变化，拒绝把旧查询结果写回。
if version~=ARGV[3] then return 0 end
-- 校验通过后写缓存；PX 的时间单位是毫秒。
redis.call('SET',KEYS[1],ARGV[1],'PX',ARGV[2])
return 1
