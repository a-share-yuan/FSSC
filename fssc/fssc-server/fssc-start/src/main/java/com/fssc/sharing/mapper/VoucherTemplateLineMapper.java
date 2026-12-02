package com.fssc.sharing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.sharing.entity.VoucherTemplateLine;
import org.apache.ibatis.annotations.Mapper;

/** 凭证模板行定义（OPT-20） */
@Mapper
public interface VoucherTemplateLineMapper extends BaseMapper<VoucherTemplateLine> {
}