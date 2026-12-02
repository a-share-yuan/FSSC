-- V1.6.133 2026-11-19  验收账号公司口径对齐（P2-17）
--
-- 现象：G10.1「管理报表工作台」25 页签里 18 页空态。
-- 定位：手册指定账号 320004/沈娜 的 sys_user.company_id = 32（湖南爱共享科技，仅 2 个银行账户、余额 0），
--       而本册全部业务数据落在 company_id = 1（上海爱共享集团，110 个账户、余额 2,210,410）。
--       DashboardService 按会话里的 companyId 过滤（见 DashboardService:513-544），
--       所以报表岗看到的是"湖南公司的账"——空是正确结果，不是报表算错。
-- 判定：REPORT 角色 org_scope='COMPANY'（数据范围＝本公司），说明它就是"看本公司报表"的岗，
--       公司归属错了，报表自然全空。改归属即可，不动任何角色/权限，也不伪造任何业务数据。
--
-- 处置：把 320004 的 company_id 由 32 改为 1（集团），dept_id 保持 1201 湖南销售部不变
--       ——org_scope=COMPANY 只按公司过滤，部门归属不影响报表取数。
--
-- 幂等：仅当当前值仍为 32 时才更新。
-- 回滚：V1.6.133_20261119_report_account_company_align_rollback.sql

UPDATE sys_user
   SET company_id = 1,
       remark     = LEFT(CONCAT(COALESCE(remark, ''),
                                ' | 2026-11-19 P2-17：公司归属 32→1 对齐业务数据口径（报表岗看集团账）'), 500)
 WHERE emp_no = '320004'
   AND company_id = 32;
