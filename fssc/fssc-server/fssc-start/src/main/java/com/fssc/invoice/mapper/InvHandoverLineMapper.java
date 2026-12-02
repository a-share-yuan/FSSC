package com.fssc.invoice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.invoice.entity.InvHandoverLine;
import org.apache.ibatis.annotations.Mapper;

/** 发票域：InvHandoverLine（带 tenant_id） */
@Mapper
public interface InvHandoverLineMapper extends BaseMapper<InvHandoverLine> {
}