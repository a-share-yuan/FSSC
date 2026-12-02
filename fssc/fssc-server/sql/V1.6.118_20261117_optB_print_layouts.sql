-- =====================================================================================
-- V1.6.118_20261117_optB_print_layouts.sql
-- OPT-21 业务套打布局：在既有 mm 套打框架（V1.4.81/82）上预置三类业务版式。
--
-- 内容：报销单（封面＋多页费用明细）、借款单（封面＋用途明细）、对公付款单（封面＋付款明细），
--       共 6 枚模板 + 3 个模板套（整套＝封面 page_order1 ＋ 明细 page_order2）。
-- 坐标语义：沿用 V1.4.82 —— grid 30×12，A4 纵向边距 15mm，row/col 从 1 起；
--       明细列项（lines[].xxx）置 visible=0：buildHtml 的单元格循环跳过 visible=0，
--       而明细表列过滤只看 data_source 前缀，故列项只进表格、不再叠一层首行值单元格。
-- 去重：全部 NOT EXISTS 护栏（沿用 V1.4.82 形态），可重放；不动既有 PT_*/PS_EXPENSE_CLAIM。
-- 执行：mysql -h<host> -uroot -p --default-character-set=utf8mb4 <db> < 本文件
-- 回滚：V1.6.118_20261117_optB_print_layouts_rollback.sql
-- =====================================================================================

-- -----------------------------------------------------------------------------
-- 模板头（6 枚）
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template`
  (`tenant_id`,`template_code`,`template_name`,`biz_type`,`paper_size`,`orientation`,
   `grid_rows`,`grid_cols`,`is_system`,`status`,`remark`)
SELECT 1,'PT_CLAIM_COVER','费用报销封面','EXPENSE_CLAIM','A4','PORTRAIT',30,12,1,'ENABLED',
       '报销单封面：单头要素＋金额大写＋签字栏（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template` WHERE `template_code`='PT_CLAIM_COVER' AND `del_flag`=0);

INSERT INTO `md_print_template`
  (`tenant_id`,`template_code`,`template_name`,`biz_type`,`paper_size`,`orientation`,
   `grid_rows`,`grid_cols`,`is_system`,`status`,`remark`)
SELECT 1,'PT_CLAIM_DETAIL','费用报销明细页','EXPENSE_CLAIM','A4','PORTRAIT',30,12,1,'ENABLED',
       '报销费用明细表：日期/费用项/摘要/金额，多行跨页由浏览器分页（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template` WHERE `template_code`='PT_CLAIM_DETAIL' AND `del_flag`=0);

INSERT INTO `md_print_template`
  (`tenant_id`,`template_code`,`template_name`,`biz_type`,`paper_size`,`orientation`,
   `grid_rows`,`grid_cols`,`is_system`,`status`,`remark`)
SELECT 1,'PT_LOAN_COVER','借款封面','LOAN','A4','PORTRAIT',30,12,1,'ENABLED',
       '借款单封面：借款金额/预计还款日＋金额大写＋签字栏（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template` WHERE `template_code`='PT_LOAN_COVER' AND `del_flag`=0);

INSERT INTO `md_print_template`
  (`tenant_id`,`template_code`,`template_name`,`biz_type`,`paper_size`,`orientation`,
   `grid_rows`,`grid_cols`,`is_system`,`status`,`remark`)
SELECT 1,'PT_LOAN_DETAIL','借款用途明细','LOAN','A4','PORTRAIT',30,12,1,'ENABLED',
       '借款用途明细表：日期/项目/摘要/金额（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template` WHERE `template_code`='PT_LOAN_DETAIL' AND `del_flag`=0);

INSERT INTO `md_print_template`
  (`tenant_id`,`template_code`,`template_name`,`biz_type`,`paper_size`,`orientation`,
   `grid_rows`,`grid_cols`,`is_system`,`status`,`remark`)
