package com.fssc.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.system.entity.SysNumberRuleSeg;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 编号规则段定义（带 tenant_id，租户拦截器自动隔离） */
@Mapper
public interface SysNumberRuleSegMapper extends BaseMapper<SysNumberRuleSeg> {

    /** 物理删除整组段（保存＝全量替换；软删会残留行占用 seg_order 语义，故绕 @TableLogic） */
    @Delete("DELETE FROM `sys_number_rule_seg` WHERE rule_id = #{ruleId}")
    int hardDeleteByRuleId(@Param("ruleId") Long ruleId);
}