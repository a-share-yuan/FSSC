package com.fssc.treasury.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.treasury.entity.TrFundPlanLine;
import org.apache.ibatis.annotations.Mapper;

/** 资金计划明细行 */
@Mapper
public interface TrFundPlanLineMapper extends BaseMapper<TrFundPlanLine> {
}