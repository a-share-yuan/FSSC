package com.fssc.glex.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.glex.entity.GlInterApply;
import com.fssc.glex.service.GlInterApplyService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 内部往来申请（/api/tenant/glex/inter-apply/**）：
 * 发起方挂账申请 → 内部审批 → 对方确认 → 期末抵消只引用已确认对。
 */
@RestController
@RequestMapping("/api/tenant/glex/inter-apply")
@RequiredArgsConstructor
public class GlInterApplyController {

    private final GlInterApplyService service;

    @RequiresPerm("gl:inter:apply")
    @GetMapping("/page")
    public Result<PageResult<GlInterApply>> page(PageQuery query,
                                                 @RequestParam(required = false) String period,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String keyword) {
        return Result.success(service.page(query.getPageNum(), query.getPageSize(), period, status, keyword));
    }

    @RequiresPerm("gl:inter:apply")
    @GetMapping("/detail")
    public Result<GlInterApply> detail(@RequestParam Long id) {
        return Result.success(service.detail(id));
    }

    @RequiresPerm("gl:inter:apply")
    @GetMapping("/recon")
    public Result<List<Map<String, Object>>> recon(@RequestParam String period) {
        return Result.success(service.recon(period));
    }

    @RequiresPerm("gl:inter:apply")
    @OperLog(module = "GL_INTER_APPLY", operType = "INSERT", desc = "新建内部往来申请")
    @PostMapping("/create")
    public Result<Long> create(@RequestBody GlInterApply apply) {
        return Result.success(service.create(apply));
    }

    @RequiresPerm("gl:inter:apply")
    @OperLog(module = "GL_INTER_APPLY", operType = "UPDATE", desc = "修改内部往来申请")
    @PostMapping("/update")
    public Result<Void> update(@RequestBody GlInterApply apply) {
        service.update(apply);
        return Result.success();
    }

    @RequiresPerm("gl:inter:apply")
    @OperLog(module = "GL_INTER_APPLY", operType = "UPDATE", desc = "提交内部往来申请")
    @PostMapping("/submit")
    public Result<Void> submit(@RequestParam Long id) {
        service.submit(id);
        return Result.success();
    }

    @RequiresPerm("gl:inter:apply")
    @OperLog(module = "GL_INTER_APPLY", operType = "UPDATE", desc = "撤回内部往来申请")
    @PostMapping("/withdraw")
    public Result<Void> withdraw(@RequestParam Long id) {
        service.withdraw(id);
        return Result.success();
    }

    @RequiresPerm("gl:inter:apply")
    @OperLog(module = "GL_INTER_APPLY", operType = "DELETE", desc = "作废内部往来申请")
    @PostMapping("/void")
    public Result<Void> voidApply(@RequestParam Long id) {
        service.voidApply(id);
        return Result.success();
    }

    /** 对方确认：后端另行校验「操作人须属对方公司」，权限码只做入口门控 */
    @RequiresPerm("gl:inter:confirm")
    @OperLog(module = "GL_INTER_APPLY", operType = "UPDATE", desc = "对方确认内部往来")
    @PostMapping("/confirm")
    public Result<Void> confirm(@RequestParam Long id,
                                @RequestParam(required = false) String remark) {
        service.confirm(id, remark);
        return Result.success();
    }
}