SELECT 1,'PT_CORP_PAY_COVER','对公付款申请封面','CORP_PAY','A4','PORTRAIT',30,12,1,'ENABLED',
       '对公付款封面：收款方/开户行/账号锁定＋付款金额＋签字栏（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template` WHERE `template_code`='PT_CORP_PAY_COVER' AND `del_flag`=0);

INSERT INTO `md_print_template`
  (`tenant_id`,`template_code`,`template_name`,`biz_type`,`paper_size`,`orientation`,
   `grid_rows`,`grid_cols`,`is_system`,`status`,`remark`)
SELECT 1,'PT_CORP_PAY_DETAIL','付款明细','CORP_PAY','A4','PORTRAIT',30,12,1,'ENABLED',
       '对公付款明细表：日期/费用项/摘要/金额（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template` WHERE `template_code`='PT_CORP_PAY_DETAIL' AND `del_flag`=0);

-- -----------------------------------------------------------------------------
-- 字段项：费用报销封面
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_item`
  (`tenant_id`,`template_id`,`item_key`,`label`,`data_source`,`item_type`,
   `row_index`,`col_index`,`row_span`,`col_span`,`font_size`,`font_weight`,`align`,
   `required`,`locked`,`visible`,`format_type`,`sort_order`)
SELECT 1, t.id, x.item_key, x.label, x.data_source, x.item_type,
       x.row_index, x.col_index, x.row_span, x.col_span, x.font_size, x.font_weight, x.align,
       x.required, x.locked, x.visible, x.format_type, x.sort_order
FROM `md_print_template` t
JOIN (
  SELECT 'title' item_key,'费用报销单' label,NULL data_source,'FIELD' item_type,1 row_index,1 col_index,1 row_span,12 col_span,22 font_size,'BOLD' font_weight,'CENTER' align,0 required,1 locked,1 visible,'TEXT' format_type,0 sort_order
  UNION ALL SELECT 'billNo','单据编号','head.billNo','FIELD',3,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',1
  UNION ALL SELECT 'applyDate','申请日期','head.applyDate','FIELD',3,7,1,6,12,'NORMAL','LEFT',1,0,1,'DATE',2
  UNION ALL SELECT 'applyUserName','申请人','head.applyUserName','FIELD',4,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',3
  UNION ALL SELECT 'deptName','部门','head.deptName','FIELD',4,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',4
  UNION ALL SELECT 'companyName','公司','head.companyName','FIELD',5,1,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',5
  UNION ALL SELECT 'currencyCode','币种','head.currencyCode','FIELD',5,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',6
  UNION ALL SELECT 'totalAmount','报销金额','head.totalAmount','FIELD',6,1,1,6,12,'BOLD','RIGHT',1,0,1,'NUMBER',7
  UNION ALL SELECT 'amountCn','金额大写','head.amountCn','FIELD',6,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',8
  UNION ALL SELECT 'reason','报销事由','head.reason','FIELD',8,1,2,12,12,'NORMAL','LEFT',0,0,1,'TEXT',9
  UNION ALL SELECT 'signMaker','制单：',NULL,'FIELD',20,1,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',10
  UNION ALL SELECT 'signApprove','审批：',NULL,'FIELD',20,5,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',11
  UNION ALL SELECT 'signFinance','财务：',NULL,'FIELD',20,9,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',12
  UNION ALL SELECT 'printDate','打印日期','system.today','FIELD',22,1,1,12,11,'NORMAL','LEFT',0,0,1,'DATE',13
) x
WHERE t.`template_code`='PT_CLAIM_COVER' AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_item` i WHERE i.template_id=t.id AND i.item_key=x.item_key);

