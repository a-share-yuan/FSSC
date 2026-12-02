package com.fssc.glex.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.common.exception.BizException;
import com.fssc.common.core.ErrorCode;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.glex.entity.GlJournalEntry;
import com.fssc.glex.service.GlAccrualWriteOffService;
import com.fssc.glex.service.GlJournalService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/** GL 一般总账记账（/api/tenant/glex/journal/**）：费用预提/待摊/手工凭证/其他收款。 */
@RestController
@RequestMapping("/api/tenant/glex/journal")
@RequiredArgsConstructor
public class GlJournalController {

    private final GlJournalService service;
    private final GlAccrualWriteOffService writeOffService;

    @RequiresPerm("gl:journal:list")
    @GetMapping("/page")
    public Result<PageResult<GlJournalEntry>> page(PageQuery query, String period, String entryType, String keyword) {
        return Result.success(service.page(query.getPageNum(), query.getPageSize(), period, entryType, keyword));
    }

    @RequiresPerm("gl:journal:generate")
    @OperLog(module = "GL_JOURNAL", operType = "INSERT", desc = "一般总账记账并发起审批")
    @PostMapping("/generate")
    public Result<GlJournalEntry> generate(@RequestParam String period,
                                           @RequestParam String entryType,
                                           @RequestParam(required = false) String summary,
                                           @RequestParam(required = false) BigDecimal amount,
                                           @RequestParam(required = false) Long debitSubjectId,
                                           @RequestParam(required = false) Long creditSubjectId,
                                           // 预提/待摊的预算维度（费用项 + 承担部门）与软控超支理由；
                                           // 不传时按 md_item_budget_map 兜底定位预算行
                                           @RequestParam(required = false) Long expenseItemId,
                                           @RequestParam(required = false) Long deptId,
                                           @RequestParam(required = false) String overrunReason) {
        if (amount == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "金额不能为空");
        }
        return Result.success(service.generate(period, entryType, summary, amount, debitSubjectId, creditSubjectId,
                expenseItemId, deptId, overrunReason));
    }

    /**
     * 记账域冲销出口（红字反向凭证 / 草稿凭证作废）。
     * 权限暂复用已种子的 {@code gl:journal:generate}——冲销与制单同属记账岗职责，
     * 独立权限码 gl:journal:reverse 需 sys_menu 种子扩码并由权限治理口径授予（报告列为待确认项）。
     */
    @RequiresPerm("gl:journal:generate")
    @OperLog(module = "GL_JOURNAL", operType = "UPDATE", desc = "一般总账记账冲销")
    @PostMapping("/{id}/reverse")
    public Result<Map<String, Object>> reverse(@PathVariable Long id,
                                                         @RequestParam(required = false) String reason) {
        return Result.success(service.reverse(id, reason));
    }

    /**
     * 预提/待摊下推报销：按未核销余额生成报销草稿并登记核销台账。
     * 提交报销时按实际报销额释放对应预提占用（见 ExpenseBillService#submit）。
     */
    @RequiresPerm("gl:journal:generate")
    @OperLog(module = "GL_JOURNAL", operType = "INSERT", desc = "预提/待摊下推报销")
    @PostMapping("/{id}/push-claim")
    public Result<Map<String, Object>> pushClaim(@PathVariable Long id,
                                                 @RequestParam(required = false) Long itemId,
                                                 @RequestParam(required = false) String title) {
        return Result.success(writeOffService.pushClaim(id, itemId, title));
    }

    /** 预提单＋下推核销台账（详情抽屉：看清已下推金额与报销单状态） */
    @RequiresPerm("gl:journal:list")
    @GetMapping("/{id}/writeoffs")
    public Result<Map<String, Object>> writeoffs(@PathVariable Long id) {
        return Result.success(writeOffService.detail(id));
    }
}