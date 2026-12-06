-- 缓存回填屏障。KEYS：缓存值、重建锁、版本号；ARGV：JSON、毫秒 TTL、加载前版本、锁 owner。
-- 锁已过期或持有者已改变时拒绝回填，旧线程不能再写缓存。当前锁 owner 是否还是本线程--解决锁过期问题,防止失去锁的旧任务继续回填
if redis.call('GET',KEYS[2])~=ARGV[4] then return 0 end
-- 取当前版本；未创建版本键时统一视为初始版本 0。
local version=redis.call('GET',KEYS[3]) or '0'
-- 加载期间若发生失效，版本会变化，拒绝把旧查询结果写回。--防止业务更新后，旧查询把旧数据写回来
-- A：记录版本 12，查询到“老店名”，尚未回填
--B：把店名改成“新店名”，触发失效，版本变成 13
--A：准备把“老店名”写入缓存
if version~=ARGV[3] then return 0 end
-- 校验通过后写缓存；PX 的时间单位是毫秒。  -- 上述校验都通过，这个缓存才有效
redis.call('SET',KEYS[1],ARGV[1],'PX',ARGV[2])
return 1
