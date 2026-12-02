package com.fssc.workflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.workflow.entity.WfScanTask;
import org.apache.ibatis.annotations.Mapper;

/** 扫描任务池 Mapper */
@Mapper
public interface WfScanTaskMapper extends BaseMapper<WfScanTask> {
}
