package com.fssc.invoice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.framework.org.OrgGuard;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.invoice.entity.InvHandover;
import com.fssc.invoice.entity.InvHandoverLine;
import com.fssc.invoice.entity.InvInvoice;
import com.fssc.invoice.mapper.InvHandoverLineMapper;
import com.fssc.invoice.mapper.InvHandoverMapper;
import com.fssc.invoice.mapper.InvInvoiceMapper;
import com.fssc.system.entity.SysDept;
import com.fssc.system.entity.SysUser;
import com.fssc.system.mapper.SysDeptMapper;
import com.fssc.system.mapper.SysUserMapper;
import com.fssc.system.service.NumberRuleService;
import com.fssc.workflow.service.WfEngineFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 发票交接单（INV_HANDOVER）：制单→审批→接收确认→纸质票保管台账更新。
 *
 * <p>保管联动只动最小字段：接收确认后对清单内 medium=PAPER 的发票写 custodian_id（经手人）
 * 并追加【交接】保管备注（remark 还承载作废/红冲/更正留痕，只能追加不能覆盖）；
 * 数电票无实物保管概念，跳过台账更新但仍在清单内计数。</p>
 *
 * <p>接收确认是接收方专属操作（当前登录人必须等于单上接收方），审批通过不等于交接完成——
 * 「审批腿」与「确认腿」分开，确认断开时单据停在待接收，保管状态不转移。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FsscDataSource("invoice")
public class InvHandoverService {

    private final InvHandoverMapper handoverMapper;
    private final InvHandoverLineMapper lineMapper;
    private final InvInvoiceMapper invInvoiceMapper;
    private final SysUserMapper sysUserMapper;
    private final SysDeptMapper sysDeptMapper;
    private final WfEngineFacade wfEngineFacade;
    private final NumberRuleService numberRuleService;
    private final OrgGuard orgGuard;

    public PageResult<InvHandover> page(long pageNum, long pageSize, String keyword, String status) {
        LambdaQueryWrapper<InvHandover> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(InvHandover::getStatus, status.trim().toUpperCase());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.like(InvHandover::getHandoverNo, keyword);
        }
        Long scopeC = orgGuard.enforceCompany();
        if (scopeC != null) {
            qw.eq(InvHandover::getCompanyId, scopeC);
        }
        qw.orderByDesc(InvHandover::getId);
        Page<InvHandover> p = handoverMapper.selectPage(Page.of(pageNum, pageSize), qw);
        fillDisplay(p.getRecords());
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    /** 详情：单头＋明细（带发票号码/销方/金额/介质） */
    public Map<String, Object> detail(Long id) {
        InvHandover h = requireHandover(id);
        fillDisplay(List.of(h));
        List<InvHandoverLine> lines = lineMapper.selectList(new LambdaQueryWrapper<InvHandoverLine>()
                .eq(InvHandoverLine::getHandoverId, id).orderByAsc(InvHandoverLine::getId));
        fillInvoiceInfo(lines);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("handover", h);
        r.put("lines", lines);
        return r;
    }

