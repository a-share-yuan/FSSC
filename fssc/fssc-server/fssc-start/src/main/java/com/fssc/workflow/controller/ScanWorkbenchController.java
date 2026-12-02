package com.fssc.workflow.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.workflow.entity.WfScanTask;
import com.fssc.workflow.service.ScanWorkbenchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 扫描工作台＋扫码审批（/api/tenant/wf/scan/**）。
 * 扫描节点由流程节点配置的 node_type=SCAN 标记；未配置的租户工作台为空，扫码入口仍可按单号定位在途任务。
 */
@RestController
@RequestMapping("/api/tenant/wf/scan")
@RequiredArgsConstructor
public class ScanWorkbenchController {

    private final ScanWorkbenchService scanWorkbenchService;

    @RequiresPerm("scan:list")
    @GetMapping("/page")
    public Result<PageResult<WfScanTask>> page(PageQuery query,
                                               @RequestParam(required = false) String keyword) {
        return Result.success(scanWorkbenchService.page(query.getPageNum(), query.getPageSize(), keyword));
    }

    /** 按单据汇总（工作台卡片） */
    @RequiresPerm("scan:list")
    @GetMapping("/summary")
    public Result<List<Map<String, Object>>> summary() {
        return Result.success(scanWorkbenchService.summary());
    }

    /** 扫码定位：按单号查在途任务（扫描枪/H5 扫单据码后先确认是哪张单） */
    @RequiresPerm("scan:list")
    @GetMapping("/locate")
    public Result<Map<String, Object>> locate(@RequestParam String bizNo) {
        return Result.success(scanWorkbenchService.locate(bizNo));
    }

    @RequiresPerm("scan:confirm")
    @OperLog(module = "WF_SCAN", operType = "UPDATE", desc = "扫描确认")
    @PostMapping("/confirm")
    public Result<Void> confirm(@RequestParam String taskId,
                                @RequestParam(required = false) String remark) {
        scanWorkbenchService.scan(taskId, remark);
        return Result.success();
    }

    /** 扫码直达审批：按单号定位在途任务并审批（复用 completeByBill，同一权限与守卫链） */
    @RequiresPerm("scan:confirm")
    @OperLog(module = "WF_SCAN", operType = "UPDATE", desc = "扫码审批")
    @PostMapping("/approve")
    public Result<Map<String, Object>> approve(@RequestParam String bizNo,
                                               @RequestParam(required = false) String comment) {
        return Result.success(scanWorkbenchService.approveByBillNo(bizNo, comment));
    }
}
