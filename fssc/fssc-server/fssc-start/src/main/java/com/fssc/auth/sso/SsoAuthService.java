package com.fssc.auth.sso;

import com.fssc.auth.AuthService;
import com.fssc.auth.LoginResult;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.platform.entity.PfTenant;
import com.fssc.platform.mapper.PfTenantMapper;
import com.fssc.system.entity.SysUser;
import com.fssc.system.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * SSO 登录编排：配置 → state 防 CSRF → 协议适配器换身份 → 映射本地账号 → 复用 AuthService 签发。
 *
 * <p><b>默认关闭</b>：sso.enabled≠true 时所有端点直接拒绝，本地账密登录零影响。
 * <b>身份映射</b>：IdP 返回的唯一标识先按 user_name 查、再按 emp_no 查，均无则 fail-closed 拒绝
 * （不自动建号——集团账号开通应走正规 HR/组织同步流程，避免外部身份穿透成业务账号）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SsoAuthService {

    private final SsoConfig config;
    private final List<SsoProvider> providers;
    private final PfTenantMapper pfTenantMapper;
    private final SysUserMapper sysUserMapper;
    private final AuthService authService;

    /** 前端登录页用：某租户是否开启了 SSO（无需身份，tenantCode 必填） */
    public Map<String, Object> publicConfig(String tenantCode) {
        PfTenant tenant = pfTenantMapper.findByCode(tenantCode);
        if (tenant == null) {
            return Map.of("enabled", false);
        }
        Map<String, String> cfg = config.all(tenant.getId());
        boolean enabled = config.enabled(cfg);
        String protocol = config.get(cfg, "protocol", "OIDC");
        boolean supported = providers.stream().anyMatch(p -> p.protocol().equalsIgnoreCase(protocol));
        return Map.of(
                "enabled", enabled && supported,
                "protocol", protocol,
                "authUrl", enabled && supported ? "/api/auth/sso/authorize?tenantCode=" + tenantCode : "");
    }

    /** 生成授权跳转 URL（state = 时间戳.随机.HMAC，防 CSRF 与重放） */
    public String buildAuthorizeUrl(String tenantCode, String redirectUri) {
        Map<String, String> cfg = requireEnabled(tenantCode);
        SsoProvider provider = providerOf(cfg);
        String state = signState(tenantCode, secretOf(cfg));
        return provider.buildAuthorizeUrl(cfg, state, redirectUri);
    }

    /** 回调：校验 state → 换身份 → 映射本地账号 → 签发 Token */
    public LoginResult callback(String tenantCode, String code, String state, String redirectUri,
                                HttpServletRequest req) {
        Map<String, String> cfg = requireEnabled(tenantCode);
        // ① state 校验（防 CSRF）：验签 + 5 分钟时效
        verifyState(state, tenantCode, secretOf(cfg));
        // ② 协议适配器换身份
        SsoProvider provider = providerOf(cfg);
        String identity = provider.resolveIdentity(cfg, code, redirectUri);
        if (identity == null || identity.isBlank()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "SSO 身份校验失败");
        }
        // ③ 映射本地账号（user_name 优先，emp_no 兜底），fail-closed 不自动建号
        PfTenant tenant = pfTenantMapper.findByCode(tenantCode);
        final String[] username = new String[1];
        TenantContext.callAs(tenant.getId(), () -> {
            SysUser u = sysUserMapper.findByUserName(identity);
            if (u == null) {
                u = sysUserMapper.findByEmpNo(identity);
            }
            username[0] = u == null ? null : u.getUserName();
        });
        if (username[0] == null) {
            log.warn("[SSO] 外部身份未绑定本地账号 tenant={} identity={}", tenantCode, identity);
            throw new BizException(ErrorCode.UNAUTHORIZED, "外部身份未绑定本地账号，请联系管理员");
        }
        // ④ 复用本地登录链签发（租户状态/账号状态/权限空集 fail-closed 全部沿用）
        return authService.ssoLogin(tenantCode, username[0], req);
    }

    // ---- helpers ----

    private Map<String, String> requireEnabled(String tenantCode) {
        PfTenant tenant = pfTenantMapper.findByCode(tenantCode);
        if (tenant == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "企业编码不存在");
        }
        Map<String, String> cfg = config.all(tenant.getId());
        if (!config.enabled(cfg)) {
            throw new BizException(ErrorCode.FORBIDDEN, "该企业未开启统一身份登录");
        }
        return cfg;
    }

    private SsoProvider providerOf(Map<String, String> cfg) {
        String protocol = config.get(cfg, "protocol", "OIDC");
        return providers.stream()
                .filter(p -> p.protocol().equalsIgnoreCase(protocol))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.PARAM_INVALID, "不支持的 SSO 协议: " + protocol));
    }

    private String secretOf(Map<String, String> cfg) {
        String s = config.get(cfg, "state-secret", "");
        return s.isBlank() ? config.get(cfg, "client-secret", "fssc-sso-default") : s;
    }

    /** state = base64url(ts.random) + "." + HMAC(ts.random, secret) */
    private String signState(String tenantCode, String secret) {
        String payload = System.currentTimeMillis() + "." + tenantCode + "." +
                Long.toHexString(System.nanoTime());
        return b64(payload.getBytes(StandardCharsets.UTF_8)) + "." + b64(hmac(payload, secret));
    }

    /** 验签 + 5 分钟时效，失败一律拒绝 */
    private void verifyState(String state, String tenantCode, String secret) {
        if (state == null || state.isBlank() || !state.contains(".")) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "SSO state 无效");
        }
        try {
            String[] parts = state.split("\\.", 2);
            String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            String expect = b64(hmac(payload, secret));
            if (!constantEquals(expect, parts[1])) {
                throw new BizException(ErrorCode.UNAUTHORIZED, "SSO state 校验失败");
            }
            String[] p = payload.split("\\.");
            long ts = Long.parseLong(p[0]);
            if (System.currentTimeMillis() - ts > 5 * 60 * 1000L) {
                throw new BizException(ErrorCode.UNAUTHORIZED, "SSO 登录请求已过期，请重试");
            }
            if (!tenantCode.equals(p[1])) {
                throw new BizException(ErrorCode.UNAUTHORIZED, "SSO state 企业不匹配");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "SSO state 格式错误");
        }
    }

    private byte[] hmac(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC 初始化失败", e);
        }
    }

    private String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private boolean constantEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int r = 0;
        for (int i = 0; i < a.length(); i++) r |= a.charAt(i) ^ b.charAt(i);
        return r == 0;
    }
}
