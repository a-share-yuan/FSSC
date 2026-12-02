package com.fssc.expense.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.expense.entity.ExpCostShare;
import org.apache.ibatis.annotations.Mapper;

/** 独立费用分摊单（带 tenant_id） */
@Mapper
public interface ExpCostShareMapper extends BaseMapper<ExpCostShare> {
}