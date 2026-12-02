package com.fssc.framework.notify;

import com.fssc.framework.job.JobHeartbeatService;
import com.fssc.framework.notify.entity.SysNotifyOutbox;
import com.fssc.framework.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 通知外部渠道发件箱消费者（待办/通知异步化）。
 *
 * <p>把 {@code sys_notify_outbox} 里 PENDING 的企微/邮件/短信投递取出来调
 * {@link NotifyService} 真实发送，成功置 SENT，失败按 2/4/8/16 秒退避，
 * 5 次仍失败转 DEAD（死信不静默丢弃，可查表人工处置）。
 *
 * <p><b>租户上下文</b>：调度线程无 TenantContext，按信封 tenant_id 用 {@code callAs} 重建
 * （发件箱行带 tenant_id，且 NotifyService 读 sys_config 需要上下文）。
 *
 * <p><b>零影响</b>：每轮先判开关，关闭则返回——不领表、不写行。
 * 整轮包在 {@link JobHeartbeatService#run} 里，心跳表可查执行健康。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotifyOutboxConsumerJob {

    public static final String JOB_NAME = "NotifyOutboxConsumerJob";

    private static final int BATCH_LIMIT = 200;

    private final NotifyOutboxService outboxService;
    private final NotifyService notifyService;
    private final JobHeartbeatService jobHeartbeatService;

    private final AtomicBoolean inFlight = new AtomicBoolean(false);

    @Scheduled(fixedDelay = 5000, initialDelay = 30000)
    public void tick() {
        if (!outboxService.isAsyncEnabled()) {
            return; // 开关关闭：零查询、零写入
        }
        if (!inFlight.compareAndSet(false, true)) {
            return; // 上一批还在跑
        }
        try {
            jobHeartbeatService.run(JOB_NAME, this::consumeOnce);
        } catch (Exception ex) {
            log.error("{} 提交消费异常", JOB_NAME, ex);
        } finally {
            inFlight.set(false);
        }
    }

    private void consumeOnce() {
        LocalDateTime now = LocalDateTime.now();
        List<SysNotifyOutbox> batch = outboxService.claimBatch(BATCH_LIMIT, now);
        if (batch == null || batch.isEmpty()) {
            return;
        }
        for (SysNotifyOutbox row : batch) {
            Long tenantId = row.getTenantId();
            try {
                Runnable send = () -> dispatch(row);
                if (tenantId != null) {
                    TenantContext.callAs(tenantId, send);
                } else {
                    TenantContext.runIgnoreTenant(send);
                }
                outboxService.markSent(row.getId(), LocalDateTime.now());
            } catch (Exception ex) {
                // 单条失败不影响同批其余投递：退避/死信由 markFailed 统一处理并记日志
                log.warn("[通知发件箱] 投递异常 id={} channel={} target={} err={}",
                        row.getId(), row.getChannel(), row.getTarget(), ex.getMessage());
                outboxService.markFailed(row, ex.getMessage());
            }
        }
    }

    /** 按渠道分派真实发送 */
    private void dispatch(SysNotifyOutbox row) {
        String text = row.getTitle() + (row.getContent() == null ? "" : "\n" + row.getContent());
        switch (row.getChannel() == null ? "" : row.getChannel()) {
            case NotifyOutboxService.CH_WECOM -> {
                if (row.getTarget() != null && !row.getTarget().isBlank()) {
                    notifyService.sendWecom(row.getTarget(), text);
                }
            }
            case NotifyOutboxService.CH_MAIL -> {
                if (row.getTarget() != null && !row.getTarget().isBlank()) {
                    notifyService.sendMail(row.getTarget(), row.getTitle(),
                            row.getContent() == null ? "" : row.getContent(), resolveMailHost());
                }
            }
            case NotifyOutboxService.CH_SMS -> {
                if (row.getTarget() != null && !row.getTarget().isBlank()) {
                    notifyService.sendSms(row.getTarget(), text);
                }
            }
            default -> log.warn("[通知发件箱] 未知渠道 channel={} id={}", row.getChannel(), row.getId());
        }
    }

    /** 邮件 SMTP host 从租户配置读（与同步路径同源） */
    private String resolveMailHost() {
        try {
            return notifyService.readConfig("notify.mail.host", "");
        } catch (Exception e) {
            return "";
        }
    }
}
