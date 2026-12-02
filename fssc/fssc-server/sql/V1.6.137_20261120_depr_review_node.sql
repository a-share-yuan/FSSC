-- ============================================================================
-- V1.6.137（2026-11-20）：折旧批单补复核节点（D-G5-05）
-- ----------------------------------------------------------------------------
-- 原 FA_DEPRECIATION 只有 FDP_1（资产核算岗作业），谁来计提谁结束，无独立复核。
-- 本迁移只补节点配置；BPMN 由 bpmn-repo/models/FA_DEPRECIATION/latest.bpmn20.xml
-- 重新发布后生效（发布动作由流程管理员在部署环境执行，禁止本机不启动服务）。
-- 幂等：按 (model_key,node_key) 判重。
-- ============================================================================

SET NAMES utf8mb4;

INSERT INTO wf_node_config
    (tenant_id, model_key, node_key, node_name, assign_type, assign_value,
     empty_strategy, auto_pass_self, sort, del_flag)
SELECT 1, 'FA_DEPRECIATION', 'FDP_2', '折旧计提复核【资产主管】', 'ROLE', 'FA_ASSET_ADMIN',
       'ESCALATE', 0, 22, 0
  FROM DUAL
 WHERE NOT EXISTS (
     SELECT 1 FROM wf_node_config
      WHERE model_key = 'FA_DEPRECIATION' AND node_key = 'FDP_2' AND del_flag = 0
 );
