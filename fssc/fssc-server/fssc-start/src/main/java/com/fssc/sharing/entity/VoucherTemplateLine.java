package com.fssc.sharing.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 凭证模板行定义（op_voucher_template_line，OPT-20 多行映射）。
 * 无 del_flag：行定义整表重存（先物理删后插），软删会让重存撞 uk(template_id, line_no)。
 * 模板有行定义→按行生成凭证；无行定义→沿用模板单借贷科目对（存量模板不派生行，原路径兜底）。
 * 金额表达式只支持「固定比例×单据总额」与「单据金额字段引用」两种，不引入脚本引擎。
 */
@Data
@TableName("op_voucher_template_line")
public class VoucherTemplateLine implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField(fill = FieldFill.INSERT)
    private Long tenantId;

    private Long templateId;
    /** 行号（保存时按顺序重编，凭证分录行号＝line_no×10） */
    private Integer lineNo;
    /** 借贷方向 D借/C贷 */
    private String direction;
    /** 科目来源 FIXED固定编码/FIELD单据字段 */
    private String subjectSource;
    /** FIXED→科目编码；FIELD→单据字符串字段名（title/billNo/payeeName） */
    private String subjectValue;
    /** 金额来源 FIXED_RATIO固定比例/FIELD单据金额字段 */
    private String amountSource;
    /** FIXED_RATIO→比例数值（如 0.06，按单据总额×比例）；FIELD→金额字段名（totalAmount/taxAmount 等） */
    private String amountExpr;
    /** 辅助核算-部门: 0否1是（取单据 deptId） */
    private Integer auxDept;
    /** 辅助核算-项目: 0否1是（取单据 projectId） */
    private Integer auxProject;
    /** 辅助核算-供应商: 0否1是（合同取 customerId，其余取单据 customerId） */
    private Integer auxSupplier;

    private LocalDateTime createTime;
}