package com.fssc.openapi.archive;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 会计档案桥接通道（/api/archive-bridge/**）配置。
 *
 * <p>本通道承载<b>独立会计档案系统 → FSSC 会计系统</b>的服务端到服务端调用。
 * 与 {@code /api/open/linku/**} 是同类受控入站通道，但用途不同：
 * 档案系统需要回查凭证、取原始凭证附件、发起归档/借阅/销毁流程、记审计、取编号。
 * 这些能力在 FSSC 侧已有实现，档案系统通过本通道复用，<b>不复制数据</b>。</p>
 *
 * <h3>密钥注入</h3>
 * 配置项 {@code fssc.archive-bridge.secret}。为空时 <b>fail-closed</b>：
 * 全部桥接端点以 401 拒绝。绝不写入任何默认密钥，也不在日志中打印密钥值。
 *
 * <h3>租户来源</h3>
 * 租户 ID 由档案系统放在请求头 {@code X-Archive-Tenant}，但<b>该值参与 HMAC 签名原文</b>
 * （见 {@link ArchiveBridgeGuard}）：签名原文 = {@code <ts>.<tenantId>.<method>.<path>.<body>}。
 * 因此请求头无法被篡改 —— 改掉租户就会导致验签失败。
 * 这解决了 FSSC 「tenantId 只能来自已验签身份、绝不读请求头」的铁律：
 * 此处的请求头不是"读来即信"，而是"验签通过后才可信"，与 JWT 的 tenant 声明等价。
 */
@Slf4j
@Component
public class ArchiveBridgeProperties {

    /** 桥接通道共享密钥（推荐配置项） */
    @Value("${fssc.archive-bridge.secret:}")
    private String secret;

    /** 签名时间窗（秒） */
    @Value("${fssc.archive-bridge.max-skew-seconds:300}")
    private long maxSkewSeconds;

    /** 单次批量查询的条数上限（防超大结果集） */
    @Value("${fssc.archive-bridge.max-batch-size:500}")
    private int maxBatchSize;

    /** 桥接调用的系统操作人 ID（无登录上下文时的兜底操作人；0 表示不设置） */
    @Value("${fssc.archive-bridge.system-user-id:0}")
    private Long systemUserId;

    /** 密钥未注入时的运维提示规则（不含密钥值） */
    private static final String SECRET_HINT =
            "未注入档案桥接共享密钥：配置 fssc.archive-bridge.secret 为空";

    @PostConstruct
    public void checkSecret() {
        if (!hasSecret()) {
            log.warn("{} —— 全部 /api/archive-bridge/** 端点将以 401 拒绝（fail-closed）；"
                    + "需对接独立会计档案系统时注入密钥并重启。", SECRET_HINT);
        }
    }

    /** 生效密钥；未配置返回 null（由调用方 fail-closed 拒绝） */
    public String effectiveSecret() {
        return StringUtils.hasText(secret) ? secret : null;
    }

    public boolean hasSecret() {
        return effectiveSecret() != null;
    }

    public String secretHint() {
        return SECRET_HINT;
    }

    public long maxSkewSeconds() {
        return maxSkewSeconds;
    }

    public int maxBatchSize() {
        return maxBatchSize;
    }

    /** 系统操作人 ID；未配置或为 0 时返回 null（表示不设置操作人上下文） */
    public Long systemUserId() {
        return systemUserId == null || systemUserId <= 0 ? null : systemUserId;
    }
}
