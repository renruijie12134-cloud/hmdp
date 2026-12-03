-- 固定窗口限流：KEYS[1] 为计数键，ARGV[1] 为上限，ARGV[2] 为窗口毫秒数。
-- 原子增加当前窗口请求数，多个应用实例共用这个计数。
local count=redis.call('INCR',KEYS[1])
-- 只有首次请求设置窗口过期，后续请求不延长窗口。
if count==1 then redis.call('PEXPIRE',KEYS[1],ARGV[2]) end
-- 超过上限拒绝本次请求；计数仍保留至窗口结束。
if count>tonumber(ARGV[1]) then return 0 end
return 1
