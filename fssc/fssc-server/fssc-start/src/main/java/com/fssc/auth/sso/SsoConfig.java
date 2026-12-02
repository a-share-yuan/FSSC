package com.fssc.auth.sso;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.system.entity.SysConfig;
import com.fssc.system.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SSO 配置（租户级，存 sys_config，键前缀 sso.*）。
 *
 * <p>默认关闭（sso.enabled≠true 即关），本地账密登录完全不受影响。
 * 集团客户接入时由管理员在系统参数维护以下键；配置实时读取，无需重启。</p>
 *
 * <ul>
 *   <li>{@code sso.enabled}：true 开启</li>
 *   <li>{@code sso.protocol}：OIDC / OAUTH2（缺省 OIDC）</li>
 *   <li>{@code sso.authorize-url / token-url / userinfo-url}：IdP 三个端点</li>
 *   <li>{@code sso.client-id / client-secret}：应用凭据（secret 落库前由管理员加密）</li>
 *   <li>{@code sso.redirect-uri}：回调地址</li>
 *   <li>{@code sso.scope}：缺省 openid profile</li>
 *   <li>{@code sso.id-claim}：用户唯一标识字段名（缺省 sub；集团自定义可用 employeeNumber）</li>
 *   <li>{@code sso.tenant-code}：本 IdP 对应的本地企业编码（缺省 DEMO1）</li>
 *   <li>{@code sso.state-secret}：state 签名密钥（防 CSRF，管理员配置）</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SsoConfig {

    public static final String PREFIX = "sso.";
    public static final String KEY_ENABLED = "sso.enabled";

    private final SysConfigMapper configMapper;

    /** 一次性读全部 sso.* 配置（供前端展示是否开启 + 授权 URL 拼装） */
    public Map<String, String> all(Long tenantId) {
        Map<String, String> m = new HashMap<>();
        try {
            List<SysConfig> rows = configMapper.selectList(new LambdaQueryWrapper<SysConfig>()
                    .likeRight(SysConfig::getConfigKey, PREFIX)
                    .eq(SysConfig::getTenantId, tenantId));
            for (SysConfig c : rows) {
                if (c.getConfigValue() != null) {
                    m.put(c.getConfigKey(), c.getConfigValue());
                }
            }
        } catch (Exception e) {
            log.warn("[SSO] 读取配置失败 tenant={} err={}", tenantId, e.getMessage());
        }
        return m;
    }

    public String get(Map<String, String> cfg, String key, String def) {
        String v = cfg.get(PREFIX + key);
        return v == null || v.isBlank() ? def : v;
    }

    public boolean enabled(Map<String, String> cfg) {
        return "true".equalsIgnoreCase(get(cfg, "enabled", "false"));
    }

    /** 当前租户上下文读取（回调用；无上下文返回空 Map = 关闭） */
    public Map<String, String> current() {
        try {
            Long tenantId = TenantContext.getTenantId();
            return all(tenantId);
        } catch (Exception e) {
            return Map.of();
        }
    }
}
