package com.fssc.treasury.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.treasury.entity.TrFundPlanPaidLog;
import org.apache.ibatis.annotations.Mapper;

/** 付款批次→资金计划行 核销台账 */
@Mapper
public interface TrFundPlanPaidLogMapper extends BaseMapper<TrFundPlanPaidLog> {
}