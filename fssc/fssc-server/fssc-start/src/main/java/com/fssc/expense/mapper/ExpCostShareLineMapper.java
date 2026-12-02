package com.fssc.expense.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.expense.entity.ExpCostShareLine;
import org.apache.ibatis.annotations.Mapper;

/** 费用分摊承担行（带 tenant_id） */
@Mapper
public interface ExpCostShareLineMapper extends BaseMapper<ExpCostShareLine> {
}