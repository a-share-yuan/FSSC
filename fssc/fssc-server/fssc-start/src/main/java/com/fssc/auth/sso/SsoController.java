package com.fssc.auth.sso;

import com.fssc.auth.LoginResult;
import com.fssc.common.core.Result;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 集团统一身份（SSO）登录入口。
 *
 * <p>全部在 /api/auth/** 下（JwtAuthFilter 白名单，登录前匿名可达）。
 * 默认关闭：SsoAuthService 在 requireEnabled 处 fail-closed，未开启的企业调用一律 403，
 * 本地账密登录链完全不受影响。</p>
 */
@RestController
@RequestMapping("/api/auth/sso")
@RequiredArgsConstructor
public class SsoController {

    private final SsoAuthService ssoAuthService;

    /** 登录页探测：该企业是否开启 SSO（前端据此显示「使用集团账号登录」按钮） */
    @GetMapping("/config")
    public Result<Map<String, Object>> config(@RequestParam String tenantCode) {
        return Result.success(ssoAuthService.publicConfig(tenantCode));
    }

    /** 发起授权：返回 IdP 授权 URL，前端 location.href 跳转 */
    @GetMapping("/authorize")
    public Result<String> authorize(@RequestParam String tenantCode,
                                    @RequestParam(required = false) String redirectUri) {
        return Result.success(ssoAuthService.buildAuthorizeUrl(tenantCode,
                redirectUri == null || redirectUri.isBlank() ? defaultRedirect() : redirectUri));
    }

    /** IdP 回调：code+state 换本地 Token（返回与账密登录同构的 LoginResult） */
    @PostMapping("/callback")
    public Result<LoginResult> callback(@RequestParam String tenantCode,
                                        @RequestParam String code,
                                        @RequestParam String state,
                                        @RequestParam(required = false) String redirectUri,
                                        HttpServletRequest req) {
        return Result.success(ssoAuthService.callback(tenantCode, code, state,
                redirectUri == null || redirectUri.isBlank() ? defaultRedirect() : redirectUri, req));
    }

    /** 缺省回调地址：前端 SPA 的 SSO 落地路由（客户可按实际部署覆盖 sso.redirect-uri） */
    private String defaultRedirect() {
        return "/sso/callback";
    }
}
