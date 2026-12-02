package com.fssc.workflow.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 扫描任务池（wf_scan_task，带 tenant_id）。
 * 从 wf_task 镜像同步而来：只有配置为「扫描确认」的节点待办会进本表。
 * 扫描完成＝置实例 isScan=true 并办结该任务，本行落 SCANNED；任务被别的入口办结则落 DONE。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_scan_task")
public class WfScanTask extends TenantAuditBase {

    private String taskId;
    private String procInstId;
    private String modelKey;
    private String nodeKey;
    private String nodeName;
    private String bizType;
    private Long bizId;
    private String bizNo;
    private String title;
    private BigDecimal amount;
    /** PENDING待扫描 / SCANNED扫描完成 / DONE任务已在别处办结 */
    private String status;
    private Long scanUserId;
    private String scanUserName;
    private LocalDateTime scanTime;
    private String remark;
}
