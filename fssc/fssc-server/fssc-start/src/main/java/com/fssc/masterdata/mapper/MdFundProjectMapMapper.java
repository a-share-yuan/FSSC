package com.fssc.masterdata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.masterdata.entity.MdFundProjectMap;
import org.apache.ibatis.annotations.Mapper;

/** 公司×业务类型→资金计划项目映射 */
@Mapper
public interface MdFundProjectMapMapper extends BaseMapper<MdFundProjectMap> {
}