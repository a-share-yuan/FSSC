package com.fssc.invoice.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.invoice.entity.InvChangeRequest;
import com.fssc.invoice.service.InvChangeRequestService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

/** 发票变更申请（/api/tenant/invoice/change/**）：申请→审批→生效，改值只在审批收尾一条腿 */
@RestController
@RequestMapping("/api/tenant/invoice/change")
@RequiredArgsConstructor
@FsscDataSource("invoice")
public class InvChangeController {

    private final InvChangeRequestService invChangeRequestService;

    @RequiresPerm("inv:change")
    @GetMapping("/page")
    public Result<PageResult<InvChangeRequest>> page(PageQuery query,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) String invoiceNo) {
        return Result.success(invChangeRequestService.page(query.getPageNum(), query.getPageSize(),
                keyword, status, invoiceNo));
    }

    @RequiresPerm("inv:change")
    @GetMapping("/detail")
    public Result<Map<String, Object>> detail(@RequestParam Long id) {
        return Result.success(invChangeRequestService.detail(id));
    }

    /** 提交变更申请：建单并立即发起审批 */
    @RequiresPerm("inv:change")
    @OperLog(module = "INVOICE", operType = "INSERT", desc = "发票变更申请")
    @PostMapping("/apply")
    public Result<Long> apply(@RequestBody ChangeApplyReq req) {
        return Result.success(invChangeRequestService.apply(req.getInvoiceId(), req.getNewNetAmount(),
                req.getNewTaxAmount(), req.getNewAmount(), req.getReason()));
    }

    /** 修改草稿/被驳回单 */
    @RequiresPerm("inv:change")
    @OperLog(module = "INVOICE", operType = "UPDATE", desc = "发票变更单修改")
    @PostMapping("/update")
    public Result<Void> update(@RequestBody ChangeApplyReq req) {
        invChangeRequestService.update(req.getId(), req.getNewNetAmount(), req.getNewTaxAmount(),
                req.getNewAmount(), req.getReason());
        return Result.success();
    }

    @RequiresPerm("inv:change")
    @OperLog(module = "INVOICE", operType = "UPDATE", desc = "发票变更单提交审批")
    @PostMapping("/submit")
    public Result<Void> submit(@RequestParam Long id) {
        invChangeRequestService.submit(id);
        return Result.success();
    }

    @RequiresPerm("inv:change")
    @OperLog(module = "INVOICE", operType = "UPDATE", desc = "发票变更单撤回")
    @PostMapping("/withdraw")
    public Result<Void> withdraw(@RequestParam Long id) {
        invChangeRequestService.withdraw(id);
        return Result.success();
    }

    @Data
    public static class ChangeApplyReq {
        private Long id;
        private Long invoiceId;
        private BigDecimal newNetAmount;
        private BigDecimal newTaxAmount;
        private BigDecimal newAmount;
        private String reason;
    }
}