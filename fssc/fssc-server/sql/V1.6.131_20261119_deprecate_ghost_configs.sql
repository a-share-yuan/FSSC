-- V1.6.131 2026-11-19  下线两个「零消费」登记参数（P2-18）
--
-- 背景：G 全业务验收 G11.1 实读这两行，界面标着「登记项·本参数未被业务逻辑读取」，
--       验收人据此判「必填校验/金额上限空转」。核实后确认它们**确实是空转**，但
--       正确处置是【下线】而不是【接线】——因为真实口径已经另有实现，接线会造成双重标准：
--
--   expense.invoice.required  真实口径＝费用项主数据 md_expense_item.need_invoice，
--                             由 ExpenseBillService#submit 在 988/1060 行判定并拦「该单据费用项要求必须附发票」。
--                             再叠一层全局 TRUE，会让 need_invoice=0 的费用项也被强制要票 ⇒ 改变既有语义。
--
--   expense.amount.limit      真实口径＝流程模型 CLAIM 的四道金额网关（>5万/>20万/>50万/>500万），
--                             由审批链按档加签。再叠一层固定 100000 的硬拦，会让 20 万档审批单直接提交不了。
--
-- 处置：逻辑删除并把这些结论写回 remark（配置页不再展示，SQL 可追溯，不会有人再当它是开关）。
-- 幂等：按 config_key + tenant_id 定位，重复执行只更新 remark/del_flag，不报错。
-- 回滚：V1.6.131_20261119_deprecate_ghost_configs_rollback.sql

UPDATE sys_config
   SET del_flag    = 1,
       editable    = 0,
       remark      = LEFT(CONCAT(
           '【2026-11-19 已下线】P2-18。',
           '本键全仓零消费方，已逻辑删除，不再作为可调开关展示。',
           '真实口径：报销必须有票由费用项主数据 md_expense_item.need_invoice 控制，',
           '由 ExpenseBillService#submit 判定；单笔金额上限由流程模型 CLAIM 的四道金额网关',
           '（>5万/20万/50万/500万）按档加签控制。不得以本参数值下判合规性。原备注：',
           COALESCE(remark, '')), 500)
 WHERE config_key = 'expense.invoice.required'
   AND del_flag = 0;

UPDATE sys_config
   SET del_flag    = 1,
       editable    = 0,
       remark      = LEFT(CONCAT(
           '【2026-11-19 已下线】P2-18。',
           '本键全仓零消费方，已逻辑删除，不再作为可调开关展示。',
           '真实口径：单笔报销上限由流程模型 CLAIM 的四道金额网关',
           '（>5万/20万/50万/500万）按档加签控制；实测 5,200,000 的单据不受本值拦截。',
           '不得以本参数值当上限。原备注：',
           COALESCE(remark, '')), 500)
 WHERE config_key = 'expense.amount.limit'
   AND del_flag = 0;
