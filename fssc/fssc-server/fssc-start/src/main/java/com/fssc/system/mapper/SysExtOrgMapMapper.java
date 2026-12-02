package com.fssc.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.system.entity.SysExtOrgMap;
import org.apache.ibatis.annotations.Mapper;

/** 外部组织/人员编码映射（sys_ext_org_map，带 tenant_id） */
@Mapper
public interface SysExtOrgMapMapper extends BaseMapper<SysExtOrgMap> {
}
