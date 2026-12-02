package com.fssc.common.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 回调签名校验工具（HMAC-SHA256 + 时间窗），中立包工具，不依赖任何业务域。
 *
 * <p>由 {@code InboundCallbackVerifier} 统一调用。
 * 本类系自 {@code LinkuCrypto} 迁入：连接域（connector）不应反向依赖
 * 业务域（sharing），验签属通用密码学工具，归位到 fssc-common 中立包后反向依赖消除。</p>
 *
 * <p>验签规则（对齐对端 BCP / LinkU 侧生成规则）：</p>
 * <pre>
 *   signature = "sha256=" + lowercaseHex( HMAC-SHA256(secret, "&lt;ts&gt;." + body) )
 *   校验：|now(epoch秒) − tsHeader| ≤ maxSkew；小写 hex + 常量时间比较。
 * </pre>
 * 任何一步不通过返回非 null 的失败原因；全部通过返回 {@code null}。
 */
public final class HmacSignatures {

    private static final String ALG = "HmacSHA256";
    private static final String SIG_PREFIX = "sha256=";

    private HmacSignatures() {
    }

    /**
     * 校验回调签名与时间窗（无盐值变体，签名原文 = {@code <ts>.<body>}）。
     *
     * <p>供既有回调链路使用，签名原文与扩展前完全一致，行为零变化。</p>
     *
     * @param secret 共享密钥（非空；空密钥由调用方先行拒绝，本方法不判定）
     * @param tsHeader 时间戳头（Unix 秒），如 {@code X-BCP-Timestamp}
     * @param sigHeader 签名头（{@code sha256=} 前缀可选），如 {@code X-BCP-Signature}
     * @param body 原始请求体（参与签名的原文）
     * @param nowEpoch 当前 Unix 秒
     * @param maxSkew 允许的时间偏差（秒）
     * @return null=校验通过；否则为失败原因（{@code ts|} 前缀表示时间窗错误，应对应 400）
     */
    public static String verify(String secret, String tsHeader, String sigHeader,
                                String body, long nowEpoch, long maxSkew) {
        return verify(secret, tsHeader, sigHeader, null, body, nowEpoch, maxSkew);
    }

    /**
     * 校验回调签名与时间窗（<b>带盐值</b>变体）。
     *
     * <p>签名原文 = {@code <ts>.<salt>.<body>}。盐值用于把<b>调用方身份与被调资源</b>绑定进签名：
     * 同一个 body 配同一个时间戳，在不同调用方或不同端点下会算出不同签名，
     * 因此签名无法被"拿 A 端点的签名去打 B 端点"或"拿 A 租户的签名去打 B 租户"。
     * 这正是档案桥接通道需要的：tenantId 走请求头，若不入签名则请求头可被篡改，
     * 攻击者就能把查询改到别的租户去。</p>
     *
     * @param secret 共享密钥（非空）
     * @param tsHeader 时间戳头（Unix 秒）
     * @param sigHeader 签名头（{@code sha256=} 前缀可选）
     * @param salt 盐值（可空；为空时退化为无盐值原文 {@code <ts>.<body>}）
     * @param body 原始请求体（参与签名的原文）
     * @param nowEpoch 当前 Unix 秒
     * @param maxSkew 允许的时间偏差（秒）
     * @return null=校验通过；否则为失败原因（{@code ts|} 前缀表示时间窗错误，应对应 400）
     */
    public static String verify(String secret, String tsHeader, String sigHeader,
                                String salt, String body, long nowEpoch, long maxSkew) {
        if (tsHeader == null || tsHeader.isBlank() || sigHeader == null || sigHeader.isBlank()) {
            return "missing X-BCP-Timestamp/X-BCP-Signature";
        }
        long ts;
        try {
            ts = Long.parseLong(tsHeader.trim());
        } catch (NumberFormatException e) {
            return "invalid X-BCP-Timestamp";
        }
        if (Math.abs(nowEpoch - ts) > maxSkew) {
            return "ts|timestamp out of window";
        }
        String provided = sigHeader.startsWith(SIG_PREFIX) ? sigHeader.substring(SIG_PREFIX.length()) : sigHeader;
        String expected = hmacHex(secret, canonical(ts, salt, body));
        if (!constantTimeEquals(expected, provided)) {
            return "invalid X-BCP-Signature";
        }
        return null;
    }

    /**
     * 计算签名（供对端生成签名使用；测试与联调脚本复用同一实现，避免两侧算法漂移）。
     *
     * @param secret 共享密钥
     * @param ts     时间戳（Unix 秒）
     * @param salt   盐值（可空）
     * @param body   原始请求体
     * @return {@code sha256=<小写十六进制>}
     */
    public static String sign(String secret, long ts, String salt, String body) {
        return SIG_PREFIX + hmacHex(secret, canonical(ts, salt, body));
    }

    /** 签名原文拼装：盐值非空时为 {@code <ts>.<salt>.<body>}，否则为 {@code <ts>.<body>}。 */
    private static String canonical(long ts, String salt, String body) {
        String b = body == null ? "" : body;
        if (salt == null || salt.isEmpty()) {
            return ts + "." + b;
        }
        return ts + "." + salt + "." + b;
    }

    /** HMAC-SHA256 → 小写十六进制 */
    private static String hmacHex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance(ALG);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALG));
            byte[] h = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 计算失败", e);
        }
    }

    /** 常量时间比较，避免时序侧信道 */
    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }
}
