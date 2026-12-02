package com.fssc.invoice.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.invoice.entity.InvHandover;
import com.fssc.invoice.entity.InvHandoverLine;
import com.fssc.invoice.service.InvHandoverService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 发票交接单（/api/tenant/invoice/handover/**）：制单→审批→接收确认→保管台账更新＋汇总 */
@RestController
@RequestMapping("/api/tenant/invoice/handover")
@RequiredArgsConstructor
@FsscDataSource("invoice")
public class InvHandoverController {

    private final InvHandoverService invHandoverService;

    @RequiresPerm("inv:handover")
    @GetMapping("/page")
    public Result<PageResult<InvHandover>> page(PageQuery query,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String status) {
        return Result.success(invHandoverService.page(query.getPageNum(), query.getPageSize(), keyword, status));
    }

    @RequiresPerm("inv:handover")
    @GetMapping("/detail")
    public Result<Map<String, Object>> detail(@RequestParam Long id) {
        return Result.success(invHandoverService.detail(id));
    }

    @RequiresPerm("inv:handover")
    @OperLog(module = "INVOICE", operType = "INSERT", desc = "发票交接单制单")
    @PostMapping("/create")
    public Result<Long> create(@RequestBody HandoverCreateReq req) {
        return Result.success(invHandoverService.create(req.getToUserId(), req.getRemark(), req.getLines()));
    }

    @RequiresPerm("inv:handover")
    @OperLog(module = "INVOICE", operType = "UPDATE", desc = "发票交接单提交审批")
    @PostMapping("/submit")
    public Result<Void> submit(@RequestParam Long id) {
        invHandoverService.submit(id);
        return Result.success();
    }

    @RequiresPerm("inv:handover")
    @OperLog(module = "INVOICE", operType = "UPDATE", desc = "发票交接单撤回")
    @PostMapping("/withdraw")
    public Result<Void> withdraw(@RequestParam Long id) {
        invHandoverService.withdraw(id);
        return Result.success();
    }

    /** 接收确认：仅接收方本人可操作（服务层守卫），确认后纸质票保管台账更新 */
    @RequiresPerm("inv:handover")
    @OperLog(module = "INVOICE", operType = "UPDATE", desc = "发票交接接收确认")
    @PostMapping("/confirm")
    public Result<Void> confirm(@RequestParam Long id) {
        invHandoverService.confirm(id);
        return Result.success();
    }

    /** 交接汇总：按期间（制单月份）×移交部门统计单数/行数/份数；导出走前端 CSV（现有报表形态） */
    @RequiresPerm("inv:handover")
    @GetMapping("/summary")
    public Result<List<Map<String, Object>>> summary(@RequestParam(required = false) String from,
                                                     @RequestParam(required = false) String to,
                                                     @RequestParam(required = false) Long deptId) {
        return Result.success(invHandoverService.summary(from, to, deptId));
    }

    @Data
    public static class HandoverCreateReq {
        private Long toUserId;
        private String remark;
        private List<InvHandoverLine> lines;
    }
}