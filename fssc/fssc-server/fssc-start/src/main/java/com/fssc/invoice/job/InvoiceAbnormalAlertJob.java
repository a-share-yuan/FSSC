package com.fssc.invoice.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.framework.notify.NotifyService;
import com.fssc.framework.job.JobHeartbeatService;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.invoice.entity.InvInvoice;
import com.fssc.invoice.mapper.InvInvoiceMapper;
import com.fssc.system.service.ConfigService;
import com.fssc.system.entity.SysRole;
import com.fssc.system.entity.SysUser;
import com.fssc.system.entity.SysUserRole;
import com.fssc.system.mapper.SysRoleMapper;
import com.fssc.system.mapper.SysUserMapper;
import com.fssc.system.mapper.SysUserRoleMapper;
import com.fssc.framework.datasource.FsscDataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 发票异常告警推送（税务发票管理体验项）。
 * 每 5 分钟扫描异常发票（验真 FAILED 或 异常标记非 NORMAL：红冲/销方黑名单/作废），
 * 并扫描到期维度（登记了 expire_date 且未勾选认证的进项票，到期前 N 天/已逾期，
 * N 取租户参数 invoice.expire.ahead.days，缺省 30），
 * 按租户聚合后通过 {@link NotifyService} 多渠道（站内信+企微+邮件）推送至税务经理(TAX_MANAGER)；
 * 该角色无用户时回退推送给租户全部激活用户，保证演示/冒烟可感知。
 *
 * <p>去重：已推送过的发票 id 记录进进程内 {@link #alerted}，跨调度不重复轰炸；
 * 仅对新增异常发票重新告警（重启后按需重推属预期）。
 *
 * <p>【租户上下文】定时任务跑在 Spring 调度线程，无 {@link TenantContext}。
 * inv_invoice/sys_role 为租户过滤表，直接查询会触发 fail-closed 抛 TENANT_CONTEXT_MISSING。
 * 故扫描用 {@code runIgnoreTenant} 聚合（仅扫描不写入数据库），逐租户推送时用 {@code callAs(tenantId)} 恢复上下文。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@FsscDataSource("invoice")
public class InvoiceAbnormalAlertJob {

    /** 告警目标角色编码：税务经理 */
    private static final String ALERT_ROLE = "TAX_MANAGER";

    /** 站内信正文只列前 N 张，其余给出总数与去向，避免异常发票多时正文爆列宽。 */
    private static final int MAX_DETAIL_LINES = 20;

    /**
     * 到期扫描窗口上限：跨租户扫描阶段无租户上下文，读不到 sys_config 的租户级 N，
     * 故先按固定上限圈出候选，逐租户推送时再按各自配置的 N 精筛（沿用 ArchiveExpireJob 的常量窗口形态）。
     */
    private static final int MAX_AHEAD_DAYS = 30;

    /** 租户级到期预警提前天数配置键（sys_config，缺省 MAX_AHEAD_DAYS） */
    private static final String EXPIRE_AHEAD_KEY = "invoice.expire.ahead.days";

    private final InvInvoiceMapper invoiceMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysUserMapper userMapper;
    private final NotifyService notifyService;
    private final JobHeartbeatService jobHeartbeatService;
    private final ConfigService configService;

    /** 已告警发票 id（进程内存活，防重复推送） */
    private final Map<Long, Boolean> alerted = new ConcurrentHashMap<>();

    /** 已到期预警发票 id：与异常告警分开去重，同一张票两个维度互不吞并 */
    private final Map<Long, Boolean> expireAlerted = new ConcurrentHashMap<>();

    @Scheduled(fixedDelay = 300_000, initialDelay = 30_000) // 首次 30 秒后，之后每 5 分钟
    public void scanAndAlert() {
        jobHeartbeatService.run("InvoiceAbnormalAlertJob", () -> {
        try {
            // 跨租户扫描异常发票＋到期候选（仅扫描不写入数据库）
            List<InvInvoice>[] holder = new List[2];
            LocalDate scanBound = LocalDate.now().plusDays(MAX_AHEAD_DAYS);
            TenantContext.runIgnoreTenant(() -> {
                holder[0] = invoiceMapper.selectList(new LambdaQueryWrapper<InvInvoice>()
                        .and(w -> w.eq(InvInvoice::getVerifyStatus, "FAILED")
                                .or(inner -> inner.isNotNull(InvInvoice::getAnomalyFlag)
                                        .ne(InvInvoice::getAnomalyFlag, "NORMAL"))));
                // 到期维度：登记了到期日、尚未勾选认证的正常进项蓝票（含已逾期——逾期最紧急，不设下界）。
                // direction 历史行可能为 NULL，SQL ne 会连 NULL 一并排除，须显式并入。
                holder[1] = invoiceMapper.selectList(new LambdaQueryWrapper<InvInvoice>()
                        .isNotNull(InvInvoice::getExpireDate)
                        .le(InvInvoice::getExpireDate, scanBound)
                        .eq(InvInvoice::getCertifyStatus, "NOT_CERTIFIED")
                        .eq(InvInvoice::getStatus, "NORMAL")
                        .and(w -> w.isNull(InvInvoice::getDirection).or().ne(InvInvoice::getDirection, "OUTPUT"))
                        .ne(InvInvoice::getInvoiceNature, "RED")
                        .and(w -> w.isNull(InvInvoice::getAnomalyFlag).or().eq(InvInvoice::getAnomalyFlag, "NORMAL")));
            });
            List<InvInvoice> abnormal = holder[0] == null ? List.of() : holder[0];
            List<InvInvoice> expiring = holder[1] == null ? List.of() : holder[1];
            // 过滤已告警；按租户分组（两维度各自去重）
            List<InvInvoice> freshAbnormal = abnormal.stream()
                    .filter(inv -> !alerted.containsKey(inv.getId()))
                    .collect(Collectors.toList());
            List<InvInvoice> freshExpiring = expiring.stream()
                    .filter(inv -> !expireAlerted.containsKey(inv.getId()))
                    .collect(Collectors.toList());
            if (freshAbnormal.isEmpty() && freshExpiring.isEmpty()) {
                return;
            }
            Map<Long, List<InvInvoice>> abnormalByTenant = freshAbnormal.stream()
                    .collect(Collectors.groupingBy(InvInvoice::getTenantId));
            Map<Long, List<InvInvoice>> expiringByTenant = freshExpiring.stream()
                    .collect(Collectors.groupingBy(InvInvoice::getTenantId));
            TreeSet<Long> tenants = new TreeSet<>();
            tenants.addAll(abnormalByTenant.keySet());
            tenants.addAll(expiringByTenant.keySet());
            log.info("[发票异常告警] 扫描到 {} 张新增异常发票、{} 张到期候选，涉及 {} 个租户",
                    freshAbnormal.size(), freshExpiring.size(), tenants.size());

            for (Long tenantId : tenants) {
                List<InvInvoice> ab = abnormalByTenant.getOrDefault(tenantId, List.of());
                List<InvInvoice> ex = expiringByTenant.getOrDefault(tenantId, List.of());
                try {
                    // 租户级 N 需在租户上下文内读 sys_config；按 N 精筛后推送
                    List<InvInvoice>[] hitHolder = new List[1];
                    TenantContext.callAs(tenantId, () -> {
                        int ahead = expireAheadDays();
                        LocalDate bound = LocalDate.now().plusDays(ahead);
                        List<InvInvoice> hit = ex.stream()
                                .filter(inv -> !inv.getExpireDate().isAfter(bound))
                                .collect(Collectors.toList());
                        if (!ab.isEmpty() || !hit.isEmpty()) {
                            push(tenantId, ab, hit);
                        }
                        hitHolder[0] = hit;
                    });
                    ab.forEach(inv -> alerted.put(inv.getId(), Boolean.TRUE));
                    hitHolder[0].forEach(inv -> expireAlerted.put(inv.getId(), Boolean.TRUE));
                } catch (Exception ex2) {
                    log.error("[发票异常告警] 租户 {} 推送失败", tenantId, ex2);
                }
            }
        } catch (Exception ex) {
            log.error("[发票异常告警] 扫描异常", ex);
        }
        });
    }

    /** 租户级提前预警天数：sys_config 缺省/非法时回退固定窗口上限 */
    private int expireAheadDays() {
        try {
            String v = configService.getValue(EXPIRE_AHEAD_KEY);
            if (StringUtils.hasText(v)) {
                int n = Integer.parseInt(v.trim());
                if (n >= 0 && n <= MAX_AHEAD_DAYS) {
                    return n;
                }
            }
        } catch (Exception ignore) {
            // 配置读取失败不影响告警主流程，按上限窗口推送
        }
        return MAX_AHEAD_DAYS;
    }

    /** 组装告警内容并多渠道推送至目标角色用户（无则回退租户全部激活用户） */
    private void push(Long tenantId, List<InvInvoice> invoices, List<InvInvoice> expiring) {
        boolean hasAbnormal = !invoices.isEmpty();
        String title = hasAbnormal ? "发票异常告警" : "发票到期预警";
        StringBuilder content = new StringBuilder();
        if (hasAbnormal) {
            content.append("本次扫描发现 ").append(invoices.size()).append(" 张异常发票：\n");
            appendLines(content, invoices, this::reason);
            content.append("请及时处理（红冲/作废/补验真等）。\n");
        }
        if (!expiring.isEmpty()) {
            content.append("另有 ").append(expiring.size()).append(" 张发票临近/已过认证抵扣到期日且尚未勾选：\n");
            appendLines(content, expiring, this::expireReason);
            content.append("请尽快完成勾选认证，避免逾期无法抵扣。");
        }
        List<Long> targets = taxManagerUsers(tenantId);
        if (targets.isEmpty()) {
            log.warn("[发票异常告警] 租户 {} 无 TAX_MANAGER 角色用户，跳过站内信推送", tenantId);
            return;
        }
        for (Long uid : targets) {
            notifyService.notifyUser(uid, "ABNORMAL_INVOICE", title, content.toString().trim(),
                    "INVOICE", null, null);
        }
        log.info("[发票异常告警] 租户 {} 已推送站内信给 {} 位税务经理（异常 {} 张/到期 {} 张）",
                tenantId, targets.size(), invoices.size(), expiring.size());
    }

    private void appendLines(StringBuilder content, List<InvInvoice> list,
                             java.util.function.Function<InvInvoice, String> reasonFn) {
        int shown = Math.min(list.size(), MAX_DETAIL_LINES);
        for (int i = 0; i < shown; i++) {
            InvInvoice inv = list.get(i);
            content.append("  · ").append(inv.getInvoiceNo())
                    .append(" 金额").append(inv.getAmount())
                    .append(" [").append(reasonFn.apply(inv)).append("]\n");
        }
        if (list.size() > shown) {
            content.append("  · 其余 ").append(list.size() - shown)
                    .append(" 张请在发票管理页查看\n");
        }
    }

    /** 到期原因：剩 X 天 / 已逾期 X 天 */
    private String expireReason(InvInvoice inv) {
        long days = ChronoUnit.DAYS.between(LocalDate.now(), inv.getExpireDate());
        if (days < 0) {
            return "抵扣已逾期" + (-days) + "天（到期日" + inv.getExpireDate() + "）";
        }
        return "抵扣到期临近，剩" + days + "天（到期日" + inv.getExpireDate() + "）";
    }

    /** 解析异常原因 */
    private String reason(InvInvoice inv) {
        if ("FAILED".equals(inv.getVerifyStatus())) {
            return "验真失败" + (StringUtils.hasText(inv.getVerifyMsg()) ? "：" + inv.getVerifyMsg() : "");
        }
        String flag = inv.getAnomalyFlag();
        if ("RED_FLUSH".equals(flag)) return "已红冲";
        if ("SELLER_BLACK".equals(flag)) return "销方黑名单";
        if ("INVALID".equals(flag)) return "已作废";
        if ("DUP_GLOBAL".equals(flag)) return "跨企业重复";
        return flag == null ? "标记异常" : flag;
    }

    /** 解析税务经理角色用户；该角色无用户时回退租户全部激活用户 */
    private List<Long> taxManagerUsers(Long tenantId) {
        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleCode, ALERT_ROLE)
                .eq(SysRole::getStatus, "NORMAL")
                .last("limit 1"));
        List<Long> uids = new ArrayList<>();
        if (role != null) {
            uids = userRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>()
                            .eq(SysUserRole::getRoleId, role.getId()))
                    .stream().map(SysUserRole::getUserId).collect(Collectors.toList());
        }
        if (!uids.isEmpty()) {
            return uids;
        }
        // 回退：租户全部激活用户
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getStatus, "NORMAL"))
                .stream().map(SysUser::getId).collect(Collectors.toList());
    }
}