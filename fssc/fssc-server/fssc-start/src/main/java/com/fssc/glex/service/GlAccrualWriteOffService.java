package com.fssc.glex.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;
import com.fssc.common.util.AmountCnUtil;
import com.fssc.budget.service.BudgetService;
import com.fssc.expense.entity.ExpBill;
import com.fssc.expense.entity.ExpBillLine;
import com.fssc.expense.mapper.ExpBillLineMapper;
import com.fssc.expense.mapper.ExpBillMapper;
import com.fssc.framework.org.OrgGuard;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.glex.entity.GlAccrualWriteoff;
import com.fssc.glex.entity.GlJournalEntry;
import com.fssc.glex.mapper.GlAccrualWriteoffMapper;
import com.fssc.glex.mapper.GlJournalEntryMapper;
import com.fssc.masterdata.entity.MdExpenseItem;
import com.fssc.masterdata.mapper.MdExpenseItemMapper;
import com.fssc.system.service.NumberRuleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 预提/待摊 → 报销下推核销（GL_ACCRUAL / GL_DEFER）。
 *
 * <p>解决的问题：预提在提交时即按「申请占用」扣预算，若之后发生实际费用再报销一次，
 * 同一笔支出会占用两次预算。<b>本版的解＝下推核销</b>：预提单下推生成报销草稿，
 * 报销<b>提交</b>时按实际报销额释放对应预提占用，预提单的核销状态随累计核销额推进
 * （未核销 → 部分核销 → 已核销）。不做次期自动冲回。</p>
 *
 * <p>释放腿只挂在报销提交（{@code ExpenseBillService#submit}）与报销作废（{@code voidBill}）
 * 两个点上：下推只登记台账不动预算，未提交的报销草稿不释放额度——草稿是可以改金额的，
 * 提前释放会让「改了金额再提交」的差额无处追。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GlAccrualWriteOffService {

    private static final Set<String> WRITE_OFF_TYPES = Set.of("ACCRUAL", "DEFER");
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private final GlJournalEntryMapper journalMapper;
    private final GlAccrualWriteoffMapper writeoffMapper;
    private final BudgetService budgetService;
    private final ExpBillMapper expBillMapper;
    private final ExpBillLineMapper expBillLineMapper;
    private final MdExpenseItemMapper mdExpenseItemMapper;
    private final NumberRuleService numberRuleService;
    private final OrgGuard orgGuard;

    // ------------------------------------------------------------------
    // 下推
    // ------------------------------------------------------------------

    /**
     * 下推报销：按预提单未核销余额生成一张报销草稿并登记核销台账。
     * 预提单须已记账（POSTED）；已有未提交的下推草稿时拒绝重复下推。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> pushClaim(Long accrualId, Long itemId, String title) {
        GlJournalEntry entry = requireEntry(accrualId);
        assertWriteOffEntry(entry);
        orgGuard.assertVisible(entry.getCompanyId(), null);
        if (!"POSTED".equals(entry.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "仅已记账的" + typeName(entry.getEntryType()) + "单可下推报销，当前状态: " + entry.getStatus());
        }
        Long pending = writeoffMapper.selectCount(new LambdaQueryWrapper<GlAccrualWriteoff>()
                .eq(GlAccrualWriteoff::getAccrualId, accrualId)
                .eq(GlAccrualWriteoff::getStatus, "PENDING"));
        if (pending != null && pending > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "该" + typeName(entry.getEntryType()) + "单已有下推未提交的报销草稿，请先提交或作废该草稿");
        }
        BigDecimal remain = nvl(entry.getAmount()).subtract(nvl(entry.getWriteOffAmount()));
        if (remain.compareTo(TOLERANCE) <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "该" + typeName(entry.getEntryType()) + "单已全部核销（金额 " + entry.getAmount() + "），无需再下推");
        }
        Long useItemId = itemId != null ? itemId : entry.getExpenseItemId();
        if (useItemId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请指定报销费用项（预提单未登记费用项目）");
        }
        MdExpenseItem item = mdExpenseItemMapper.selectById(useItemId);
        if (item == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "费用项不存在: " + useItemId);
        }
        LoginUser lu = UserContext.get();
        LocalDate today = LocalDate.now();
        String billTitle = title != null && !title.isBlank()
                ? title : typeName(entry.getEntryType()) + "下推报销-" + entry.getEntryNo();

        ExpBill bill = new ExpBill();
        bill.setTenantId(TenantContext.getTenantId());
        bill.setBillType("CLAIM");
        bill.setBillSubType("ACCRUAL_WRITEOFF");
        bill.setBillNo(genClaimNo());
        bill.setTitle(billTitle);
        bill.setCompanyId(entry.getCompanyId());
        bill.setSettleCompanyId(entry.getCompanyId());
        bill.setDeptId(entry.getDeptId());
        bill.setApplyUserId(lu == null ? null : lu.getUserId());
        bill.setApplyUserName(displayName(lu));
        bill.setApplyDate(today);
        bill.setPeriodYear(today.getYear());
        bill.setPeriodMonth(today.getMonthValue());
        bill.setCurrencyCode("CNY");
        bill.setPriceType("TAX_IN");
        bill.setTotalAmount(remain);
        bill.setNetAmount(remain);
        bill.setTaxAmount(BigDecimal.ZERO);
        bill.setAmountCn(AmountCnUtil.toCn(remain));
        bill.setStatus("DRAFT");
        bill.setImageStatus("NONE");
        bill.setRemark("由" + typeName(entry.getEntryType()) + "单 " + entry.getEntryNo()
                + " 下推生成；提交后按实际报销额释放对应预提占用");
        expBillMapper.insert(bill);

        ExpBillLine line = new ExpBillLine();
        line.setTenantId(TenantContext.getTenantId());
        line.setBillId(bill.getId());
        line.setLineNo(1);
        line.setItemId(useItemId);
        line.setItemName(item.getItemName());
        line.setExpenseDate(today);
        line.setDeptId(entry.getDeptId());
        line.setCurrencyCode("CNY");
        line.setPriceType("TAX_IN");
        line.setOrigAmount(remain);
        line.setAmount(remain);
        line.setNetAmount(remain);
        line.setTaxAmount(BigDecimal.ZERO);
        line.setRemark("预提核销：" + entry.getEntryNo());
        expBillLineMapper.insert(line);

        GlAccrualWriteoff wo = new GlAccrualWriteoff();
        wo.setTenantId(TenantContext.getTenantId());
        wo.setAccrualId(entry.getId());
        wo.setAccrualNo(entry.getEntryNo());
        wo.setClaimBillId(bill.getId());
        wo.setClaimBillNo(bill.getBillNo());
        wo.setWriteoffAmount(remain);
        wo.setStatus("PENDING");
        writeoffMapper.insert(wo);

        // 下推只是登记，不动预算占用；核销状态从 null 显式落成 UNWRITTEN，便于页面区分「未核销」与「不涉核销」
        if (entry.getWriteOffStatus() == null) {
            GlJournalEntry upd = new GlJournalEntry();
            upd.setId(entry.getId());
            upd.setWriteOffStatus("UNWRITTEN");
            journalMapper.updateById(upd);
        }
        log.info("{}单 {} 下推报销草稿 {}（{}），待提交后释放占用",
                typeName(entry.getEntryType()), entry.getEntryNo(), bill.getBillNo(), remain);
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("billId", bill.getId());
        ret.put("billNo", bill.getBillNo());
        ret.put("amount", remain);
        ret.put("writeoffId", wo.getId());
        return ret;
    }

    // ------------------------------------------------------------------
    // 报销提交 / 作废收尾
    // ------------------------------------------------------------------

    /**
     * 报销提交时释放对应预提占用（由 {@code ExpenseBillService#submit} 调用）。
     * 释放额＝min(台账登记额, 报销实提交额, 预提剩余未核销额)，累计写回预提单核销状态。
     * 与提交同事务：预算释放失败则提交一并回滚，不出现「报销已提交、预提还占着」的双重占用。
     *
     * @return 实际释放的预提金额；0＝本单不是下推单或无待处理台账
     */
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal releaseForClaim(Long claimBillId) {
        if (claimBillId == null) {
            return BigDecimal.ZERO;
        }
        List<GlAccrualWriteoff> rows = writeoffMapper.selectList(new LambdaQueryWrapper<GlAccrualWriteoff>()
                .eq(GlAccrualWriteoff::getClaimBillId, claimBillId)
                .eq(GlAccrualWriteoff::getStatus, "PENDING"));
        if (rows.isEmpty()) {
            return BigDecimal.ZERO;
        }
        ExpBill claim = expBillMapper.selectById(claimBillId);
        BigDecimal claimAmount = claim == null ? null : claim.getTotalAmount();
        BigDecimal released = BigDecimal.ZERO;
        for (GlAccrualWriteoff row : rows) {
            GlJournalEntry entry = journalMapper.selectById(row.getAccrualId());
            if (entry == null) {
                log.warn("下推台账 {} 指向的预提单 {} 不存在，跳过释放", row.getId(), row.getAccrualId());
                continue;
            }
            BigDecimal remain = nvl(entry.getAmount()).subtract(nvl(entry.getWriteOffAmount()));
            BigDecimal take = nvl(row.getWriteoffAmount());
            if (claimAmount != null && claimAmount.signum() > 0 && take.compareTo(claimAmount) > 0) {
                take = claimAmount;
            }
            if (take.compareTo(remain) > 0) {
                take = remain;
            }
            if (take.signum() <= 0) {
                GlAccrualWriteoff cancel = new GlAccrualWriteoff();
                cancel.setId(row.getId());
                cancel.setStatus("CANCELLED");
                writeoffMapper.updateById(cancel);
                continue;
            }
            String bizType = "ACCRUAL".equals(entry.getEntryType()) ? "GL_ACCRUAL" : "GL_DEFER";
            budgetService.releaseAccrualOccupyPartial(bizType, entry.getId(), entry.getEntryNo(), take);
            GlAccrualWriteoff upd = new GlAccrualWriteoff();
            upd.setId(row.getId());
            upd.setStatus("RELEASED");
            upd.setWriteoffAmount(take);
            writeoffMapper.updateById(upd);
            released = released.add(take);
            refreshEntryWriteOff(entry);
            log.info("报销单 {} 提交：释放预提单 {} 占用 {}（累计核销 {}）",
                    claimBillId, entry.getEntryNo(), take, nvl(entry.getWriteOffAmount()).add(take));
        }
        return released;
    }

    /**
     * 下推草稿作废/删除时撤销下推登记（不动预算——草稿从未释放过）。
     * 由 {@code ExpenseBillService#voidBill} 调用，失败不阻断作废主流程。
     */
    @Transactional(rollbackFor = Exception.class)
    public int cancelForClaim(Long claimBillId) {
        if (claimBillId == null) {
            return 0;
        }
        List<GlAccrualWriteoff> rows = writeoffMapper.selectList(new LambdaQueryWrapper<GlAccrualWriteoff>()
                .eq(GlAccrualWriteoff::getClaimBillId, claimBillId)
                .eq(GlAccrualWriteoff::getStatus, "PENDING"));
        int done = 0;
        for (GlAccrualWriteoff row : rows) {
            GlAccrualWriteoff upd = new GlAccrualWriteoff();
            upd.setId(row.getId());
            upd.setStatus("CANCELLED");
            writeoffMapper.updateById(upd);
            GlJournalEntry entry = journalMapper.selectById(row.getAccrualId());
            if (entry != null) {
                refreshEntryWriteOff(entry);
            }
            done++;
        }
        return done;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** 预提单＋其下推台账（详情抽屉用） */
    public Map<String, Object> detail(Long accrualId) {
        GlJournalEntry entry = requireEntry(accrualId);
        List<GlAccrualWriteoff> rows = writeoffMapper.selectList(new LambdaQueryWrapper<GlAccrualWriteoff>()
                .eq(GlAccrualWriteoff::getAccrualId, accrualId)
                .orderByDesc(GlAccrualWriteoff::getId));
        enrich(rows);
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("entry", entry);
        ret.put("writeoffs", rows);
        return ret;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 按台账重算并写回核销状态与累计核销额（以 RELEASED 行为唯一事实源） */
    private void refreshEntryWriteOff(GlJournalEntry entry) {
        List<GlAccrualWriteoff> all = writeoffMapper.selectList(new LambdaQueryWrapper<GlAccrualWriteoff>()
                .eq(GlAccrualWriteoff::getAccrualId, entry.getId())
                .eq(GlAccrualWriteoff::getStatus, "RELEASED"));
        BigDecimal written = all.stream()
                .map(w -> nvl(w.getWriteoffAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String status;
        if (written.signum() <= 0) {
            status = "UNWRITTEN";
        } else if (written.add(TOLERANCE).compareTo(nvl(entry.getAmount())) >= 0) {
            status = "WRITTEN";
        } else {
            status = "PARTIAL";
        }
        GlJournalEntry upd = new GlJournalEntry();
        upd.setId(entry.getId());
        upd.setWriteOffStatus(status);
        upd.setWriteOffAmount(written);
        journalMapper.updateById(upd);
        entry.setWriteOffStatus(status);
        entry.setWriteOffAmount(written);
    }

    private void enrich(List<GlAccrualWriteoff> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> billIds = rows.stream().map(GlAccrualWriteoff::getClaimBillId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ExpBill> bills = new HashMap<>();
        if (!billIds.isEmpty()) {
            for (ExpBill b : expBillMapper.selectBatchIds(billIds)) {
                bills.put(b.getId(), b);
            }
        }
        for (GlAccrualWriteoff r : rows) {
            ExpBill b = bills.get(r.getClaimBillId());
            if (b != null) {
                r.setClaimBillNo(b.getBillNo());
                r.setClaimStatus(b.getStatus());
            }
        }
    }

    private GlJournalEntry requireEntry(Long id) {
        GlJournalEntry entry = journalMapper.selectById(id);
        if (entry == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "总账记账单不存在: " + id);
        }
        return entry;
    }

    private void assertWriteOffEntry(GlJournalEntry entry) {
        if (entry.getEntryType() == null || !WRITE_OFF_TYPES.contains(entry.getEntryType())) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "仅费用预提/待摊单可下推报销，当前类型: " + entry.getEntryType());
        }
    }

    private String genClaimNo() {
        try {
            return numberRuleService.next("EXP_CLAIM");
        } catch (Exception e) {
            log.warn("EXP_CLAIM 编号规则取号失败，降级时间戳编号: {}", e.getMessage());
            return "CLM" + System.currentTimeMillis();
        }
    }

    private static BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String typeName(String entryType) {
        return "DEFER".equals(entryType) ? "费用待摊" : "费用预提";
    }

    private static String displayName(LoginUser lu) {
        if (lu == null) {
            return null;
        }
        if (lu.getRealName() != null && !lu.getRealName().isBlank()) {
            return lu.getRealName();
        }
        return lu.getUsername();
    }
}
