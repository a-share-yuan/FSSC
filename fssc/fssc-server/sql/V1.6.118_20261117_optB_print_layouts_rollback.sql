-- =====================================================================================
-- V1.6.118_20261117_optB_print_layouts_rollback.sql
-- OPT-21 回滚：业务套打布局预置数据（6 模板 + 3 模板套）。
--
-- 倒序删除：套成员 → 套 → 字段项 → 模板头。
-- 只删本件预置的编码；模板头/字段项带 is_system=1 护栏，租户自建同名模板不受影响。
-- 既有 PT_EXPENSE_CLAIM/PT_CORP_PAY/PT_LOAN/PS_EXPENSE_CLAIM（V1.4.82）不在删除范围。
-- 代码侧配套（PrintDialog 版式选择、usePrintTemplate 修复、/render 打印留痕）需另行还原。
-- =====================================================================================

DELETE i FROM `md_print_template_set_item` i
JOIN `md_print_template_set` s ON s.id = i.set_id
WHERE s.`set_code` IN ('PS_CLAIM_FULL','PS_LOAN_FULL','PS_CORP_PAY_FULL');

DELETE FROM `md_print_template_set`
WHERE `set_code` IN ('PS_CLAIM_FULL','PS_LOAN_FULL','PS_CORP_PAY_FULL');

DELETE i FROM `md_print_template_item` i
JOIN `md_print_template` t ON t.id = i.template_id
WHERE t.`template_code` IN ('PT_CLAIM_COVER','PT_CLAIM_DETAIL','PT_LOAN_COVER',
                            'PT_LOAN_DETAIL','PT_CORP_PAY_COVER','PT_CORP_PAY_DETAIL')
  AND t.`is_system` = 1;

DELETE FROM `md_print_template`
WHERE `template_code` IN ('PT_CLAIM_COVER','PT_CLAIM_DETAIL','PT_LOAN_COVER',
                          'PT_LOAN_DETAIL','PT_CORP_PAY_COVER','PT_CORP_PAY_DETAIL')
  AND `is_system` = 1;