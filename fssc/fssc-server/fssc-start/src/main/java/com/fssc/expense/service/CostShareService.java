package com.fssc.expense.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.common.util.AmountCnUtil;
import com.fssc.expense.entity.ExpBill;
import com.fssc.expense.entity.ExpBillLine;
import com.fssc.expense.entity.ExpBillRelation;
import com.fssc.expense.entity.ExpCostShare;
import com.fssc.expense.entity.ExpCostShareLine;
import com.fssc.expense.mapper.ExpBillLineMapper;
import com.fssc.expense.mapper.ExpBillMapper;
import com.fssc.expense.mapper.ExpBillRelationMapper;
import com.fssc.expense.mapper.ExpCostShareLineMapper;
import com.fssc.expense.mapper.ExpCostShareMapper;
import com.fssc.framework.org.OrgGuard;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.masterdata.entity.MdExpenseItem;
import com.fssc.masterdata.mapper.MdExpenseItemMapper;
import com.fssc.system.entity.SysCompany;
import com.fssc.system.mapper.SysCompanyMapper;
import com.fssc.system.service.NumberRuleService;
import com.fssc.workflow.service.WfEngineFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 独立费用分摊单（exp_cost_share，COST_SHARE）。
 *
 * <p>与单据内分摊（{@code exp_bill_share}）的分工：单据内分摊只在本单记账维度上拆比例；
 * 本单证面向跨组织分摊——把一笔已发生费用的承担额转到其它公司，生效时按承担行各生成
 * 一张目标组织的报销草稿（CLAIM DRAFT），由该组织自行提交走既有报销审批与预算占用，
 * 不另立分摊账、不直接写凭证。</p>
 *
 * <p>唯一生效腿：审批通过收尾（{@link com.fssc.expense.action.CostShareBizAction}）
 * → {@link #applyApproved}。服务本身不提供绕过审批直接生成目标组织单据的入口，
 * 因此「比例合计 100% / 金额合计＝总额」的校验一旦被绕过，生效侧会以失败冒泡而不是照单全收。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CostShareService {

    private final ExpCostShareMapper shareMapper;
    private final ExpCostShareLineMapper lineMapper;
    private final ExpBillMapper expBillMapper;
    private final ExpBillLineMapper expBillLineMapper;
    private final ExpBillRelationMapper expBillRelationMapper;
    private final MdExpenseItemMapper mdExpenseItemMapper;
    private final SysCompanyMapper sysCompanyMapper;
    private final NumberRuleService numberRuleService;
    private final WfEngineFacade wfEngineFacade;
    private final OrgGuard orgGuard;

    private static final ObjectMapper OM = new ObjectMapper();
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public PageResult<ExpCostShare> page(long pageNum, long pageSize, String keyword, String status) {
        LambdaQueryWrapper<ExpCostShare> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(ExpCostShare::getStatus, status.trim().toUpperCase());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(ExpCostShare::getShareNo, keyword)
                    .or().like(ExpCostShare::getReason, keyword));
        }
        Long scopeC = orgGuard.enforceCompany();
        if (scopeC != null) {
            qw.eq(ExpCostShare::getCompanyId, scopeC);
        }
        qw.orderByDesc(ExpCostShare::getId);
        Page<ExpCostShare> p = shareMapper.selectPage(Page.of(pageNum, pageSize), qw);
        fillShareInfo(p.getRecords());
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    /** 详情：分摊单＋承担行（含目标组织名称与生成的报销单号） */
    public Map<String, Object> detail(Long id) {
        ExpCostShare share = requireShare(id);
        List<ExpCostShareLine> lines = listLines(id);
        enrichLines(lines);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("share", share);
        r.put("lines", lines);
        return r;
    }

    public List<ExpCostShareLine> listLines(Long shareId) {
        return lineMapper.selectList(new LambdaQueryWrapper<ExpCostShareLine>()
                .eq(ExpCostShareLine::getShareId, shareId)
                .orderByAsc(ExpCostShareLine::getId));
    }

    // ------------------------------------------------------------------
    // 制单
    // ------------------------------------------------------------------

    /** 新建分摊单（DRAFT）：校验总额、承担行、比例/金额合计 */
    @Transactional(rollbackFor = Exception.class)
    public Long create(ExpCostShare share) {
        if (share == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        assertHeader(share);
        List<ExpCostShareLine> lines = normalizeLines(share);
        assertAllocations(share, lines);
        LoginUser lu = UserContext.get();
        share.setId(null);
        share.setTenantId(TenantContext.getTenantId());
        share.setShareNo(nextShareNo());
        share.setStatus("DRAFT");
        share.setApplyUserId(lu == null ? null : lu.getUserId());
        share.setApplyUserName(displayName(lu));
        if (share.getCompanyId() == null) {
            share.setCompanyId(lu == null ? null : lu.getCompanyId());
        }
        if (share.getDeptId() == null) {
            share.setDeptId(lu == null ? null : lu.getDeptId());
        }
        shareMapper.insert(share);
        persistLines(share.getId(), lines);
        log.info("独立费用分摊单 {} 已建（{} 行，总额 {}）", share.getShareNo(), lines.size(), share.getTotalAmount());
        return share.getId();
    }

    /** 修改草稿/已驳回单（承担行整单覆盖） */
    @Transactional(rollbackFor = Exception.class)
    public void update(ExpCostShare share) {
        if (share == null || share.getId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "分摊单ID必填");
        }
        ExpCostShare exist = requireShare(share.getId());
        if (!"DRAFT".equals(exist.getStatus()) && !"REJECTED".equals(exist.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的分摊单可修改，当前: " + exist.getStatus());
        }
        assertHeader(share);
        List<ExpCostShareLine> lines = normalizeLines(share);
        assertAllocations(share, lines);
        ExpCostShare upd = new ExpCostShare();
        upd.setId(share.getId());
        upd.setSourceBillId(share.getSourceBillId());
        upd.setSourceItemId(share.getSourceItemId());
        upd.setSourceSubjectId(share.getSourceSubjectId());
        upd.setTotalAmount(share.getTotalAmount());
        upd.setReason(share.getReason());
        upd.setShareMode(share.getShareMode());
        shareMapper.updateById(upd);
        lineMapper.delete(new LambdaQueryWrapper<ExpCostShareLine>()
                .eq(ExpCostShareLine::getShareId, share.getId()));
        persistLines(share.getId(), lines);
    }

    /** 提交审批：DRAFT/REJECTED → APPROVING，发起 COST_SHARE 流程 */
    @Transactional(rollbackFor = Exception.class)
    public void submit(Long id) {
        ExpCostShare share = requireShare(id);
        if (!"DRAFT".equals(share.getStatus()) && !"REJECTED".equals(share.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的分摊单可提交，当前: " + share.getStatus());
        }
        List<ExpCostShareLine> lines = listLines(id);
        assertAllocations(share, lines);
        ExpCostShare upd = new ExpCostShare();
        upd.setId(id);
        upd.setStatus("APPROVING");
        upd.setApplyTime(LocalDateTime.now());
        LoginUser lu = UserContext.get();
        if (upd.getApplyUserId() == null && lu != null) {
            upd.setApplyUserId(lu.getUserId());
        }
        shareMapper.updateById(upd);
        Long userId = lu == null ? null : lu.getUserId();
        try {
            // 「财务经理」是 COMPANY 域角色：缺 companyId 流程变量时引擎在本公司取不到人，
            // 第二节会以「本单据未挂公司维度」办不下去。发起时把承担/发起组织带上。
            Map<String, Object> extraVars = new HashMap<>();
            Long scopeCompany = share.getCompanyId() != null ? share.getCompanyId()
                    : (lu == null ? null : lu.getCompanyId());
            extraVars.put("companyId", scopeCompany);
            String instId = wfEngineFacade.start("COST_SHARE", id, userId,
                    "费用分摊审批-" + share.getShareNo(), share.getTotalAmount(), null, extraVars);
            if (instId != null) {
                ExpCostShare link = new ExpCostShare();
                link.setId(id);
                link.setProcInstId(instId);
                shareMapper.updateById(link);
            }
        } catch (Exception ex) {
            log.error("分摊单 {} 发起 COST_SHARE 审批流失败: {}", share.getShareNo(), ex.getMessage(), ex);
            throw new BizException(ErrorCode.PARAM_INVALID, "发起费用分摊审批失败: " + ex.getMessage());
        }
        log.info("独立费用分摊单 {} 已提交审批（{} → APPROVING）", share.getShareNo(), share.getStatus());
    }

    /** 撤回：流程撤回＋回草稿 */
    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long id) {
        ExpCostShare share = requireShare(id);
        if (!"APPROVING".equals(share.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅审批中的分摊单可撤回，当前: " + share.getStatus());
        }
        Long userId = UserContext.get() == null ? null : UserContext.get().getUserId();
        if (share.getProcInstId() != null && !share.getProcInstId().isBlank()) {
            boolean ok = wfEngineFacade.withdraw(share.getProcInstId(), userId);
            if (!ok) {
                throw new BizException(ErrorCode.PARAM_INVALID, "流程撤回失败（可能已有节点办理），请到流程中心处理");
            }
        }
        ExpCostShare upd = new ExpCostShare();
        upd.setId(id);
        upd.setStatus("DRAFT");
        shareMapper.updateById(upd);
        log.info("独立费用分摊单 {} 已撤回（APPROVING → DRAFT）", share.getShareNo());
    }

    /** 作废草稿/已驳回单 */
    @Transactional(rollbackFor = Exception.class)
    public void voidShare(Long id) {
        ExpCostShare share = requireShare(id);
        if (!"DRAFT".equals(share.getStatus()) && !"REJECTED".equals(share.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的分摊单可作废，当前: " + share.getStatus());
        }
        ExpCostShare upd = new ExpCostShare();
        upd.setId(id);
        upd.setStatus("VOID");
        shareMapper.updateById(upd);
    }

    // ------------------------------------------------------------------
    // 审批收尾
    // ------------------------------------------------------------------

    /**
     * 审批通过生效（唯一生成目标组织单据的腿）：
     * 复核合计校验 → 逐承担行生成目标组织报销草稿 → 回写源单分摊状态 → EFFECTIVE。
     * 任一行失败整单回滚，不出现「部分组织已生成、部分没生成」的半生效状态。
     */
    @Transactional(rollbackFor = Exception.class)
    public void applyApproved(Long id) {
        ExpCostShare share = requireShare(id);
        if ("EFFECTIVE".equals(share.getStatus())) {
            return; // 幂等：事件重放不二次生成
        }
        if (!"APPROVING".equals(share.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "分摊单 " + share.getShareNo() + " 非审批中状态，不能生效: " + share.getStatus());
        }
        List<ExpCostShareLine> lines = listLines(id);
        assertAllocations(share, lines);
        String itemName = resolveItemName(share, lines);
        for (ExpCostShareLine line : lines) {
            if (line.getClaimBillId() != null) {
                continue; // 逐行幂等
            }
            Long claimId = createClaimDraft(share, line, itemName);
            ExpCostShareLine updLine = new ExpCostShareLine();
            updLine.setId(line.getId());
            updLine.setClaimBillId(claimId);
            lineMapper.updateById(updLine);
        }
        markSourceShared(share);
        ExpCostShare upd = new ExpCostShare();
        upd.setId(id);
        upd.setStatus("EFFECTIVE");
        upd.setEffectTime(LocalDateTime.now());
        shareMapper.updateById(upd);
        log.info("独立费用分摊单 {} 审批通过，已生成 {} 张目标组织报销草稿", share.getShareNo(), lines.size());
    }

    /** 审批驳回：APPROVING → REJECTED（可改后重提） */
    @Transactional(rollbackFor = Exception.class)
    public void markRejected(Long id, String remark) {
        ExpCostShare share = requireShare(id);
        if (!"APPROVING".equals(share.getStatus())) {
            return;
        }
        ExpCostShare upd = new ExpCostShare();
        upd.setId(id);
        upd.setStatus("REJECTED");
        if (remark != null && !remark.isBlank()) {
            upd.setAuditRemark(remark.length() > 500 ? remark.substring(0, 500) : remark);
        }
        shareMapper.updateById(upd);
        log.info("独立费用分摊单 {} 审批驳回（APPROVING → REJECTED）", share.getShareNo());
    }

    /** 申请人撤回的流程收尾（withdraw 入口已回退时此处幂等跳过） */
    @Transactional(rollbackFor = Exception.class)
    public void markWithdrawn(Long id) {
        ExpCostShare share = requireShare(id);
        if (!"APPROVING".equals(share.getStatus())) {
            return;
        }
        ExpCostShare upd = new ExpCostShare();
        upd.setId(id);
        upd.setStatus("DRAFT");
        shareMapper.updateById(upd);
    }

    // ------------------------------------------------------------------
    // 生效腿：目标组织报销草稿
    // ------------------------------------------------------------------

    /**
     * 按承担行生成目标组织报销草稿（CLAIM DRAFT）。
     * 直接插表而不复用 {@code ExpenseBillService.saveDraft}：saveDraft 带「单据公司＝建单人公司」
     * 的写入守卫，而跨组织分摊的承担组织天然不是审批人所属公司；此处按分摊单已审批的
     * 承担关系落单，申请人仍记为原分摊申请人，提交与预算占用由目标组织自行完成。
     */
    private Long createClaimDraft(ExpCostShare share, ExpCostShareLine line, String itemName) {
        Long itemId = resolveItemId(share, line);
        SysCompany target = sysCompanyMapper.selectById(line.getCompanyId());
        String targetName = target == null ? String.valueOf(line.getCompanyId()) : target.getCompanyName();
        String sourceBillNo = sourceBillNo(share.getSourceBillId());
        LocalDate today = LocalDate.now();

        ExpBill bill = new ExpBill();
        bill.setTenantId(TenantContext.getTenantId());
        bill.setBillType("CLAIM");
        bill.setBillSubType("COST_SHARE");
        bill.setBillNo(genClaimNo());
        bill.setTitle("费用分摊-" + share.getShareNo() + (sourceBillNo == null ? "" : "（源单 " + sourceBillNo + "）"));
        bill.setCompanyId(line.getCompanyId());
        bill.setSettleCompanyId(line.getCompanyId());
        bill.setDeptId(line.getDeptId());
        bill.setApplyUserId(share.getApplyUserId());
        bill.setApplyUserName(share.getApplyUserName());
        bill.setApplyDate(today);
        bill.setPeriodYear(today.getYear());
        bill.setPeriodMonth(today.getMonthValue());
        bill.setCurrencyCode("CNY");
        bill.setPriceType("TAX_IN");
        bill.setTotalAmount(line.getShareAmount());
        bill.setNetAmount(line.getShareAmount());
        bill.setTaxAmount(BigDecimal.ZERO);
        bill.setAmountCn(AmountCnUtil.toCn(line.getShareAmount()));
        bill.setStatus("DRAFT");
        bill.setImageStatus("NONE");
        bill.setSourceBillId(share.getSourceBillId());
        bill.setRemark("由独立费用分摊单 " + share.getShareNo() + " 审批生效生成，承担组织：" + targetName
                + "；分摊事由：" + share.getReason()
                + (line.getRemark() == null || line.getRemark().isBlank() ? "" : "；行备注：" + line.getRemark()));
        expBillMapper.insert(bill);

        ExpBillLine bl = new ExpBillLine();
        bl.setTenantId(TenantContext.getTenantId());
        bl.setBillId(bill.getId());
        bl.setLineNo(1);
        bl.setItemId(itemId);
        bl.setItemName(itemName);
        bl.setExpenseDate(today);
        bl.setDeptId(line.getDeptId());
        bl.setSubjectId(share.getSourceSubjectId());
        bl.setCurrencyCode("CNY");
        bl.setPriceType("TAX_IN");
        bl.setOrigAmount(line.getShareAmount());
        bl.setAmount(line.getShareAmount());
        bl.setNetAmount(line.getShareAmount());
        bl.setTaxAmount(BigDecimal.ZERO);
        bl.setRemark("分摊承担：" + targetName);
        expBillLineMapper.insert(bl);

        if (share.getSourceBillId() != null) {
            ExpBillRelation rel = new ExpBillRelation();
            rel.setTenantId(TenantContext.getTenantId());
            rel.setSourceBillId(share.getSourceBillId());
            rel.setTargetBillId(bill.getId());
            rel.setRelationType("COST_SHARE");
            rel.setUseAmount(line.getShareAmount());
            expBillRelationMapper.insert(rel);
        }
        log.info("分摊单 {} 承担行 {} → 目标组织 {} 报销草稿 {}", share.getShareNo(),
                line.getId(), line.getCompanyId(), bill.getBillNo());
        return bill.getId();
    }

    /** 回写源单分摊状态（ext_json 合并写，不清除既有键） */
    private void markSourceShared(ExpCostShare share) {
        if (share.getSourceBillId() == null) {
            return;
        }
        ExpBill src = expBillMapper.selectById(share.getSourceBillId());
        if (src == null) {
            log.warn("分摊单 {} 的源单 {} 不存在，跳过分摊状态回写", share.getShareNo(), share.getSourceBillId());
            return;
        }
        String merged;
        try {
            ObjectNode node = src.getExtJson() == null || src.getExtJson().isBlank()
                    ? OM.createObjectNode() : (ObjectNode) OM.readTree(src.getExtJson());
            node.put("costShareStatus", "SHARED");
            node.put("costShareNo", share.getShareNo());
            merged = OM.writeValueAsString(node);
        } catch (Exception e) {
            log.warn("源单 {} ext_json 解析失败，改为覆盖写分摊标记: {}", src.getId(), e.getMessage());
            merged = "{\"costShareStatus\":\"SHARED\",\"costShareNo\":\"" + share.getShareNo() + "\"}";
        }
        ExpBill upd = new ExpBill();
        upd.setId(src.getId());
        upd.setExtJson(merged);
        expBillMapper.updateById(upd);
    }

    // ------------------------------------------------------------------
    // 校验
    // ------------------------------------------------------------------

    private void assertHeader(ExpCostShare share) {
        if (share.getTotalAmount() == null || share.getTotalAmount().signum() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "分摊总金额必须大于 0");
        }
        if (share.getReason() == null || share.getReason().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "分摊事由必填");
        }
        String mode = share.getShareMode() == null ? "" : share.getShareMode().trim().toUpperCase();
        if (!"RATIO".equals(mode) && !"AMOUNT".equals(mode)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "分摊方式只支持 RATIO（按比例）或 AMOUNT（按金额）");
        }
        share.setShareMode(mode);
        if (share.getSourceBillId() == null && share.getSourceItemId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "无源单的独立分摊必须指定源费用项（否则目标组织无法落报销行）");
        }
        if (share.getSourceBillId() != null && expBillMapper.selectById(share.getSourceBillId()) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "源费用单不存在: " + share.getSourceBillId());
        }
    }

    private List<ExpCostShareLine> normalizeLines(ExpCostShare share) {
        List<ExpCostShareLine> lines = share.getLines();
        if (lines == null || lines.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "至少需要一行承担组织");
        }
        List<ExpCostShareLine> clean = new ArrayList<>();
        for (ExpCostShareLine l : lines) {
            if (l == null || l.getCompanyId() == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "每一承担行都必须指定目标组织");
            }
            ExpCostShareLine n = new ExpCostShareLine();
            n.setCompanyId(l.getCompanyId());
            n.setDeptId(l.getDeptId());
            n.setShareRatio(l.getShareRatio());
            n.setShareAmount(l.getShareAmount());
            n.setRemark(l.getRemark());
            clean.add(n);
        }
        Set<Long> companies = clean.stream().map(ExpCostShareLine::getCompanyId).collect(Collectors.toSet());
        if (companies.size() != clean.size()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "同一目标组织只能出现一行，请合并重复行");
        }
        return clean;
    }

    /**
     * 分摊合计校验（比例合计 100% / 金额合计＝总额）。
     * RATIO 模式按比例推导各行金额，末行吸收分位尾差，保证「行金额合计＝总额」恒成立。
     */
    private void assertAllocations(ExpCostShare share, List<ExpCostShareLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "至少需要一行承担组织");
        }
        BigDecimal total = share.getTotalAmount();
        if (total == null || total.signum() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "分摊总金额必须大于 0");
        }
        if ("RATIO".equals(share.getShareMode())) {
            BigDecimal ratioSum = BigDecimal.ZERO;
            for (ExpCostShareLine l : lines) {
                if (l.getShareRatio() == null || l.getShareRatio().signum() <= 0) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "按比例分摊时每行比例必须大于 0");
                }
                ratioSum = ratioSum.add(l.getShareRatio());
            }
            if (ratioSum.subtract(HUNDRED).abs().compareTo(TOLERANCE) > 0) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "分摊比例合计必须为 100%，当前合计 " + ratioSum.stripTrailingZeros().toPlainString() + "%");
            }
            BigDecimal allocated = BigDecimal.ZERO;
            for (int i = 0; i < lines.size(); i++) {
                ExpCostShareLine l = lines.get(i);
                BigDecimal amt;
                if (i == lines.size() - 1) {
                    amt = total.subtract(allocated); // 末行吸收尾差
                } else {
                    amt = total.multiply(l.getShareRatio()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
                    allocated = allocated.add(amt);
                }
                if (amt.signum() <= 0) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "按比例推导出的行金额必须大于 0，请检查比例");
                }
                l.setShareAmount(amt);
            }
        } else {
            BigDecimal sum = BigDecimal.ZERO;
            for (ExpCostShareLine l : lines) {
                if (l.getShareAmount() == null || l.getShareAmount().signum() <= 0) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "按金额分摊时每行金额必须大于 0");
                }
                sum = sum.add(l.getShareAmount());
            }
            if (sum.subtract(total).abs().compareTo(TOLERANCE) > 0) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "分摊金额合计 " + sum + " 与分摊总额 " + total + " 不一致（允许 0.01 误差）");
            }
            for (ExpCostShareLine l : lines) {
                l.setShareRatio(l.getShareAmount().multiply(HUNDRED).divide(total, 2, RoundingMode.HALF_UP));
            }
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private void persistLines(Long shareId, List<ExpCostShareLine> lines) {
        int i = 0;
        for (ExpCostShareLine l : lines) {
            l.setId(null);
            l.setTenantId(TenantContext.getTenantId());
            l.setShareId(shareId);
            lineMapper.insert(l);
            i++;
        }
        log.debug("分摊单 {} 写入 {} 行承担组织", shareId, i);
    }

    private Long resolveItemId(ExpCostShare share, ExpCostShareLine line) {
        if (share.getSourceItemId() != null) {
            return share.getSourceItemId();
        }
        List<ExpBillLine> srcLines = expBillLineMapper.selectList(new LambdaQueryWrapper<ExpBillLine>()
                .eq(ExpBillLine::getBillId, share.getSourceBillId())
                .orderByAsc(ExpBillLine::getLineNo));
        for (ExpBillLine l : srcLines) {
            if (l.getItemId() != null) {
                return l.getItemId();
            }
        }
        throw new BizException(ErrorCode.PARAM_INVALID,
                "无法确定分摊费用项：源单 " + sourceBillNo(share.getSourceBillId())
                        + " 无明细行或行未指定费用项，请在分摊单上指定源费用项后再提交");
    }

    private String resolveItemName(ExpCostShare share, List<ExpCostShareLine> lines) {
        Long itemId = resolveItemId(share, lines.isEmpty() ? null : lines.get(0));
        MdExpenseItem item = mdExpenseItemMapper.selectById(itemId);
        if (item != null && item.getItemName() != null) {
            return item.getItemName();
        }
        if (share.getSourceBillId() != null) {
            List<ExpBillLine> srcLines = expBillLineMapper.selectList(new LambdaQueryWrapper<ExpBillLine>()
                    .eq(ExpBillLine::getBillId, share.getSourceBillId())
                    .orderByAsc(ExpBillLine::getLineNo));
            for (ExpBillLine l : srcLines) {
                if (l.getItemName() != null && !l.getItemName().isBlank()) {
                    return l.getItemName();
                }
            }
        }
        return "费用分摊";
    }

    private String sourceBillNo(Long sourceBillId) {
        if (sourceBillId == null) {
            return null;
        }
        ExpBill b = expBillMapper.selectById(sourceBillId);
        return b == null ? null : b.getBillNo();
    }

    private String genClaimNo() {
        try {
            return numberRuleService.next("EXP_CLAIM");
        } catch (Exception e) {
            log.warn("EXP_CLAIM 编号规则取号失败，降级时间戳编号: {}", e.getMessage());
            return "CLM" + System.currentTimeMillis();
        }
    }

    private String nextShareNo() {
        try {
            return numberRuleService.next("COST_SHARE");
        } catch (Exception e) {
            log.warn("COST_SHARE 编号规则取号失败，降级时间戳编号: {}", e.getMessage());
            return "CS" + System.currentTimeMillis();
        }
    }

    private ExpCostShare requireShare(Long id) {
        ExpCostShare share = shareMapper.selectById(id);
        if (share == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "费用分摊单不存在: " + id);
        }
        return share;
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

    private void fillShareInfo(List<ExpCostShare> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> billIds = rows.stream().map(ExpCostShare::getSourceBillId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> billNos = new HashMap<>();
        if (!billIds.isEmpty()) {
            for (ExpBill b : expBillMapper.selectBatchIds(billIds)) {
                billNos.put(b.getId(), b.getBillNo());
            }
        }
        for (ExpCostShare r : rows) {
            if (r.getSourceBillId() != null) {
                r.setSourceBillNo(billNos.get(r.getSourceBillId()));
            }
        }
    }

    private void enrichLines(List<ExpCostShareLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        Set<Long> companyIds = lines.stream().map(ExpCostShareLine::getCompanyId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = new HashMap<>();
        if (!companyIds.isEmpty()) {
            for (SysCompany c : sysCompanyMapper.selectBatchIds(companyIds)) {
                names.put(c.getId(), c.getCompanyName());
            }
        }
        Set<Long> claimIds = lines.stream().map(ExpCostShareLine::getClaimBillId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> claimNos = new HashMap<>();
        if (!claimIds.isEmpty()) {
            for (ExpBill b : expBillMapper.selectBatchIds(claimIds)) {
                claimNos.put(b.getId(), b.getBillNo());
            }
        }
        for (ExpCostShareLine l : lines) {
            l.setCompanyName(names.get(l.getCompanyId()));
            if (l.getClaimBillId() != null) {
                l.setClaimBillNo(claimNos.get(l.getClaimBillId()));
            }
        }
    }
}
