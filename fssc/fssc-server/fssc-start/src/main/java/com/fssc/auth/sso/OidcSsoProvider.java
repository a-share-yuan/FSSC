package com.fssc.auth.sso;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * OIDC / OAuth2 授权码模式适配器（覆盖主流集团 IdP：Keycloak / 微软 Entra / 钉钉 / 飞书 / 自建）。
 *
 * <p>流程：前端跳 authorize-url → IdP 回调带 code+state → 本类用 code 换 access_token →
 * 调 userinfo 取身份字段（sso.id-claim，缺省 sub）。state 的防 CSRF 校验在控制器层做
 * （本类只负责拼 URL 与换身份）。令牌与端点全部来自 sys_config，客户切换 IdP 零改码。</p>
 */
@Slf4j
@Component
public class OidcSsoProvider implements SsoProvider {

    // 项目未注册 RestTemplate bean，与外部同步/凭证推送等适配器一致自行创建（SSO 默认关闭，仅启用时用）
    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String protocol() {
        return "OIDC";
    }

    @Override
    public String buildAuthorizeUrl(Map<String, String> cfg, String state, String redirectUri) {
        String authorizeUrl = required(cfg, "authorize-url");
        String clientId = required(cfg, "client-id");
        String scope = cfg.getOrDefault(SsoConfig.PREFIX + "scope", "openid profile");
        return UriComponentsBuilder.fromUriString(authorizeUrl)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", scope)
                .queryParam("state", state)
                .build().encode().toUriString();
    }

    @Override
    public String resolveIdentity(Map<String, String> cfg, String code, String redirectUri) {
        try {
            return doResolve(cfg, code, redirectUri);
        } catch (Exception e) {
            log.warn("[SSO] 身份解析失败: {}", e.getMessage());
            return null;
        }
    }

    private String doResolve(Map<String, String> cfg, String code, String redirectUri) throws Exception {
        String tokenUrl = required(cfg, "token-url");
        String clientId = required(cfg, "client-id");
        String clientSecret = required(cfg, "client-secret");

        // ① 授权码换 access_token
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        ResponseEntity<String> tokenResp = restTemplate.exchange(tokenUrl, HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
        if (!tokenResp.getStatusCode().is2xxSuccessful() || tokenResp.getBody() == null) {
            log.warn("[SSO] 换取令牌失败 status={}", tokenResp.getStatusCode());
            return null;
        }
        JsonNode tokenJson = objectMapper.readTree(tokenResp.getBody());
        String accessToken = tokenJson.path("access_token").asText(null);
        if (accessToken == null || accessToken.isBlank()) {
            log.warn("[SSO] 令牌响应无 access_token");
            return null;
        }

        // ② 调 userinfo 取身份字段
        String userinfoUrl = required(cfg, "userinfo-url");
        HttpHeaders auth = new HttpHeaders();
        auth.setBearerAuth(accessToken);
        ResponseEntity<String> userResp = restTemplate.exchange(userinfoUrl, HttpMethod.GET,
                new HttpEntity<>(auth), String.class);
        if (!userResp.getStatusCode().is2xxSuccessful() || userResp.getBody() == null) {
            log.warn("[SSO] 取用户信息失败 status={}", userResp.getStatusCode());
            return null;
        }
        JsonNode userJson = objectMapper.readTree(userResp.getBody());
        String idClaim = cfg.getOrDefault(SsoConfig.PREFIX + "id-claim", "sub");
        String identity = userJson.path(idClaim).asText(null);
        if (identity == null || identity.isBlank()) {
            log.warn("[SSO] 用户信息缺身份字段 claim={}", idClaim);
            return null;
        }
        return identity;
    }

    private String required(Map<String, String> cfg, String key) {
        String v = cfg.get(SsoConfig.PREFIX + key);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("SSO 配置缺失: " + SsoConfig.PREFIX + key);
        }
        return v;
    }
}
