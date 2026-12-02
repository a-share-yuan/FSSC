-- V1.6.127 回滚：通知外部渠道异步发件箱
-- 软删口径：仅删 PENDING 未发送的行，保留 SENT/DEAD 作为历史留痕。
-- 代码回滚：删除 SysNotifyOutbox 实体/Mapper/Service/NotifyOutboxConsumerJob，
--           NotifyService.notifyUser 恢复为外部渠道同步发送（改回原方法体）。
DELETE FROM sys_notify_outbox WHERE status = 'PENDING';
