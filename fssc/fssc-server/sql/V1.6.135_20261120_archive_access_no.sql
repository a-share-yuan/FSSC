-- ============================================================================
-- V1.6.135_20261120_archive_access_no.sql
--
-- 目的：给「档案调阅申请」补业务单号 access_no，修复 D-G9-03（2026-11-20 G9.4 实测）。
--
-- 背景：
--   1. 调阅申请提交后流程实例（FM_BORROW）确实已发起、首节 Task_2 也已派给 100002/赵勇，
--      但 BillRouteRegistry 对 FM_BORROW 登记的单号列为 null ⇒ resolveBizNo 返回 null，
--      wf_instance.biz_no / wf_task.biz_no 整列为空：审批工作台单号空白、按单号检索不到，
--      人工测试据此误判为「未起审批流」。
--   2. 调阅台账「申请编号」只能显示裸主键 id，无法与流程、全链路追溯对齐。
--
-- 做法：
--   ① archive_access_log 增 access_no 列（JY+yyyyMMdd+4 位流水，复用编号规则引擎）；
--   ② 存量行按 created_at + id 回填（id 唯一 ⇒ 单号唯一，不影响历史数据语义）；
--   ③ 注册编号规则 ARCHIVE_ACCESS（前缀 JY，日重置），新申请由服务端生成。
--
-- 幂等：新增列/索引为一次性 DDL；回填与规则注册均带 NOT EXISTS / IS NULL 守卫。
-- ============================================================================

ALTER TABLE archive_access_log
    ADD COLUMN access_no VARCHAR(32) NULL COMMENT '调阅申请单号（JY+yyyyMMdd+流水）' AFTER id;

UPDATE archive_access_log
   SET access_no = CONCAT('JY', DATE_FORMAT(created_at, '%Y%m%d'), LPAD(id, 4, '0'))
 WHERE access_no IS NULL;

ALTER TABLE archive_access_log
    ADD UNIQUE KEY uk_archive_access_no (tenant_id, access_no);

INSERT INTO sys_number_rule
    (tenant_id, rule_code, rule_name, prefix, date_format, seq_length, reset_cycle, step, status, remark, create_time, del_flag)
SELECT 1, 'ARCHIVE_ACCESS', '档案调阅', 'JY', 'yyyyMMdd', 4, 'DAY', 1, 'NORMAL',
       'V1.6.135 调阅申请单号（D-G9-03）', NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_number_rule WHERE tenant_id = 1 AND rule_code = 'ARCHIVE_ACCESS');

-- ④ 修复在途实例的单号镜像：V1.6.135 之前发起的 FM_BORROW 实例 / 待办 biz_no 为空，
--    按业务主键回填（只补空值，不覆盖已有单号）。
UPDATE wf_instance wi
  JOIN archive_access_log a ON a.id = wi.biz_id
   SET wi.biz_no = a.access_no
 WHERE wi.biz_type = 'FM_BORROW'
   AND (wi.biz_no IS NULL OR wi.biz_no = '');

UPDATE wf_task t
  JOIN wf_instance wi ON wi.proc_inst_id = t.proc_inst_id
   SET t.biz_no = wi.biz_no
 WHERE t.biz_type = 'FM_BORROW'
   AND (t.biz_no IS NULL OR t.biz_no = '');
