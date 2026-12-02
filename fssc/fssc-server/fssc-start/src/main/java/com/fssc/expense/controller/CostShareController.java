package com.fssc.expense.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.expense.entity.ExpCostShare;
import com.fssc.expense.service.CostShareService;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 独立费用分摊单（/api/tenant/expense/cost-share/**）。
 * 读写权限沿用费用分摊既有权限点（exp:share:list/create/update），不另造一套权限码。
 */
@RestController
@RequestMapping("/api/tenant/expense/cost-share")
@RequiredArgsConstructor
public class CostShareController {

    private final CostShareService costShareService;

    @RequiresPerm("exp:share:list")
    @GetMapping("/page")
    public Result<PageResult<ExpCostShare>> page(PageQuery query,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestParam(required = false) String status) {
        return Result.success(costShareService.page(query.getPageNum(), query.getPageSize(), keyword, status));
    }

    @RequiresPerm("exp:share:list")
    @GetMapping("/detail")
    public Result<Map<String, Object>> detail(@RequestParam Long id) {
        return Result.success(costShareService.detail(id));
    }

    @RequiresPerm("exp:share:create")
    @OperLog(module = "EXP_COST_SHARE", operType = "INSERT", desc = "新建独立费用分摊单")
    @PostMapping("/create")
    public Result<Long> create(@RequestBody ExpCostShare share) {
        return Result.success(costShareService.create(share));
    }

    @RequiresPerm("exp:share:update")
    @OperLog(module = "EXP_COST_SHARE", operType = "UPDATE", desc = "修改独立费用分摊单")
    @PostMapping("/update")
    public Result<Void> update(@RequestBody ExpCostShare share) {
        costShareService.update(share);
        return Result.success();
    }

    @RequiresPerm("exp:share:create")
    @OperLog(module = "EXP_COST_SHARE", operType = "UPDATE", desc = "提交独立费用分摊单")
    @PostMapping("/submit")
    public Result<Void> submit(@RequestParam Long id) {
        costShareService.submit(id);
        return Result.success();
    }

    @RequiresPerm("exp:share:update")
    @OperLog(module = "EXP_COST_SHARE", operType = "UPDATE", desc = "撤回独立费用分摊单")
    @PostMapping("/withdraw")
    public Result<Void> withdraw(@RequestParam Long id) {
        costShareService.withdraw(id);
        return Result.success();
    }

    @RequiresPerm("exp:share:delete")
    @OperLog(module = "EXP_COST_SHARE", operType = "DELETE", desc = "作废独立费用分摊单")
    @PostMapping("/void")
    public Result<Void> voidShare(@RequestParam Long id) {
        costShareService.voidShare(id);
        return Result.success();
    }
}
