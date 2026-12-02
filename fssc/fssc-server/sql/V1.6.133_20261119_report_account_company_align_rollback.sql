-- 回滚 V1.6.133：把 320004/沈娜 的公司归属改回 32（湖南爱共享科技）
UPDATE sys_user
   SET company_id = 32,
       remark     = REPLACE(COALESCE(remark, ''),
                            ' | 2026-11-19 P2-17：公司归属 32→1 对齐业务数据口径（报表岗看集团账）', '')
 WHERE emp_no = '320004'
   AND company_id = 1;