-- -----------------------------------------------------------------------------
-- 字段项：费用报销明细页（列项 visible=0，只进明细表不叠单元格）
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_item`
  (`tenant_id`,`template_id`,`item_key`,`label`,`data_source`,`item_type`,
   `row_index`,`col_index`,`row_span`,`col_span`,`font_size`,`font_weight`,`align`,
   `required`,`locked`,`visible`,`format_type`,`sort_order`)
SELECT 1, t.id, x.item_key, x.label, x.data_source, x.item_type,
       x.row_index, x.col_index, x.row_span, x.col_span, x.font_size, x.font_weight, x.align,
       x.required, x.locked, x.visible, x.format_type, x.sort_order
FROM `md_print_template` t
JOIN (
  SELECT 'title' item_key,'费用明细' label,NULL data_source,'FIELD' item_type,1 row_index,1 col_index,1 row_span,12 col_span,16 font_size,'BOLD' font_weight,'CENTER' align,0 required,1 locked,1 visible,'TEXT' format_type,0 sort_order
  UNION ALL SELECT 'billNo','单据编号','head.billNo','FIELD',3,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',1
  UNION ALL SELECT 'applyUserName','申请人','head.applyUserName','FIELD',3,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',2
  UNION ALL SELECT 'lineHeader','费用明细列表',NULL,'DIVIDER',5,1,1,12,14,'BOLD','LEFT',0,0,1,'TEXT',3
  UNION ALL SELECT 'lines','明细行','lines','LINE_DETAIL',6,1,1,12,11,'NORMAL','LEFT',0,0,1,'TEXT',4
  UNION ALL SELECT 'colDate','费用日期','lines[].expenseDate','FIELD',6,1,1,3,11,'NORMAL','LEFT',0,0,0,'DATE',5
  UNION ALL SELECT 'colItem','费用项','lines[].expenseItemName','FIELD',6,4,1,4,11,'NORMAL','LEFT',0,0,0,'TEXT',6
  UNION ALL SELECT 'colSummary','摘要','lines[].summary','FIELD',6,8,1,3,11,'NORMAL','LEFT',0,0,0,'TEXT',7
  UNION ALL SELECT 'colAmount','金额','lines[].amount','FIELD',6,11,1,2,11,'NORMAL','RIGHT',0,0,0,'NUMBER',8
) x
WHERE t.`template_code`='PT_CLAIM_DETAIL' AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_item` i WHERE i.template_id=t.id AND i.item_key=x.item_key);

-- -----------------------------------------------------------------------------
-- 字段项：借款封面
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_item`
  (`tenant_id`,`template_id`,`item_key`,`label`,`data_source`,`item_type`,
   `row_index`,`col_index`,`row_span`,`col_span`,`font_size`,`font_weight`,`align`,
   `required`,`locked`,`visible`,`format_type`,`sort_order`)
SELECT 1, t.id, x.item_key, x.label, x.data_source, x.item_type,
       x.row_index, x.col_index, x.row_span, x.col_span, x.font_size, x.font_weight, x.align,
       x.required, x.locked, x.visible, x.format_type, x.sort_order
FROM `md_print_template` t
JOIN (
  SELECT 'title' item_key,'借款单' label,NULL data_source,'FIELD' item_type,1 row_index,1 col_index,1 row_span,12 col_span,22 font_size,'BOLD' font_weight,'CENTER' align,0 required,1 locked,1 visible,'TEXT' format_type,0 sort_order
  UNION ALL SELECT 'billNo','单据编号','head.billNo','FIELD',3,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',1
  UNION ALL SELECT 'applyDate','申请日期','head.applyDate','FIELD',3,7,1,6,12,'NORMAL','LEFT',1,0,1,'DATE',2
  UNION ALL SELECT 'applyUserName','借款人','head.applyUserName','FIELD',4,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',3
  UNION ALL SELECT 'deptName','部门','head.deptName','FIELD',4,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',4
  UNION ALL SELECT 'companyName','公司','head.companyName','FIELD',5,1,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',5
  UNION ALL SELECT 'currencyCode','币种','head.currencyCode','FIELD',5,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',6
  UNION ALL SELECT 'loanAmount','借款金额','head.loanAmount','FIELD',6,1,1,6,12,'BOLD','RIGHT',1,0,1,'NUMBER',7
  UNION ALL SELECT 'repayDate','预计还款日','head.repayDate','FIELD',6,7,1,6,12,'NORMAL','LEFT',0,0,1,'DATE',8
  UNION ALL SELECT 'amountCn','金额大写','head.amountCn','FIELD',7,1,1,12,12,'NORMAL','LEFT',0,0,1,'TEXT',9
  UNION ALL SELECT 'reason','借款事由','head.reason','FIELD',9,1,2,12,12,'NORMAL','LEFT',0,0,1,'TEXT',10
  UNION ALL SELECT 'signBorrower','借款人：',NULL,'FIELD',20,1,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',11
  UNION ALL SELECT 'signApprove','审批：',NULL,'FIELD',20,5,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',12
  UNION ALL SELECT 'signFinance','财务：',NULL,'FIELD',20,9,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',13
  UNION ALL SELECT 'printDate','打印日期','system.today','FIELD',22,1,1,12,11,'NORMAL','LEFT',0,0,1,'DATE',14
) x
WHERE t.`template_code`='PT_LOAN_COVER' AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_item` i WHERE i.template_id=t.id AND i.item_key=x.item_key);

