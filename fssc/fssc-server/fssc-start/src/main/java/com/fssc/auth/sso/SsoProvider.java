package com.fssc.auth.sso;

import java.util.Map;

/**
 * SSO 协议适配器（可插拔）。
 *
 * <p>集团统一身份各异（OIDC / OAuth2 / 客户自有协议），本接口把"怎么换身份"隔离出去：
 * 新增一种协议＝加一个实现类并按 {@code sso.protocol} 选择，主登录链与 SSO 控制器不动。
 * 所有实现都必须：state 防 CSRF、令牌校验、返回唯一身份标识（sub/工号）。</p>
 */
public interface SsoProvider {

    /** 协议标识，对应 sys_config sso.protocol */
    String protocol();

    /** 生成授权跳转 URL（含 state 参数防 CSRF） */
    String buildAuthorizeUrl(Map<String, String> cfg, String state, String redirectUri);

    /**
     * 用授权码换取用户唯一身份标识。
     *
     * @return 外部身份标识（按 sso.id-claim 取的字段值），null/空表示校验失败
     */
    String resolveIdentity(Map<String, String> cfg, String code, String redirectUri);
}
