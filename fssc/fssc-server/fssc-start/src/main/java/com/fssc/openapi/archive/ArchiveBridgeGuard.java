package com.fssc.openapi.archive;

import com.fssc.common.exception.BizException;
import com.fssc.common.util.HmacSignatures;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.common.enums.SubjectType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.function.Supplier;

/**
 * 会计档案桥接通道守卫：验签 → 建租户上下文 → 执行 → 清理。
 *
 * <h3>签名规范</h3>
 * <pre>
 *   签名原文 = "&lt;ts&gt;.&lt;tenantId&gt;.&lt;method&gt;.&lt;path&gt;.&lt;body&gt;"
 *   签名     = "sha256=" + lowercaseHex( HMAC-SHA256(secret, 原文) )
 * </pre>
 * 与 {@code /api/open/linku/**} 的差异：<b>租户、方法、路径全部入签名原文</b>。
 * 原因是档案系统没有 FSSC 的登录 Token，租户只能走请求头传递；
 * 若租户不入签名，攻击者截获一次合法请求后改掉租户头就能越权读别的租户数据。
 * 把方法与路径一并入签名，则同一签名无法被挪用到另一个端点上重放。
 *
 * <h3>租户上下文的建立</h3>
 * 验签通过后用 {@link TenantContext#callAs(Long, Runnable)} 建立租户上下文，
 * 使 MyBatis-Plus 的多租户拦截器自动收窄到该租户 —— 业务代码里<b>不必也不应</b>
 * 再手写 tenant_id 条件，避免"漏一处就跨租户"。
 *
 * <h3>操作人上下文</h3>
 * 桥接调用没有登录用户，但流程发起、审计留痕、编号取号都要写操作人。
 * 这里用配置的 {@code fssc.archive-bridge.system-user-id} 构造一个系统操作人，
 * 避免 {@code UserContext.getRequired()} 抛"请先登录"。
 *
 * <h3>失败语义</h3>
 * 未过签一律 <b>401</b>（时间窗错误 <b>400</b>），且<b>不落任何业务表</b>。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ArchiveBridgeGuard {

    /** 租户请求头（其值参与签名，故不可篡改） */
    public static final String HEADER_TENANT = "X-Archive-Tenant";
    /** 时间戳请求头（Unix 秒） */
    public static final String HEADER_TIMESTAMP = "X-Archive-Timestamp";
    /** 签名请求头 */
    public static final String HEADER_SIGNATURE = "X-Archive-Signature";

    private final ArchiveBridgeProperties props;

    /**
     * 桥接动作（在已建好的租户/操作人上下文内执行）。
     */
    @FunctionalInterface
    public interface BridgeAction<T> {
        T run() throws Exception;
    }

    /**
     * 统一入口。
     *
     * @param req     当前请求（取请求头、method、path）
     * @param resp    响应（写错误状态码）
     * @param rawBody 参与验签的原始请求体（GET 为空串）
     * @param action  业务动作
     * @return 动作返回值；失败时返回 null 并已写好错误状态
     */
    public <T> T guard(HttpServletRequest req, HttpServletResponse resp, String rawBody, BridgeAction<T> action) {
        long start = System.currentTimeMillis();

        // 0) 密钥未注入：fail-closed，拒绝全部请求且不落业务表
        if (!props.hasSecret()) {
            resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            log.warn("[档案桥接] 拒绝请求（密钥未配置） ip={} uri={}", req.getRemoteAddr(), req.getRequestURI());
            return null;
        }

        // 1) 解析租户（其值入签名原文，改了就验不过）
        String tenantHeader = req.getHeader(HEADER_TENANT);
        Long tenantId = parseTenant(tenantHeader);
        if (tenantId == null) {
            resp.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            log.warn("[档案桥接] 拒绝请求（租户头缺失或非法） ip={} uri={} header={}",
                    req.getRemoteAddr(), req.getRequestURI(), tenantHeader);
            return null;
        }

        // 2) HMAC 验签 + 时间窗
        String salt = saltOf(tenantId, req.getMethod(), pathOf(req));
        String err = HmacSignatures.verify(props.effectiveSecret(),
                req.getHeader(HEADER_TIMESTAMP), req.getHeader(HEADER_SIGNATURE),
                salt, rawBody, System.currentTimeMillis() / 1000, props.maxSkewSeconds());
        if (err != null) {
            boolean tsErr = err.startsWith("ts|");
            resp.setStatus(tsErr ? HttpServletResponse.SC_BAD_REQUEST : HttpServletResponse.SC_UNAUTHORIZED);
            log.warn("[档案桥接] 验签失败 ip={} uri={} tenant={} reason={}",
                    req.getRemoteAddr(), req.getRequestURI(), tenantId, err);
            return null;
        }

        // 3) 执行：建租户上下文（多租户拦截器据此收窄）+ 建操作人上下文
        final Object[] holder = new Object[1];
        final RuntimeException[] failure = new RuntimeException[1];
        try {
            TenantContext.callAs(tenantId, () -> {
                try {
                    holder[0] = action.run();
                } catch (RuntimeException re) {
                    throw re;
                } catch (Exception checked) {
                    throw new IllegalStateException(checked.getMessage(), checked);
                }
            });
        } catch (RuntimeException ex) {
            failure[0] = ex;
        } finally {
            UserContext.clear();
        }

        if (failure[0] != null) {
            resp.setStatus(statusOf(failure[0]));
            log.error("[档案桥接] 执行失败 uri={} tenant={} cost={}ms err={}",
                    req.getRequestURI(), tenantId, System.currentTimeMillis() - start,
                    failure[0].getMessage(), failure[0]);
            return null;
        }

        log.debug("[档案桥接] 执行完成 uri={} tenant={} cost={}ms",
                req.getRequestURI(), tenantId, System.currentTimeMillis() - start);
        @SuppressWarnings("unchecked")
        T result = (T) holder[0];
        return result;
    }

    /**
     * 在已建好的租户上下文内执行（供守卫内部复用）。
     */
    public <T> T callAs(Long tenantId, Supplier<T> supplier) {
        final Object[] holder = new Object[1];
        TenantContext.callAs(tenantId, () -> holder[0] = supplier.get());
        @SuppressWarnings("unchecked")
        T result = (T) holder[0];
        return result;
    }

    /**
     * 构造系统操作人上下文（流程发起 / 审计留痕需要写操作人）。
     *
     * <p>档案系统传来的 userId 是<b>档案侧用户</b>，与 FSSC {@code sys_user.id} 同源
     * （档案系统不建用户表，用户主数据唯一在会计系统侧），所以可以直接作为操作人 ID 使用。</p>
     *
     * @param tenantId 租户
     * @param userId   操作人 ID（可空；为空时用配置的 system-user-id）
     */
    public void establishOperator(Long tenantId, Long userId) {
        Long operatorId = userId != null ? userId : props.systemUserId();
        if (operatorId == null) {
            return;
        }
        LoginUser u = new LoginUser();
        u.setSubjectType(SubjectType.TENANT);
        u.setTenantId(tenantId);
        u.setUserId(operatorId);
        u.setUsername("archive-bridge");
        u.setRealName("档案系统");
        UserContext.set(u);
    }

    /** 签名盐值：租户 + 方法 + 路径。 */
    private static String saltOf(Long tenantId, String method, String path) {
        return tenantId + "|" + (method == null ? "" : method) + "|" + (path == null ? "" : path);
    }

    /**
     * 取参与签名的请求路径。
     *
     * <p>口径必须与档案侧<b>严格一致</b>：</p>
     * <ul>
     *   <li><b>不含查询串</b> —— {@code getRequestURI()} 本身就不含 query，
     *       档案侧也必须截断到 {@code ?} 之前，否则带查询串的端点全部验签失败；</li>
     *   <li><b>剥离 context-path</b> —— 若部署时配了 {@code server.servlet.context-path}，
     *       {@code getRequestURI()} 会带上它，而档案侧只知道 {@code /api/archive-bridge/**}
     *       这段应用内路径。剥离后两侧才是同一个字符串。</li>
     * </ul>
     */
    private static String pathOf(HttpServletRequest req) {
        String uri = req.getRequestURI();
        if (uri == null) {
            return "";
        }
        String ctx = req.getContextPath();
        if (ctx != null && !ctx.isEmpty() && ctx.equals("/")) {
            ctx = "";
        }
        if (ctx != null && !ctx.isEmpty() && uri.startsWith(ctx)) {
            uri = uri.substring(ctx.length());
        }
        int q = uri.indexOf('?');
        return q >= 0 ? uri.substring(0, q) : uri;
    }

    /** 解析租户头；非法格式返回 null（由调用方 400 拒绝）。 */
    private static Long parseTenant(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            long v = Long.parseLong(raw.trim());
            return v > 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 异常 → HTTP 状态：业务异常按 4xx/5xx 语义，其余按 500。 */
    private static int statusOf(RuntimeException ex) {
        if (ex instanceof BizException biz) {
            int code = biz.getCode();
            if (code >= 400 && code <= 599) {
                return code;
            }
            return code >= 500 ? 500 : 400;
        }
        return 500;
    }
}