-- -----------------------------------------------------------------------------
-- 字段项：借款用途明细
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_item`
  (`tenant_id`,`template_id`,`item_key`,`label`,`data_source`,`item_type`,
   `row_index`,`col_index`,`row_span`,`col_span`,`font_size`,`font_weight`,`align`,
   `required`,`locked`,`visible`,`format_type`,`sort_order`)
SELECT 1, t.id, x.item_key, x.label, x.data_source, x.item_type,
       x.row_index, x.col_index, x.row_span, x.col_span, x.font_size, x.font_weight, x.align,
       x.required, x.locked, x.visible, x.format_type, x.sort_order
FROM `md_print_template` t
JOIN (
  SELECT 'title' item_key,'借款用途明细' label,NULL data_source,'FIELD' item_type,1 row_index,1 col_index,1 row_span,12 col_span,16 font_size,'BOLD' font_weight,'CENTER' align,0 required,1 locked,1 visible,'TEXT' format_type,0 sort_order
  UNION ALL SELECT 'billNo','单据编号','head.billNo','FIELD',3,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',1
  UNION ALL SELECT 'applyUserName','借款人','head.applyUserName','FIELD',3,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',2
  UNION ALL SELECT 'lineHeader','用途明细列表',NULL,'DIVIDER',5,1,1,12,14,'BOLD','LEFT',0,0,1,'TEXT',3
  UNION ALL SELECT 'lines','明细行','lines','LINE_DETAIL',6,1,1,12,11,'NORMAL','LEFT',0,0,1,'TEXT',4
  UNION ALL SELECT 'colDate','日期','lines[].expenseDate','FIELD',6,1,1,3,11,'NORMAL','LEFT',0,0,0,'DATE',5
  UNION ALL SELECT 'colItem','项目','lines[].expenseItemName','FIELD',6,4,1,4,11,'NORMAL','LEFT',0,0,0,'TEXT',6
  UNION ALL SELECT 'colSummary','摘要','lines[].summary','FIELD',6,8,1,3,11,'NORMAL','LEFT',0,0,0,'TEXT',7
  UNION ALL SELECT 'colAmount','金额','lines[].amount','FIELD',6,11,1,2,11,'NORMAL','RIGHT',0,0,0,'NUMBER',8
) x
WHERE t.`template_code`='PT_LOAN_DETAIL' AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_item` i WHERE i.template_id=t.id AND i.item_key=x.item_key);

