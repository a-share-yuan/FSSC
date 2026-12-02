package com.fssc.masterdata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.masterdata.entity.MdFormConfigVersion;
import org.apache.ibatis.annotations.Mapper;

/** 表单配置发布版本快照（历史只追加，不提供删除入口） */
@Mapper
public interface MdFormConfigVersionMapper extends BaseMapper<MdFormConfigVersion> {
}