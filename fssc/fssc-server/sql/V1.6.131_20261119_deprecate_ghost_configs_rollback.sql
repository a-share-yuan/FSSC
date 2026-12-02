-- 回滚 V1.6.131：把两个登记参数复位为可见的登记项（del_flag=0、editable=1）
-- 说明：原 remark 已被下线说明前置，本回滚不还原历史文案（保留追加段），
--       仅恢复「可见/可编辑」状态；若需完全还原，请从迁移前备份取原 remark。

UPDATE sys_config
   SET del_flag = 0,
       editable = 1,
       remark   = REPLACE(COALESCE(remark, ''), '【2026-11-19 已下线】P2-18。', '【已恢复】P2-18 回滚。')
 WHERE config_key = 'expense.invoice.required';

UPDATE sys_config
   SET del_flag = 0,
       editable = 1,
       remark   = REPLACE(COALESCE(remark, ''), '【2026-11-19 已下线】P2-18。', '【已恢复】P2-18 回滚。')
 WHERE config_key = 'expense.amount.limit';
