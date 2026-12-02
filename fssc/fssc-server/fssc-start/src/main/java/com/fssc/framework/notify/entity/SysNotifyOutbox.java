package com.fssc.framework.notify.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 通知外部渠道异步发件箱（sys_notify_outbox，带 tenant_id）。
 *
 * <p><b>解决什么</b>：集团规模下，审批待办通知的企微 webhook / 邮件 / 短信都是网络调用，
 * 原先在 {@code NotifyService.notifyUser} 内同步执行，高峰时会拖慢审批主链，
 * 且外部系统抖动会直接影响业务请求。本表把慢渠道投递从请求线程剥离：
 * 站内信仍同步落库（必达、待办列表依赖），外部渠道在业务同事务内只写一行 outbox，
 * 由 {@code NotifyOutboxConsumerJob} 定时消费，失败退避重试、超限死信。
 *
 * <p><b>开关</b>：{@code sys_config.notify.async.enabled}，缺省 true（本增强默认开启）；
 * 显式配 false 时 NotifyService 回退为同步发送，行为与改造前逐字一致。
 *
 * <p><b>为什么是发件箱而不是真 MQ</b>：与 {@code wf_process_outbox} 同理——与业务同事务 INSERT
 * 保证不丢事件，离线可跑，投递物自包含；上真 MQ 时只换消费者。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_notify_outbox")
public class SysNotifyOutbox extends TenantAuditBase {

    private static final long serialVersionUID = 1L;

    /** 渠道：WECOM 企微 / MAIL 邮件 / SMS 短信 */
    private String channel;
    /** 接收用户ID（邮件/短信按用户取地址） */
    private Long userId;
    /** 直投目标（webhook/邮箱/手机号） */
    private String target;
    private String title;
    private String content;
    private String linkUrl;
    /** 业务域（与 bizId 成对定位单据） */
    private String bizType;
    private Long bizId;
    /** 幂等键（唯一），重复投递被唯一键拒绝=幂等 */
    private String idempotencyKey;
    /** PENDING 待发送 / SENT 已发送 / DEAD 死信 */
    private String status;
    private Integer attempts;
    private LocalDateTime nextRetryAt;
    private LocalDateTime sentTime;
    private String lastError;
}