-- -----------------------------------------------------------------------------
-- 字段项：对公付款申请封面
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_item`
  (`tenant_id`,`template_id`,`item_key`,`label`,`data_source`,`item_type`,
   `row_index`,`col_index`,`row_span`,`col_span`,`font_size`,`font_weight`,`align`,
   `required`,`locked`,`visible`,`format_type`,`sort_order`)
SELECT 1, t.id, x.item_key, x.label, x.data_source, x.item_type,
       x.row_index, x.col_index, x.row_span, x.col_span, x.font_size, x.font_weight, x.align,
       x.required, x.locked, x.visible, x.format_type, x.sort_order
FROM `md_print_template` t
JOIN (
  SELECT 'title' item_key,'对公付款申请单' label,NULL data_source,'FIELD' item_type,1 row_index,1 col_index,1 row_span,12 col_span,22 font_size,'BOLD' font_weight,'CENTER' align,0 required,1 locked,1 visible,'TEXT' format_type,0 sort_order
  UNION ALL SELECT 'billNo','单据编号','head.billNo','FIELD',3,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',1
  UNION ALL SELECT 'applyDate','申请日期','head.applyDate','FIELD',3,7,1,6,12,'NORMAL','LEFT',1,0,1,'DATE',2
  UNION ALL SELECT 'payeeName','收款方','head.payeeName','FIELD',4,1,1,12,12,'NORMAL','LEFT',1,1,1,'TEXT',3
  UNION ALL SELECT 'payeeBank','开户行','head.payeeBank','FIELD',5,1,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',4
  UNION ALL SELECT 'payeeAccount','收款账号','head.payeeAccount','FIELD',5,7,1,6,12,'NORMAL','LEFT',1,1,1,'TEXT',5
  UNION ALL SELECT 'amount','付款金额','head.amount','FIELD',6,1,1,6,12,'BOLD','RIGHT',1,0,1,'NUMBER',6
  UNION ALL SELECT 'currencyCode','币种','head.currencyCode','FIELD',6,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',7
  UNION ALL SELECT 'amountCn','金额大写','head.amountCn','FIELD',7,1,1,12,12,'NORMAL','LEFT',0,0,1,'TEXT',8
  UNION ALL SELECT 'reason','付款事由','head.reason','FIELD',9,1,2,12,12,'NORMAL','LEFT',0,0,1,'TEXT',9
  UNION ALL SELECT 'applyUserName','经办人','head.applyUserName','FIELD',11,1,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',10
  UNION ALL SELECT 'signOper','经办：',NULL,'FIELD',20,1,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',11
  UNION ALL SELECT 'signApprove','审批：',NULL,'FIELD',20,5,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',12
  UNION ALL SELECT 'signFinance','财务：',NULL,'FIELD',20,9,1,4,11,'NORMAL','CENTER',0,0,1,'TEXT',13
  UNION ALL SELECT 'printDate','打印日期','system.today','FIELD',22,1,1,12,11,'NORMAL','LEFT',0,0,1,'DATE',14
) x
WHERE t.`template_code`='PT_CORP_PAY_COVER' AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_item` i WHERE i.template_id=t.id AND i.item_key=x.item_key);

-- -----------------------------------------------------------------------------
-- 字段项：付款明细
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_item`
  (`tenant_id`,`template_id`,`item_key`,`label`,`data_source`,`item_type`,
   `row_index`,`col_index`,`row_span`,`col_span`,`font_size`,`font_weight`,`align`,
   `required`,`locked`,`visible`,`format_type`,`sort_order`)
SELECT 1, t.id, x.item_key, x.label, x.data_source, x.item_type,
       x.row_index, x.col_index, x.row_span, x.col_span, x.font_size, x.font_weight, x.align,
       x.required, x.locked, x.visible, x.format_type, x.sort_order
FROM `md_print_template` t
JOIN (
  SELECT 'title' item_key,'付款明细' label,NULL data_source,'FIELD' item_type,1 row_index,1 col_index,1 row_span,12 col_span,16 font_size,'BOLD' font_weight,'CENTER' align,0 required,1 locked,1 visible,'TEXT' format_type,0 sort_order
  UNION ALL SELECT 'billNo','单据编号','head.billNo','FIELD',3,1,1,6,12,'NORMAL','LEFT',1,0,1,'TEXT',1
  UNION ALL SELECT 'payeeName','收款方','head.payeeName','FIELD',3,7,1,6,12,'NORMAL','LEFT',0,0,1,'TEXT',2
  UNION ALL SELECT 'lineHeader','付款明细列表',NULL,'DIVIDER',5,1,1,12,14,'BOLD','LEFT',0,0,1,'TEXT',3
  UNION ALL SELECT 'lines','明细行','lines','LINE_DETAIL',6,1,1,12,11,'NORMAL','LEFT',0,0,1,'TEXT',4
  UNION ALL SELECT 'colDate','日期','lines[].expenseDate','FIELD',6,1,1,3,11,'NORMAL','LEFT',0,0,0,'DATE',5
  UNION ALL SELECT 'colItem','费用项','lines[].expenseItemName','FIELD',6,4,1,4,11,'NORMAL','LEFT',0,0,0,'TEXT',6
  UNION ALL SELECT 'colSummary','摘要','lines[].summary','FIELD',6,8,1,3,11,'NORMAL','LEFT',0,0,0,'TEXT',7
  UNION ALL SELECT 'colAmount','金额','lines[].amount','FIELD',6,11,1,2,11,'NORMAL','RIGHT',0,0,0,'NUMBER',8
) x
WHERE t.`template_code`='PT_CORP_PAY_DETAIL' AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_item` i WHERE i.template_id=t.id AND i.item_key=x.item_key);

