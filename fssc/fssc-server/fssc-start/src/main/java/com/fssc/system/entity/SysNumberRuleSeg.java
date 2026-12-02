package com.fssc.system.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 编号规则段定义（sys_number_rule_seg，带 tenant_id）。
 * 规则头（sys_number_rule）无段定义时走原单段逻辑；有段定义时按 seg_order 升序拼装。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_number_rule_seg")
public class SysNumberRuleSeg extends TenantAuditBase {

    /** 所属规则ID（sys_number_rule.id） */
    private Long ruleId;
    /** 段序号，从 1 起按升序拼装 */
    private Integer segOrder;
    /** FIXED固定值 / COMPANY公司码（取当前公司主数据编码） / DATE日期 / SEQ流水号 */
    private String segType;
    /** FIXED=字面值；DATE=日期格式（如 yyyyMM，空按 yyyyMMdd）；COMPANY/SEQ 不用 */
    private String segValue;
    /** SEQ 段流水号位数（空沿用规则头 seq_length） */
    private Integer seqLength;
    /** SEQ 段重置周期 NONE/DAY/MONTH/YEAR（空沿用规则头 reset_cycle） */
    private String resetCycle;
}