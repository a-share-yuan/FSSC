package com.fssc.framework.notify;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.framework.notify.entity.SysNotifyOutbox;
import com.fssc.framework.notify.mapper.SysNotifyOutboxMapper;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.system.entity.SysConfig;
import com.fssc.system.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 通知外部渠道发件箱服务：入队 + 开关判定。
 *
 * <p>与 {@code WfProcessOutboxService} 同构：入队行与业务同事务，异常被唯一键去重吞掉
 * （同一微秒同一渠道同一目标视为重复，是幂等而非错误）。消费端见 {@code NotifyOutboxConsumerJob}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyOutboxService {

    /** 死信重试上限 */
    public static final int MAX_ATTEMPTS = 5;
    /** 开关配置键：缺省 true（本增强默认开启），显式 false 才回退同步 */
    public static final String CFG_ASYNC_ENABLED = "notify.async.enabled";

    public static final String CH_WECOM = "WECOM";
    public static final String CH_MAIL = "MAIL";
    public static final String CH_SMS = "SMS";

    private final SysNotifyOutboxMapper mapper;
    private final SysConfigMapper configMapper;

    /**
     * 异步模式是否开启。缺省 true；仅当租户显式配 {@code notify.async.enabled=false} 才关闭。
     * 读配置失败按 fail-open（视为开启）处理——通知异步化是纯增强，配置抖动不应把网络调用拉回主链。
     */
    public boolean isAsyncEnabled() {
        // 调度线程无租户上下文时直接 fail-open 返回开启，避免每轮 tick 抛
        // TENANT_CONTEXT_MISSING 刷异常日志（异步化是纯增强，缺省开启）
        Long tenantId;
        try {
            tenantId = TenantContext.getTenantId();
        } catch (Exception e) {
            return true;
        }
        try {
            SysConfig c = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>()
                    .eq(SysConfig::getConfigKey, CFG_ASYNC_ENABLED)
                    .eq(SysConfig::getTenantId, tenantId)
                    .last("limit 1"));
            if (c != null && c.getConfigValue() != null) {
                return !"false".equalsIgnoreCase(c.getConfigValue().trim());
            }
        } catch (Exception e) {
            log.warn("读取通知异步开关失败，按缺省开启处理 key={}", CFG_ASYNC_ENABLED, e);
        }
        return true;
    }

    /**
     * 入队一条外部渠道通知（与调用方业务同事务）。
     *
     * @param channel 渠道 WECOM/MAIL/SMS
     * @param target  直投目标（webhook/邮箱/手机号）
     * @param userId  接收用户ID（可空）
     */
    public void enqueue(String channel, String target, Long userId, String title, String content,
                        String linkUrl, String bizType, Long bizId) {
        SysNotifyOutbox row = new SysNotifyOutbox();
        row.setChannel(channel);
        row.setTarget(target);
        row.setUserId(userId);
        row.setTitle(title);
        row.setContent(content);
        row.setLinkUrl(linkUrl);
        row.setBizType(bizType);
        row.setBizId(bizId);
        row.setStatus("PENDING");
        row.setAttempts(0);
        // 幂等键：渠道+目标+用户+纳秒序号，理论不重复；唯一键兜住重复投递
        row.setIdempotencyKey(channel + ":" + (target == null ? "" : target) + ":" +
                (userId == null ? "" : userId) + ":" + System.nanoTime() + ":" +
                UUID.randomUUID().toString().substring(0, 8));
        try {
            mapper.insert(row);
        } catch (Exception e) {
            // 唯一键冲突＝重复入队，按幂等吞掉并记 debug；其它插入异常也只记 warn，
            // 绝不让通知入队失败回滚业务主链（通知是旁路）
            log.debug("通知入队跳过（疑似重复） channel={} target={} err={}", channel, target, e.getMessage());
        }
    }

    /**
     * 供消费者读取待发送行。
     * <p>调度线程无 TenantContext，而本表带 tenant_id 受租户过滤，直查会 fail-closed 抛
     * TENANT_CONTEXT_MISSING，故用 {@code runIgnoreTenant} 跨租户领取（同 WfProcessOutboxService）。
     */
    public java.util.List<SysNotifyOutbox> claimBatch(int limit, LocalDateTime now) {
        Object[] holder = new Object[1];
        TenantContext.runIgnoreTenant(() -> holder[0] = mapper.selectList(
                new LambdaQueryWrapper<SysNotifyOutbox>()
                        .eq(SysNotifyOutbox::getStatus, "PENDING")
                        .and(w -> w.isNull(SysNotifyOutbox::getNextRetryAt)
                                .or().le(SysNotifyOutbox::getNextRetryAt, now))
                        .orderByAsc(SysNotifyOutbox::getId)
                        .last("limit " + Math.max(limit, 1))));
        @SuppressWarnings("unchecked")
        java.util.List<SysNotifyOutbox> rows = (java.util.List<SysNotifyOutbox>) holder[0];
        return rows == null ? java.util.List.of() : rows;
    }

    /** 置已发送（调度线程无上下文，跨租户更新） */
    public void markSent(Long id, LocalDateTime now) {
        SysNotifyOutbox u = new SysNotifyOutbox();
        u.setId(id);
        u.setStatus("SENT");
        u.setSentTime(now);
        TenantContext.runIgnoreTenant(() -> mapper.updateById(u));
    }

    /** 失败：退避 2/4/8/16/32 秒，超限转 DEAD */
    public void markFailed(SysNotifyOutbox row, String error) {
        int attempts = (row.getAttempts() == null ? 0 : row.getAttempts()) + 1;
        SysNotifyOutbox u = new SysNotifyOutbox();
        u.setId(row.getId());
        u.setAttempts(attempts);
        String msg = error == null ? "" : error;
        u.setLastError(msg.length() > 1000 ? msg.substring(0, 1000) : msg);
        long backoffSeconds = 0;
        if (attempts >= MAX_ATTEMPTS) {
            u.setStatus("DEAD");
            log.error("[通知发件箱] 发送失败转死信 id={} channel={} target={} attempts={} err={}",
                    row.getId(), row.getChannel(), row.getTarget(), attempts, msg);
        } else {
            backoffSeconds = 1L << attempts; // 2,4,8,16
            u.setNextRetryAt(LocalDateTime.now().plusSeconds(backoffSeconds));
            log.warn("[通知发件箱] 发送失败退避重试 id={} channel={} attempts={} next={}s err={}",
                    row.getId(), row.getChannel(), attempts, backoffSeconds, msg);
        }
        TenantContext.runIgnoreTenant(() -> mapper.updateById(u));
    }
}