-- -----------------------------------------------------------------------------
-- 模板套（3 个）：整套＝封面＋明细，报销套 sort2 排在既有 PS_EXPENSE_CLAIM(sort1) 之后
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_set`
  (`tenant_id`,`set_code`,`set_name`,`biz_type`,`sort_order`,`status`,`remark`)
SELECT 1,'PS_CLAIM_FULL','报销整套（封面+明细）','EXPENSE_CLAIM',2,'ENABLED',
       '一次打印：报销封面＋费用明细页（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template_set` WHERE `set_code`='PS_CLAIM_FULL' AND `del_flag`=0);

INSERT INTO `md_print_template_set`
  (`tenant_id`,`set_code`,`set_name`,`biz_type`,`sort_order`,`status`,`remark`)
SELECT 1,'PS_LOAN_FULL','借款整套（封面+明细）','LOAN',1,'ENABLED',
       '一次打印：借款封面＋用途明细页（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template_set` WHERE `set_code`='PS_LOAN_FULL' AND `del_flag`=0);

INSERT INTO `md_print_template_set`
  (`tenant_id`,`set_code`,`set_name`,`biz_type`,`sort_order`,`status`,`remark`)
SELECT 1,'PS_CORP_PAY_FULL','对公付款整套（封面+明细）','CORP_PAY',1,'ENABLED',
       '一次打印：对公付款封面＋付款明细页（OPT-21）'
WHERE NOT EXISTS (SELECT 1 FROM `md_print_template_set` WHERE `set_code`='PS_CORP_PAY_FULL' AND `del_flag`=0);

-- -----------------------------------------------------------------------------
-- 套内成员：封面 page_order1 ＋ 明细 page_order2，各 1 份
-- -----------------------------------------------------------------------------
INSERT INTO `md_print_template_set_item` (`tenant_id`,`set_id`,`template_id`,`page_order`,`copies`)
SELECT 1, s.id, t.id, x.page_order, 1
FROM `md_print_template_set` s, `md_print_template` t, (
  SELECT 'PS_CLAIM_FULL' set_code,'PT_CLAIM_COVER' template_code,1 page_order
  UNION ALL SELECT 'PS_CLAIM_FULL','PT_CLAIM_DETAIL',2
  UNION ALL SELECT 'PS_LOAN_FULL','PT_LOAN_COVER',1
  UNION ALL SELECT 'PS_LOAN_FULL','PT_LOAN_DETAIL',2
  UNION ALL SELECT 'PS_CORP_PAY_FULL','PT_CORP_PAY_COVER',1
  UNION ALL SELECT 'PS_CORP_PAY_FULL','PT_CORP_PAY_DETAIL',2
) x
WHERE s.`set_code`=x.set_code AND t.`template_code`=x.template_code
  AND s.`del_flag`=0 AND t.`del_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `md_print_template_set_item` i WHERE i.set_id=s.id AND i.template_id=t.id);