    /** 制单（DRAFT）：移交方＝当前登录人，接收方自选；清单限纸质票，同票不得有在途交接 */
    @Transactional(rollbackFor = Exception.class)
    public Long create(Long toUserId, String remark, List<InvHandoverLine> lines) {
        LoginUser lu = UserContext.get();
        if (lu == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请先登录");
        }
        if (toUserId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择接收方");
        }
        if (Objects.equals(toUserId, lu.getUserId())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "接收方不能与移交方相同");
        }
        SysUser toUser = sysUserMapper.selectById(toUserId);
        if (toUser == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "接收方用户不存在: " + toUserId);
        }
        if (lines == null || lines.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "交接清单不能为空");
        }
        Set<Long> seen = new HashSet<>();
        for (InvHandoverLine l : lines) {
            if (l.getInvoiceId() == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "清单行缺少发票");
            }
            if (!seen.add(l.getInvoiceId())) {
                throw new BizException(ErrorCode.PARAM_INVALID, "同一发票在清单中重复");
            }
            int copies = l.getCopies() == null ? 1 : l.getCopies();
            if (copies < 1 || copies > 999) {
                throw new BizException(ErrorCode.PARAM_INVALID, "份数须在 1~999 之间");
            }
            l.setCopies(copies);
        }
        Map<Long, InvInvoice> invMap = loadInvoices(seen);
        for (InvInvoice inv : invMap.values()) {
            if (!"PAPER".equals(inv.getMedium())) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "发票 " + inv.getInvoiceNo() + " 非纸质票（介质 " + inv.getMedium() + "），实物交接仅限纸质票；数电票请先在实物台账登记介质");
            }
        }
        assertNoInflight(seen, null);

        InvHandover h = new InvHandover();
        h.setTenantId(TenantContext.getTenantId());
        h.setHandoverNo(nextHandoverNo());
        h.setFromUserId(lu.getUserId());
        h.setFromDeptId(lu.getDeptId());
        h.setToUserId(toUserId);
        h.setToDeptId(toUser.getDeptId());
        h.setHandoverDate(LocalDate.now());
        h.setStatus("DRAFT");
        h.setRemark(remark);
        h.setCompanyId(lu.getCompanyId());
        handoverMapper.insert(h);
        for (InvHandoverLine l : lines) {
            InvHandoverLine row = new InvHandoverLine();
            row.setTenantId(h.getTenantId());
            row.setHandoverId(h.getId());
            row.setInvoiceId(l.getInvoiceId());
            row.setCopies(l.getCopies());
            row.setRemark(l.getRemark());
            lineMapper.insert(row);
        }
        return h.getId();
    }

    /** 提交审批：DRAFT/REJECTED → APPROVING，发起 INV_HANDOVER 流程 */
    @Transactional(rollbackFor = Exception.class)
    public void submit(Long id) {
        InvHandover h = requireHandover(id);
        if (!"DRAFT".equals(h.getStatus()) && !"REJECTED".equals(h.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅草稿或已驳回的交接单可提交，当前: " + h.getStatus());
        }
        List<InvHandoverLine> lines = lineMapper.selectList(new LambdaQueryWrapper<InvHandoverLine>()
                .eq(InvHandoverLine::getHandoverId, id));
        if (lines.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "交接单无清单明细，不可提交");
        }
        Set<Long> ids = lines.stream().map(InvHandoverLine::getInvoiceId).collect(Collectors.toSet());
        Map<Long, InvInvoice> invMap = loadInvoices(ids);
        for (InvInvoice inv : invMap.values()) {
            if (!"PAPER".equals(inv.getMedium())) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "发票 " + inv.getInvoiceNo() + " 介质已变更为非纸质，请调整清单后再提交");
            }
        }
        assertNoInflight(ids, id);
        InvHandover upd = new InvHandover();
        upd.setId(id);
        upd.setStatus("APPROVING");
        handoverMapper.updateById(upd);
        Long userId = UserContext.get() == null ? null : UserContext.get().getUserId();
        try {
            // COMPANY 域节点（财务经理）取人依赖流程变量 companyId，缺失会让第二节无法解析办理人
            Map<String, Object> extraVars = new HashMap<>();
            extraVars.put("companyId", h.getCompanyId());
            String instId = wfEngineFacade.start("INV_HANDOVER", id, userId,
                    "发票交接审批-" + h.getHandoverNo(), null, null, extraVars);
            if (instId != null) {
                InvHandover link = new InvHandover();
                link.setId(id);
                link.setProcInstId(instId);
                handoverMapper.updateById(link);
            }
        } catch (Exception ex) {
            log.error("交接单 {} 发起 INV_HANDOVER 审批流失败: {}", h.getHandoverNo(), ex.getMessage(), ex);
            throw new BizException(ErrorCode.PARAM_INVALID, "发起发票交接审批失败: " + ex.getMessage());
        }
        log.info("发票交接单 {} 已提交审批（{} → APPROVING）", h.getHandoverNo(), h.getStatus());
    }

    /** 撤回审批中的交接单 */
    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long id) {
        InvHandover h = requireHandover(id);
        if (!"APPROVING".equals(h.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅审批中的交接单可撤回，当前: " + h.getStatus());
        }
        Long userId = UserContext.get() == null ? null : UserContext.get().getUserId();
        if (h.getProcInstId() != null && !h.getProcInstId().isBlank()) {
            boolean ok = wfEngineFacade.withdraw(h.getProcInstId(), userId);
            if (!ok) {
                throw new BizException(ErrorCode.PARAM_INVALID, "流程撤回失败（可能已有节点办理），请到流程中心处理");
            }
        }
        InvHandover upd = new InvHandover();
        upd.setId(id);
        upd.setStatus("DRAFT");
        handoverMapper.updateById(upd);
        log.info("发票交接单 {} 已撤回（APPROVING → DRAFT）", h.getHandoverNo());
    }

    /**
     * 接收确认（接收方专属）：APPROVED → RECEIVED，并对清单内纸质票更新保管台账
     * （custodian_id＝接收方；remark 追加【交接】留痕）。数电票跳过台账更新。
     */
    @Transactional(rollbackFor = Exception.class)
    public void confirm(Long id) {
        InvHandover h = requireHandover(id);
        if (!"APPROVED".equals(h.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅审批通过（待接收）的交接单可确认接收，当前: " + h.getStatus());
        }
        LoginUser lu = UserContext.get();
        Long uid = lu == null ? null : lu.getUserId();
        if (!Objects.equals(uid, h.getToUserId())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅接收方本人可确认接收本交接单");
        }
        List<InvHandoverLine> lines = lineMapper.selectList(new LambdaQueryWrapper<InvHandoverLine>()
                .eq(InvHandoverLine::getHandoverId, id));
        String toName = userName(h.getToUserId());
        int paper = 0;
        for (InvHandoverLine l : lines) {
            InvInvoice inv = invInvoiceMapper.selectById(l.getInvoiceId());
            if (inv == null || !"PAPER".equals(inv.getMedium())) {
                continue;
            }
            String addition = "【交接】交接单 " + h.getHandoverNo() + " 已接收，保管人：" + toName
                    + "（" + LocalDate.now() + "）";
            String merged = (inv.getRemark() == null || inv.getRemark().isBlank() ? "" : inv.getRemark() + "；") + addition;
            if (merged.length() > 500) {
                merged = merged.substring(merged.length() - 500);
            }
            invInvoiceMapper.update(null, new LambdaUpdateWrapper<InvInvoice>()
                    .set(InvInvoice::getCustodianId, h.getToUserId())
                    .set(InvInvoice::getRemark, merged)
                    .eq(InvInvoice::getId, inv.getId()));
            paper++;
        }
        InvHandover upd = new InvHandover();
        upd.setId(id);
        upd.setStatus("RECEIVED");
        upd.setConfirmTime(LocalDateTime.now());
        handoverMapper.updateById(upd);
        log.info("发票交接单 {} 已由 {} 确认接收（APPROVED → RECEIVED），纸质票保管台账更新 {} 张",
                h.getHandoverNo(), toName, paper);
    }

    /** 审批通过收尾：APPROVING → APPROVED（待接收），保管状态此时不转移 */
    @Transactional(rollbackFor = Exception.class)
    public void markApproved(Long id) {
        InvHandover h = requireHandover(id);
        if (!"APPROVING".equals(h.getStatus())) {
            return;
        }
        InvHandover upd = new InvHandover();
        upd.setId(id);
        upd.setStatus("APPROVED");
        handoverMapper.updateById(upd);
        log.info("发票交接单 {} 审批通过（APPROVING → APPROVED 待接收）", h.getHandoverNo());
    }

    @Transactional(rollbackFor = Exception.class)
    public void markRejected(Long id) {
        InvHandover h = requireHandover(id);
        if (!"APPROVING".equals(h.getStatus())) {
            return;
        }
        InvHandover upd = new InvHandover();
        upd.setId(id);
        upd.setStatus("REJECTED");
        handoverMapper.updateById(upd);
        log.info("发票交接单 {} 审批驳回（APPROVING → REJECTED）", h.getHandoverNo());
    }

    @Transactional(rollbackFor = Exception.class)
    public void markWithdrawn(Long id) {
        InvHandover h = requireHandover(id);
        if (!"APPROVING".equals(h.getStatus())) {
            return;
        }
        InvHandover upd = new InvHandover();
        upd.setId(id);
        upd.setStatus("DRAFT");
        handoverMapper.updateById(upd);
    }

    /** 交接汇总：期间（制单月份）×移交部门，份数＝Σ明细 copies；deptName 服务层补齐 */
    public List<Map<String, Object>> summary(String from, String to, Long deptId) {
        Long tenantId = TenantContext.getTenantId();
        Long scopeC = orgGuard.enforceCompany();
        List<Map<String, Object>> rows = handoverMapper.selectSummary(tenantId, from, to, deptId, scopeC);
        Set<Long> deptIds = rows.stream().map(r -> (Long) r.get("deptId"))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> deptNames = new HashMap<>();
        if (!deptIds.isEmpty()) {
            for (SysDept d : sysDeptMapper.selectBatchIds(deptIds)) {
                deptNames.put(d.getId(), d.getDeptName());
            }
        }
        for (Map<String, Object> r : rows) {
            Object did = r.get("deptId");
            r.put("deptName", did == null ? "未指定部门" : deptNames.getOrDefault((Long) did, "部门" + did));
        }
        return rows;
    }

    // ------------------------------------------------------------------
    // 守卫与工具
    // ------------------------------------------------------------------

    /** 同票在途交接拦截：DRAFT/APPROVING/APPROVED（待接收）都算在途，防止一票两交 */
    private void assertNoInflight(Set<Long> invoiceIds, Long selfHandoverId) {
        List<InvHandoverLine> exist = lineMapper.selectList(new LambdaQueryWrapper<InvHandoverLine>()
                .in(InvHandoverLine::getInvoiceId, invoiceIds));
        if (exist.isEmpty()) {
            return;
        }
        Set<Long> hids = exist.stream().map(InvHandoverLine::getHandoverId)
                .filter(hid -> !Objects.equals(hid, selfHandoverId)).collect(Collectors.toSet());
        if (hids.isEmpty()) {
            return;
        }
        Map<Long, InvHandover> hmap = new HashMap<>();
        for (InvHandover h : handoverMapper.selectBatchIds(hids)) {
            hmap.put(h.getId(), h);
        }
        for (InvHandoverLine l : exist) {
            InvHandover h = hmap.get(l.getHandoverId());
            if (h == null) {
                continue;
            }
            if ("DRAFT".equals(h.getStatus()) || "APPROVING".equals(h.getStatus()) || "APPROVED".equals(h.getStatus())) {
                InvInvoice inv = invInvoiceMapper.selectById(l.getInvoiceId());
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "发票 " + (inv == null ? l.getInvoiceId() : inv.getInvoiceNo())
                                + " 已在途交接单 " + h.getHandoverNo() + "（" + h.getStatus() + "），不可重复交接");
            }
        }
    }

    private Map<Long, InvInvoice> loadInvoices(Set<Long> ids) {
        Map<Long, InvInvoice> map = new HashMap<>();
        for (InvInvoice inv : invInvoiceMapper.selectBatchIds(ids)) {
            map.put(inv.getId(), inv);
        }
        for (Long id : ids) {
            if (!map.containsKey(id)) {
                throw new BizException(ErrorCode.PARAM_INVALID, "发票不存在: " + id);
            }
        }
        return map;
    }

    private InvHandover requireHandover(Long id) {
        InvHandover h = handoverMapper.selectById(id);
        if (h == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "交接单不存在: " + id);
        }
        return h;
    }

    private String nextHandoverNo() {
        try {
            return numberRuleService.next("INV_HANDOVER");
        } catch (Exception e) {
            return "IH" + System.currentTimeMillis();
        }
    }

    private String userName(Long userId) {
        if (userId == null) {
            return "—";
        }
        SysUser u = sysUserMapper.selectById(userId);
        if (u == null) {
            return "用户" + userId;
        }
        return u.getNickName() != null && !u.getNickName().isBlank() ? u.getNickName() : u.getUserName();
    }

    /** 列表/详情展示补齐：人名、部门名、清单行数与份数合计 */
    private void fillDisplay(List<InvHandover> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> userIds = new HashSet<>();
        Set<Long> deptIds = new HashSet<>();
        for (InvHandover h : rows) {
            if (h.getFromUserId() != null) userIds.add(h.getFromUserId());
            if (h.getToUserId() != null) userIds.add(h.getToUserId());
            if (h.getFromDeptId() != null) deptIds.add(h.getFromDeptId());
            if (h.getToDeptId() != null) deptIds.add(h.getToDeptId());
        }
        Map<Long, String> userNames = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (SysUser u : sysUserMapper.selectBatchIds(userIds)) {
                userNames.put(u.getId(), u.getNickName() != null && !u.getNickName().isBlank() ? u.getNickName() : u.getUserName());
            }
        }
        Map<Long, String> deptNames = new HashMap<>();
        if (!deptIds.isEmpty()) {
            for (SysDept d : sysDeptMapper.selectBatchIds(deptIds)) {
                deptNames.put(d.getId(), d.getDeptName());
            }
        }
        Set<Long> hids = rows.stream().map(InvHandover::getId).collect(Collectors.toSet());
        List<InvHandoverLine> lines = lineMapper.selectList(new LambdaQueryWrapper<InvHandoverLine>()
                .in(InvHandoverLine::getHandoverId, hids));
        Map<Long, List<InvHandoverLine>> byHandover = lines.stream()
                .collect(Collectors.groupingBy(InvHandoverLine::getHandoverId));
        for (InvHandover h : rows) {
            h.setFromUserName(userNames.get(h.getFromUserId()));
            h.setToUserName(userNames.get(h.getToUserId()));
            h.setFromDeptName(deptNames.get(h.getFromDeptId()));
            h.setToDeptName(deptNames.get(h.getToDeptId()));
            List<InvHandoverLine> ls = byHandover.getOrDefault(h.getId(), new ArrayList<>());
            h.setLineCount(ls.size());
            h.setCopies(ls.stream().mapToInt(l -> l.getCopies() == null ? 1 : l.getCopies()).sum());
        }
    }

    private void fillInvoiceInfo(List<InvHandoverLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        Set<Long> ids = lines.stream().map(InvHandoverLine::getInvoiceId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, InvInvoice> map = new HashMap<>();
        for (InvInvoice inv : invInvoiceMapper.selectBatchIds(ids)) {
            map.put(inv.getId(), inv);
        }
        for (InvHandoverLine l : lines) {
            InvInvoice inv = map.get(l.getInvoiceId());
            if (inv != null) {
                l.setInvoiceCode(inv.getInvoiceCode());
                l.setInvoiceNo(inv.getInvoiceNo());
                l.setSellerName(inv.getSellerName());
                l.setAmount(inv.getAmount());
                l.setMedium(inv.getMedium());
            }
        }
    }
}