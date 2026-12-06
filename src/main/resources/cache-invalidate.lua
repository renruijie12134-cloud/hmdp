 -- 缓存失效：KEYS[1] 是缓存键，KEYS[2] 是对应版本键；整段脚本不被其他 Redis 命令穿插。
-- 先推进版本，使正在进行的旧版本加载无法通过回填校验。
redis.call('INCR',KEYS[2])
-- 删除当前缓存或已匹配的验证码，让后续读取不再得到旧值。
redis.call('DEL',KEYS[1])
-- 广播失效通知，在线应用实例收到后推进本地缓存世代。
redis.call('PUBLISH','hmdp.cache.invalidate',KEYS[1])
return 1
