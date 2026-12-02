package com.fssc.invoice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.framework.org.OrgGuard;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.invoice.entity.InvBillInvoice;
import com.fssc.invoice.entity.InvChangeRequest;
import com.fssc.invoice.entity.InvInvoice;
import com.fssc.invoice.mapper.InvBillInvoiceMapper;
import com.fssc.invoice.mapper.InvChangeRequestMapper;
import com.fssc.invoice.mapper.InvInvoiceMapper;
import com.fssc.system.service.NumberRuleService;
import com.fssc.workflow.service.WfEngineFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 发票变更申请（INV_CHANGE）：进项补录票金额更正由「直接改额」收口为「申请→审批→生效」。
 *
 * <p>生效只有一条腿：审批通过收尾（{@code InvChangeBizAction}）→ {@link #applyApproved}
 * → {@code InvoiceService.applyCorrectEntry}。本服务不提供任何绕过审批直接改值的入口；
 * 原 {@code /invoice/correct} 端点改为转建变更申请（见 InvoiceController）。</p>
 *
 * <p>提交/生效两处都跑发票守卫（进项方向、未入池流转、未被勾稽引用）：审批期间发票被
 * 单据占用时生效必须失败冒泡，不能把已占用票的金额悄悄改掉。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FsscDataSource("invoice")
public class InvChangeRequestService {

    private final InvChangeRequestMapper changeMapper;
    private final InvInvoiceMapper invInvoiceMapper;
    private final InvBillInvoiceMapper invBillInvoiceMapper;
    private final InvoiceService invoiceService;
    private final WfEngineFacade wfEngineFacade;
    private final NumberRuleService numberRuleService;
    private final OrgGuard orgGuard;

    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    public PageResult<InvChangeRequest> page(long pageNum, long pageSize, String keyword, String status, String invoiceNo) {
        LambdaQueryWrapper<InvChangeRequest> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(InvChangeRequest::getStatus, status.trim().toUpperCase());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(InvChangeRequest::getChangeNo, keyword)
                    .or().like(InvChangeRequest::getReason, keyword));
        }
        if (invoiceNo != null && !invoiceNo.isBlank()) {
            qw.apply("exists (select 1 from inv_invoice i where i.id = inv_change_request.invoice_id "
                    + "and i.invoice_no like concat('%', {0}, '%'))", invoiceNo.trim());
        }
        Long scopeC = orgGuard.enforceCompany();
        if (scopeC != null) {
            qw.eq(InvChangeRequest::getCompanyId, scopeC);
        }
        qw.orderByDesc(InvChangeRequest::getId);
        Page<InvChangeRequest> p = changeMapper.selectPage(Page.of(pageNum, pageSize), qw);
        fillInvoiceInfo(p.getRecords());
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    /** 详情：变更单＋发票现值（审批人/申请人核对原值快照与当前台账是否一致） */
    public Map<String, Object> detail(Long id) {
        InvChangeRequest req = requireChange(id);
        InvInvoice inv = invInvoiceMapper.selectById(req.getInvoiceId());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("change", req);
        r.put("invoice", inv);
        return r;
    }

    /** 新建变更申请（DRAFT）：快照原值，校验新值与事由 */
    @Transactional(rollbackFor = Exception.class)
    public Long create(Long invoiceId, BigDecimal newNet, BigDecimal newTax, BigDecimal newAmount, String reason) {
        InvInvoice inv = requireInvoice(invoiceId);
        assertChangeable(inv, null);
        assertAmounts(newNet, newTax, newAmount);
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "变更事由必填");
        }
        InvChangeRequest req = new InvChangeRequest();
        req.setTenantId(TenantContext.getTenantId());
        req.setChangeNo(nextChangeNo());
        req.setInvoiceId(invoiceId);
        snapshot(req, inv);
        req.setNewNetAmount(newNet);
        req.setNewTaxAmount(newTax);
        req.setNewAmount(newAmount);
        req.setReason(reason.trim());
        req.setStatus("DRAFT");
        req.setCompanyId(inv.getCompanyId());
        LoginUser lu = UserContext.get();
        req.setApplyUserId(lu == null ? null : lu.getUserId());
        changeMapper.insert(req);
        return req.getId();
    }

    /** 修改草稿/被驳回单的新值与事由（原值快照在提交时按台账现值重取） */
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, BigDecimal newNet, BigDecimal newTax, BigDecimal newAmount, String reason) {
        InvChangeRequest req = requireChange(id);
        if (!"DRAFT".equals(req.getStatus()) && !"REJECTED".equals(req.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的变更单可修改，当前: " + req.getStatus());
        }
        assertAmounts(newNet, newTax, newAmount);
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "变更事由必填");
        }
        InvChangeRequest upd = new InvChangeRequest();
        upd.setId(id);
        upd.setNewNetAmount(newNet);
        upd.setNewTaxAmount(newTax);
        upd.setNewAmount(newAmount);
        upd.setReason(reason.trim());
        changeMapper.updateById(upd);
    }

    /** 一步式申请入口：建单并立即提交审批（前端「提交申请」与旧 /correct 转审批共用） */
    @Transactional(rollbackFor = Exception.class)
    public Long apply(Long invoiceId, BigDecimal newNet, BigDecimal newTax, BigDecimal newAmount, String reason) {
        Long id = create(invoiceId, newNet, newTax, newAmount, reason);
        submit(id);
        return id;
    }

    /** 提交审批：DRAFT/REJECTED → APPROVING，发起 INV_CHANGE 流程 */
    @Transactional(rollbackFor = Exception.class)
    public void submit(Long id) {
        InvChangeRequest req = requireChange(id);
        if (!"DRAFT".equals(req.getStatus()) && !"REJECTED".equals(req.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的变更单可提交，当前: " + req.getStatus());
        }
        InvInvoice inv = requireInvoice(req.getInvoiceId());
        assertChangeable(inv, id);
        assertAmounts(req.getNewNetAmount(), req.getNewTaxAmount(), req.getNewAmount());
        InvChangeRequest upd = new InvChangeRequest();
        upd.setId(id);
        // 原值快照按提交时点台账现值重取：驳回期间台账若被其它正规口改动，审批人看到的原值不能是旧快照
        snapshot(upd, inv);
        upd.setStatus("APPROVING");
        upd.setApplyTime(LocalDateTime.now());
        LoginUser lu = UserContext.get();
        if (upd.getApplyUserId() == null && lu != null) {
            upd.setApplyUserId(lu.getUserId());
        }
        changeMapper.updateById(upd);
        Long userId = lu == null ? null : lu.getUserId();
        try {
            // 节点「财务经理」是 COMPANY 域角色，缺 companyId 变量时引擎无法在本公司内取人，
            // 第二节直接办不下去（提示「本单据未挂公司维度」）。发起时随流程变量带上单据公司。
            Map<String, Object> extraVars = new HashMap<>();
            extraVars.put("companyId", req.getCompanyId());
            String instId = wfEngineFacade.start("INV_CHANGE", id, userId,
                    "发票变更审批-" + req.getChangeNo(), req.getNewAmount(), null, extraVars);
            if (instId != null) {
                InvChangeRequest link = new InvChangeRequest();
                link.setId(id);
                link.setProcInstId(instId);
                changeMapper.updateById(link);
            }
        } catch (Exception ex) {
            // 事务回滚已恢复原状态；这里只把发起失败转成可读业务异常冒泡，不留无流程的在途单
            log.error("变更单 {} 发起 INV_CHANGE 审批流失败: {}", req.getChangeNo(), ex.getMessage(), ex);
            throw new BizException(ErrorCode.PARAM_INVALID, "发起发票变更审批失败: " + ex.getMessage());
        }
        log.info("发票变更单 {} 已提交审批（{} → APPROVING）", req.getChangeNo(), req.getStatus());
    }

    /** 撤回审批中的变更单：流程撤回 + 回草稿 */
    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long id) {
        InvChangeRequest req = requireChange(id);
        if (!"APPROVING".equals(req.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅审批中的变更单可撤回，当前: " + req.getStatus());
        }
        Long userId = UserContext.get() == null ? null : UserContext.get().getUserId();
        if (req.getProcInstId() != null && !req.getProcInstId().isBlank()) {
            boolean ok = wfEngineFacade.withdraw(req.getProcInstId(), userId);
            if (!ok) {
                throw new BizException(ErrorCode.PARAM_INVALID, "流程撤回失败（可能已有节点办理），请到流程中心处理");
            }
        }
        InvChangeRequest upd = new InvChangeRequest();
        upd.setId(id);
        upd.setStatus("DRAFT");
        changeMapper.updateById(upd);
        log.info("发票变更单 {} 已撤回（APPROVING → DRAFT）", req.getChangeNo());
    }

    /**
     * 审批通过生效（唯一改值腿，由 InvChangeBizAction 调用）：
     * 复核发票守卫 → 调 {@code InvoiceService.applyCorrectEntry} 改值留痕 → APPROVED。
     * 守卫失败抛 BizException 冒泡（审批办结失败可见），绝不静默跳过改值把单置成已生效。
     */
    @Transactional(rollbackFor = Exception.class)
    public void applyApproved(Long id) {
        InvChangeRequest req = requireChange(id);
        if ("APPROVED".equals(req.getStatus())) {
            return; // 幂等：事件重放不二次改值
        }
        if (!"APPROVING".equals(req.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "变更单 " + req.getChangeNo() + " 非审批中状态，不能生效: " + req.getStatus());
        }
        InvInvoice inv = requireInvoice(req.getInvoiceId());
        assertChangeable(inv, id);
        invoiceService.applyCorrectEntry(req.getInvoiceId(), req.getNewNetAmount(), req.getNewTaxAmount(),
                req.getNewAmount(), "变更单 " + req.getChangeNo() + " 审批通过生效；事由：" + req.getReason());
        InvChangeRequest upd = new InvChangeRequest();
        upd.setId(id);
        upd.setStatus("APPROVED");
        upd.setEffectTime(LocalDateTime.now());
        changeMapper.updateById(upd);
        log.info("发票变更单 {} 审批通过，发票 {} 金额已生效为 不含税 {}/税额 {}/价税 {}",
                req.getChangeNo(), inv.getInvoiceNo(), req.getNewNetAmount(), req.getNewTaxAmount(), req.getNewAmount());
    }

    /** 审批驳回：APPROVING → REJECTED（可改后重提） */
    @Transactional(rollbackFor = Exception.class)
    public void markRejected(Long id) {
        InvChangeRequest req = requireChange(id);
        if (!"APPROVING".equals(req.getStatus())) {
            return;
        }
        InvChangeRequest upd = new InvChangeRequest();
        upd.setId(id);
        upd.setStatus("REJECTED");
        changeMapper.updateById(upd);
        log.info("发票变更单 {} 审批驳回（APPROVING → REJECTED）", req.getChangeNo());
    }

    /** 申请人撤回的流程收尾：APPROVING → DRAFT（withdraw 入口已回退时此处幂等跳过） */
    @Transactional(rollbackFor = Exception.class)
    public void markWithdrawn(Long id) {
        InvChangeRequest req = requireChange(id);
        if (!"APPROVING".equals(req.getStatus())) {
            return;
        }
        InvChangeRequest upd = new InvChangeRequest();
        upd.setId(id);
        upd.setStatus("DRAFT");
        changeMapper.updateById(upd);
    }

    // ------------------------------------------------------------------
    // 守卫与工具
    // ------------------------------------------------------------------

    /** 与 correctEntry 同一套可更正判定：进项方向、NORMAL/VOID、未被勾稽引用；另拦同票在途变更单 */
    private void assertChangeable(InvInvoice inv, Long selfId) {
        if (!"INPUT".equals(inv.getDirection())) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "仅进项补录票可申请金额变更，当前方向: " + inv.getDirection() + "（销项请走红冲或作废正规口）");
        }
        String status = inv.getStatus() == null ? "" : inv.getStatus();
        if (!"NORMAL".equals(status) && !"VOID".equals(status)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅未入池流转的进项票可申请变更，当前状态: " + status);
        }
        Long bound = invBillInvoiceMapper.selectCount(new LambdaQueryWrapper<InvBillInvoice>()
                .eq(InvBillInvoice::getInvoiceId, inv.getId()));
        if (bound != null && bound > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "发票 " + inv.getInvoiceNo() + " 已被 " + bound + " 条单据勾稽引用，请先解除关联再申请变更");
        }
        LambdaQueryWrapper<InvChangeRequest> inflight = new LambdaQueryWrapper<InvChangeRequest>()
                .eq(InvChangeRequest::getInvoiceId, inv.getId())
                .in(InvChangeRequest::getStatus, "DRAFT", "APPROVING");
        if (selfId != null) {
            inflight.ne(InvChangeRequest::getId, selfId);
        }
        Long dup = changeMapper.selectCount(inflight);
        if (dup != null && dup > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "发票 " + inv.getInvoiceNo() + " 已有在途变更申请，请先处理后再提");
        }
    }

    private void assertAmounts(BigDecimal net, BigDecimal tax, BigDecimal amount) {
        if (net == null || tax == null || amount == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "不含税、税额、价税合计三项均必填");
        }
        if (net.signum() < 0 || tax.signum() < 0 || amount.signum() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "金额不能为负且价税合计必须大于 0");
        }
        if (net.add(tax).subtract(amount).abs().compareTo(TOLERANCE) > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "价税不符：价税合计 " + amount + " ≠ 不含税 " + net + " + 税额 " + tax);
        }
    }

    private void snapshot(InvChangeRequest req, InvInvoice inv) {
        req.setOrigNetAmount(inv.getNetAmount());
        req.setOrigTaxAmount(inv.getTaxAmount());
        req.setOrigAmount(inv.getAmount());
    }

    private InvChangeRequest requireChange(Long id) {
        InvChangeRequest req = changeMapper.selectById(id);
        if (req == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "变更申请不存在: " + id);
        }
        return req;
    }

    private InvInvoice requireInvoice(Long invoiceId) {
        if (invoiceId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择发票");
        }
        InvInvoice inv = invInvoiceMapper.selectById(invoiceId);
        if (inv == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "发票不存在: " + invoiceId);
        }
        return inv;
    }

    private String nextChangeNo() {
        try {
            return numberRuleService.next("INV_CHANGE");
        } catch (Exception e) {
            return "IC" + System.currentTimeMillis();
        }
    }

    private void fillInvoiceInfo(List<InvChangeRequest> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> ids = rows.stream().map(InvChangeRequest::getInvoiceId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, InvInvoice> invMap = new HashMap<>();
        for (InvInvoice inv : invInvoiceMapper.selectBatchIds(ids)) {
            invMap.put(inv.getId(), inv);
        }
        for (InvChangeRequest r : rows) {
            InvInvoice inv = invMap.get(r.getInvoiceId());
            if (inv != null) {
                r.setInvoiceNo(inv.getInvoiceNo());
                r.setSellerName(inv.getSellerName());
            }
        }
    }
}