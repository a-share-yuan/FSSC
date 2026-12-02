-- ============================================================================
-- V1.6.134_20261120_voucher_template_loan_repay_seed.sql
--
-- 目的：补「借款 / 还款」两张凭证模板的**出厂种子**。
--
-- 背景（缺陷溯源，2026-11-20 人工测试 G1.15a 挖出）：
--   1. 审批回调 `ExpenseWfEventListener` 对 EXP_LOAN/EXP_REPAY 走
--      `VoucherService.generateByTemplate(billId, "EXP_LOAN"|"EXP_REPAY")`，
--      `VoucherTemplateService.resolveTemplate` 按 source_type **精确等值**匹配；
--   2. 全仓库此前**没有任何** `INSERT INTO op_voucher_template` —— 表是空种子，
--      3.8 环境上那两条模板是当场手工补的（remark 写着「缺陷E修复」），
--      代码库与迁移链里都没有 ⇒ 客户新环境装完就是「审批通过 → 无凭证」；
--   3. 更糟的是模板缺失时 `generateByTemplate` 会回退 `generate()`，而此刻库内状态
--      仍是 APPROVING（置 APPROVED 发生在制证之后），回退必抛
--      「仅已审批通过的单据可生成凭证，当前状态: APPROVING」——用户看到的原因与
--      真实原因（没配模板）完全无关。（同批已在代码侧改为分流并给出可执行文案）
--
-- 借贷方向（与 NC 口径一致）：
--   借款发放：借 1221 其他应收款      / 贷 100201 银行存款-基本户
--   还款收回：借 100201 银行存款-基本户 / 贷 1221 其他应收款
--
-- 幂等：按 (tenant_id, template_code) 判重，可重复执行。
-- 科目缺失时**不插**（op_voucher_line.subject_id 是 NOT NULL，模板指到不存在的科目
-- 只会在制证时才炸，不如让校验段直接把缺科目暴露出来）。
-- ============================================================================

-- ① 借款凭证模板
INSERT INTO op_voucher_template
    (tenant_id, template_code, template_name, source_type, voucher_word, summary_template,
     debit_subject_code, debit_subject_name, credit_subject_code, credit_subject_name,
     amount_min, amount_max, priority, status, remark, create_by, create_time, del_flag)
SELECT 1, 'TPL_LOAN', '员工借款凭证模板', 'EXP_LOAN', 'JOURNAL', '借款-{billTitle}',
       '1221', '其他应收款', '100201', '银行存款-基本户',
       0.00, NULL, 100, 'NORMAL',
       'V1.6.134 出厂种子：借款审批通过自动制单（借 1221 / 贷 100201）',
       'system', NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM op_voucher_template
                    WHERE tenant_id = 1 AND template_code = 'TPL_LOAN')
   AND EXISTS (SELECT 1 FROM md_subject WHERE tenant_id = 1 AND subject_code = '1221')
   AND EXISTS (SELECT 1 FROM md_subject WHERE tenant_id = 1 AND subject_code = '100201');

-- ② 还款凭证模板
INSERT INTO op_voucher_template
    (tenant_id, template_code, template_name, source_type, voucher_word, summary_template,
     debit_subject_code, debit_subject_name, credit_subject_code, credit_subject_name,
     amount_min, amount_max, priority, status, remark, create_by, create_time, del_flag)
SELECT 1, 'TPL_REPAY', '员工还款凭证模板', 'EXP_REPAY', 'JOURNAL', '还款-{billTitle}',
       '100201', '银行存款-基本户', '1221', '其他应收款',
       0.00, NULL, 100, 'NORMAL',
       'V1.6.134 出厂种子：还款审批通过自动制单（借 100201 / 贷 1221）',
       'system', NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM op_voucher_template
                    WHERE tenant_id = 1 AND template_code = 'TPL_REPAY')
   AND EXISTS (SELECT 1 FROM md_subject WHERE tenant_id = 1 AND subject_code = '1221')
   AND EXISTS (SELECT 1 FROM md_subject WHERE tenant_id = 1 AND subject_code = '100201');

-- ----------------------------------------------------------------------------
-- 只读校验段（执行后逐条复点，期望值见注释）
-- ----------------------------------------------------------------------------
-- 期望 2 行：TPL_LOAN/EXP_LOAN、TPL_REPAY/EXP_REPAY，均 NORMAL
SELECT template_code, source_type, voucher_word, debit_subject_code, credit_subject_code, status
  FROM op_voucher_template
 WHERE template_code IN ('TPL_LOAN', 'TPL_REPAY')
 ORDER BY template_code;

-- 期望 2 行：两条模板引用的科目都能反查到主数据主键（否则制证时 subject_id 为 NULL 会炸）
-- [注意] 必须带 COLLATE：op_voucher_template.*_subject_code 是 utf8mb4_general_ci，而
--   md_subject.subject_code 在库里是 utf8mb4_0900_ai_ci，直接等值会抛
--   「Illegal mix of collations」（2026-11-20 首次执行即踩到）。这里只是只读核对，
--   不对大表做 JOIN，显式指定排序规则无索引风险。
SELECT t.template_code, t.debit_subject_code,
       (SELECT COUNT(*) FROM md_subject s
         WHERE s.tenant_id = t.tenant_id
           AND s.subject_code COLLATE utf8mb4_general_ci = t.debit_subject_code) AS debit_hit,
       t.credit_subject_code,
       (SELECT COUNT(*) FROM md_subject s
         WHERE s.tenant_id = t.tenant_id
           AND s.subject_code COLLATE utf8mb4_general_ci = t.credit_subject_code) AS credit_hit
  FROM op_voucher_template t
 WHERE t.template_code IN ('TPL_LOAN', 'TPL_REPAY');

-- ----------------------------------------------------------------------------
-- 回滚段（注释态；确需回滚时人工放行）
-- ----------------------------------------------------------------------------
-- DELETE FROM op_voucher_template WHERE template_code IN ('TPL_LOAN', 'TPL_REPAY');
