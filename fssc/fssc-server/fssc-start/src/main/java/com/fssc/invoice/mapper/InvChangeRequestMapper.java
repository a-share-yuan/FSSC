package com.fssc.invoice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.invoice.entity.InvChangeRequest;
import org.apache.ibatis.annotations.Mapper;

/** 发票域：InvChangeRequest（带 tenant_id） */
@Mapper
public interface InvChangeRequestMapper extends BaseMapper<InvChangeRequest> {
}