package com.fssc.glex.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.org.OrgGuard;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.glex.entity.GlInterApply;
import com.fssc.glex.entity.GlInterOffset;
import com.fssc.glex.mapper.GlInterApplyMapper;
import com.fssc.glex.mapper.GlInterOffsetMapper;
import com.fssc.system.entity.SysCompany;
import com.fssc.system.mapper.SysCompanyMapper;
import com.fssc.system.service.NumberRuleService;
import com.fssc.workflow.service.WfEngineFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
 * 内部往来申请（gl_inter_apply）：发起方挂账申请 → 内部审批 → 对方确认 → 期末抵消引用。
 *
 * <p>与 {@link GlInterOffsetService#generateOffset} 的关系：本期一旦存在申请单，抵消金额
 * 只取「双方已确认」的申请（见该方法内的申请驱动分支）；没有申请单的期间仍按余额自适应，
 * 存量行为不变。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GlInterApplyService {

    private final GlInterApplyMapper applyMapper;
    private final GlInterOffsetMapper offsetMapper;
    private final SysCompanyMapper companyMapper;
    private final NumberRuleService numberRuleService;
    private final WfEngineFacade wfEngineFacade;
    private final OrgGuard orgGuard;

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public PageResult<GlInterApply> page(long pageNum, long pageSize, String period, String status, String keyword) {
        LambdaQueryWrapper<GlInterApply> qw = new LambdaQueryWrapper<>();
        if (period != null && !period.isBlank()) {
            qw.eq(GlInterApply::getPeriod, period.trim());
        }
        if (status != null && !status.isBlank()) {
            qw.eq(GlInterApply::getStatus, status.trim().toUpperCase());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(GlInterApply::getApplyNo, keyword)
                    .or().like(GlInterApply::getReason, keyword));
        }
        Long scopeC = orgGuard.enforceCompany();
        if (scopeC != null) {
            // 内部往来是双方的事：本方作为发起方或对方都应可见
            qw.and(w -> w.eq(GlInterApply::getFromCompanyId, scopeC)
                    .or().eq(GlInterApply::getToCompanyId, scopeC));
        }
        qw.orderByDesc(GlInterApply::getId);
        Page<GlInterApply> p = applyMapper.selectPage(Page.of(pageNum, pageSize), qw);
        fillCompanyNames(p.getRecords());
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    public GlInterApply detail(Long id) {
        GlInterApply a = requireApply(id);
        fillCompanyNames(List.of(a));
        return a;
    }

    /**
     * 双方台账对账视图：按「发起方→对方」汇总已确认金额与已生成抵消额，
     * 供双方核对本期往来是否勾平（差额非 0 的行需要人工说明）。
     */
    public List<Map<String, Object>> recon(String period) {
        if (period == null || period.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "会计期间不能为空");
        }
        List<GlInterApply> applies = applyMapper.selectList(new LambdaQueryWrapper<GlInterApply>()
                .eq(GlInterApply::getPeriod, period.trim())
                .in(GlInterApply::getStatus, "CONFIRMING", "CONFIRMED"));
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (GlInterApply a : applies) {
            String key = a.getFromCompanyId() + "->" + a.getToCompanyId();
            Map<String, Object> row = grouped.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("fromCompanyId", a.getFromCompanyId());
                m.put("toCompanyId", a.getToCompanyId());
                m.put("confirmedAmount", BigDecimal.ZERO);
                m.put("pendingAmount", BigDecimal.ZERO);
                m.put("appliedCount", 0);
                return m;
            });
            BigDecimal amt = a.getAmount() == null ? BigDecimal.ZERO : a.getAmount();
            if ("CONFIRMED".equals(a.getStatus())) {
                row.put("confirmedAmount", ((BigDecimal) row.get("confirmedAmount")).add(amt));
            } else {
                row.put("pendingAmount", ((BigDecimal) row.get("pendingAmount")).add(amt));
            }
            row.put("appliedCount", ((Integer) row.get("appliedCount")) + 1);
        }
        List<Map<String, Object>> rows = new ArrayList<>(grouped.values());
        Map<Long, String> names = companyNames(rows.stream()
                .flatMap(r -> java.util.stream.Stream.of((Long) r.get("fromCompanyId"), (Long) r.get("toCompanyId")))
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        for (Map<String, Object> r : rows) {
            r.put("fromCompanyName", names.get((Long) r.get("fromCompanyId")));
            r.put("toCompanyName", names.get((Long) r.get("toCompanyId")));
        }
        return rows;
    }

    // ------------------------------------------------------------------
    // 制单 / 提交 / 撤回 / 作废
    // ------------------------------------------------------------------

    @Transactional(rollbackFor = Exception.class)
    public Long create(GlInterApply apply) {
        assertHeader(apply);
        LoginUser lu = UserContext.get();
        apply.setId(null);
        apply.setTenantId(TenantContext.getTenantId());
        apply.setApplyNo(nextNo());
        apply.setStatus("DRAFT");
        apply.setApplyUserId(lu == null ? null : lu.getUserId());
        apply.setApplyUserName(displayName(lu));
        applyMapper.insert(apply);
        log.info("内部往来申请 {} 已建（{}→{}，{}）", apply.getApplyNo(),
                apply.getFromCompanyId(), apply.getToCompanyId(), apply.getAmount());
        return apply.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(GlInterApply apply) {
        if (apply == null || apply.getId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "申请单ID必填");
        }
        GlInterApply exist = requireApply(apply.getId());
        if (!"DRAFT".equals(exist.getStatus()) && !"REJECTED".equals(exist.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的申请可修改，当前: " + exist.getStatus());
        }
        assertHeader(apply);
        GlInterApply upd = new GlInterApply();
        upd.setId(apply.getId());
        upd.setPeriod(apply.getPeriod());
        upd.setFromCompanyId(apply.getFromCompanyId());
        upd.setToCompanyId(apply.getToCompanyId());
        upd.setAmount(apply.getAmount());
        upd.setReason(apply.getReason());
        applyMapper.updateById(upd);
    }

    @Transactional(rollbackFor = Exception.class)
    public void submit(Long id) {
        GlInterApply a = requireApply(id);
        if (!"DRAFT".equals(a.getStatus()) && !"REJECTED".equals(a.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的申请可提交，当前: " + a.getStatus());
        }
        assertHeader(a);
        GlInterApply upd = new GlInterApply();
        upd.setId(id);
        upd.setStatus("APPROVING");
        upd.setApplyTime(LocalDateTime.now());
        LoginUser lu = UserContext.get();
        if (upd.getApplyUserId() == null && lu != null) {
            upd.setApplyUserId(lu.getUserId());
        }
        applyMapper.updateById(upd);
        Long userId = lu == null ? null : lu.getUserId();
        try {
            // COMPANY 域节点（财务经理）按流程变量 companyId 在本公司取人；缺失时第二节办不下去
            Map<String, Object> extraVars = new LinkedHashMap<>();
            extraVars.put("companyId", a.getFromCompanyId());
            String instId = wfEngineFacade.start("GL_INTER_APPLY", id, userId,
                    "内部往来申请-" + a.getApplyNo(), a.getAmount(), null, extraVars);
            if (instId != null) {
                GlInterApply link = new GlInterApply();
                link.setId(id);
                link.setProcInstId(instId);
                applyMapper.updateById(link);
            }
        } catch (Exception ex) {
            log.error("内部往来申请 {} 发起审批失败: {}", a.getApplyNo(), ex.getMessage(), ex);
            throw new BizException(ErrorCode.PARAM_INVALID, "发起内部往来申请审批失败: " + ex.getMessage());
        }
        log.info("内部往来申请 {} 已提交审批（{} → APPROVING）", a.getApplyNo(), a.getStatus());
    }

    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long id) {
        GlInterApply a = requireApply(id);
        if (!"APPROVING".equals(a.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅审批中的申请可撤回，当前: " + a.getStatus());
        }
        Long userId = UserContext.get() == null ? null : UserContext.get().getUserId();
        if (a.getProcInstId() != null && !a.getProcInstId().isBlank()) {
            boolean ok = wfEngineFacade.withdraw(a.getProcInstId(), userId);
            if (!ok) {
                throw new BizException(ErrorCode.PARAM_INVALID, "流程撤回失败（可能已有节点办理），请到流程中心处理");
            }
        }
        GlInterApply upd = new GlInterApply();
        upd.setId(id);
        upd.setStatus("DRAFT");
        applyMapper.updateById(upd);
    }

    @Transactional(rollbackFor = Exception.class)
    public void voidApply(Long id) {
        GlInterApply a = requireApply(id);
        if (!"DRAFT".equals(a.getStatus()) && !"REJECTED".equals(a.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的申请可作废，当前: " + a.getStatus());
        }
        GlInterApply upd = new GlInterApply();
        upd.setId(id);
        upd.setStatus("VOID");
        applyMapper.updateById(upd);
    }

    // ------------------------------------------------------------------
    // 审批收尾 / 对方确认
    // ------------------------------------------------------------------

    /** 内部审批收尾（GlBizAction 调用）：通过 → 待对方确认；驳回 → REJECTED；撤回 → DRAFT */
    @Transactional(rollbackFor = Exception.class)
    public void handleApproval(Long id, boolean approved, boolean withdrawn, String comment) {
        GlInterApply a = applyMapper.selectById(id);
        if (a == null) {
            return;
        }
        String target;
        if (approved) {
            target = "CONFIRMING";
        } else if (withdrawn) {
            target = "DRAFT";
        } else {
            target = "REJECTED";
        }
        if (target.equals(a.getStatus())) {
            return;
        }
        GlInterApply upd = new GlInterApply();
        upd.setId(id);
        upd.setStatus(target);
        if ("REJECTED".equals(target) && comment != null && !comment.isBlank()) {
            upd.setAuditRemark(comment.length() > 500 ? comment.substring(0, 500) : comment);
        }
        applyMapper.updateById(upd);
        log.info("内部往来申请 {} 内部审批收尾：{} → {}", a.getApplyNo(), a.getStatus(), target);
    }

    /**
     * 对方确认：只允许「对方公司」的人操作（或集团数据范围账号）。
     * 确认后该笔进入期末抵消候选；确认前的任何状态都不参与抵消。
     */
    @Transactional(rollbackFor = Exception.class)
    public void confirm(Long id, String remark) {
        GlInterApply a = requireApply(id);
        if (!"CONFIRMING".equals(a.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅「待对方确认」的申请可确认，当前: " + a.getStatus());
        }
        LoginUser u = UserContext.getRequired();
        boolean sameCompany = u.getCompanyId() != null && u.getCompanyId().equals(a.getToCompanyId());
        boolean groupScope = u.getDataScope() != null && u.getDataScope() == 1;
        if (!sameCompany && !groupScope) {
            throw new BizException(ErrorCode.FORBIDDEN,
                    "仅对方公司（" + a.getToCompanyId() + "）的人员可确认本笔往来");
        }
        if (a.getApplyUserId() != null && a.getApplyUserId().equals(u.getUserId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "发起人不能确认自己发起的内部往来");
        }
        GlInterApply upd = new GlInterApply();
        upd.setId(id);
        upd.setStatus("CONFIRMED");
        upd.setConfirmUserId(u.getUserId());
        upd.setConfirmUserName(displayName(u));
        upd.setConfirmTime(LocalDateTime.now());
        if (remark != null && !remark.isBlank()) {
            upd.setConfirmRemark(remark.length() > 500 ? remark.substring(0, 500) : remark);
        }
        applyMapper.updateById(upd);
        log.info("内部往来申请 {} 已由 {} 确认（金额 {}）", a.getApplyNo(), u.getUserId(), a.getAmount());
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private void assertHeader(GlInterApply a) {
        if (a.getPeriod() == null || !a.getPeriod().trim().matches("\\d{6}")) {
            throw new BizException(ErrorCode.PARAM_INVALID, "会计期间格式须为 yyyyMM");
        }
        a.setPeriod(a.getPeriod().trim());
        if (a.getFromCompanyId() == null || a.getToCompanyId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "发起方与对方公司均必填");
        }
        GlInterOffsetService.assertDistinctCompanies(a.getFromCompanyId(), a.getToCompanyId());
        if (a.getAmount() == null || a.getAmount().signum() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "往来金额必须大于 0");
        }
        if (a.getReason() == null || a.getReason().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "挂账事由必填");
        }
        orgGuard.assertCompanyAllowed(a.getFromCompanyId());
    }

    private GlInterApply requireApply(Long id) {
        GlInterApply a = applyMapper.selectById(id);
        if (a == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "内部往来申请不存在: " + id);
        }
        return a;
    }

    private String nextNo() {
        try {
            return numberRuleService.next("GL_INTER_APPLY");
        } catch (Exception e) {
            log.warn("GL_INTER_APPLY 编号规则取号失败，降级时间戳编号: {}", e.getMessage());
            return "IA" + System.currentTimeMillis();
        }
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

    private void fillCompanyNames(List<GlInterApply> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> ids = rows.stream()
                .flatMap(r -> java.util.stream.Stream.of(r.getFromCompanyId(), r.getToCompanyId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = companyNames(ids);
        for (GlInterApply r : rows) {
            r.setFromCompanyName(names.get(r.getFromCompanyId()));
            r.setToCompanyName(names.get(r.getToCompanyId()));
        }
    }

    private Map<Long, String> companyNames(Set<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        if (ids == null || ids.isEmpty()) {
            return names;
        }
        for (SysCompany c : companyMapper.selectBatchIds(ids)) {
            names.put(c.getId(), c.getCompanyName());
        }
        return names;
    }

    /** 已生成抵消的申请（对账视图补充信息用） */
    public List<GlInterOffset> offsetsOf(Long applyId) {
        return offsetMapper.selectList(new LambdaQueryWrapper<GlInterOffset>()
                .eq(GlInterOffset::getSourceApplyId, applyId));
    }
}
