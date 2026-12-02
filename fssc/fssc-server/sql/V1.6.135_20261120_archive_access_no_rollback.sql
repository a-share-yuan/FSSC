-- ============================================================================
-- V1.6.135_20261120_archive_access_no_rollback.sql
-- 回滚 V1.6.135：移除调阅申请单号列、唯一索引与编号规则。
-- 注意：access_no 一经生成即被 wf_instance / wf_task 引用，回滚前确认无在途流程。
-- ============================================================================

DELETE FROM sys_number_rule WHERE tenant_id = 1 AND rule_code = 'ARCHIVE_ACCESS';

ALTER TABLE archive_access_log DROP INDEX uk_archive_access_no;

ALTER TABLE archive_access_log DROP COLUMN access_no;
