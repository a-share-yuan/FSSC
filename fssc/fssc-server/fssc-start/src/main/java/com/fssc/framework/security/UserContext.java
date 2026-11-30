package com.fssc.framework.security;

import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;

/**
 * 当前登录用户上下文（线程级）。在 JwtAuthFilter 解析 Token 后写入，
 * 业务/切面通过它取权限码、功能码、数据权限范围。
 */
public final class UserContext {

    private static final ThreadLocal<LoginUser> TL = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(LoginUser user) {
        TL.set(user);
    }

    public static LoginUser get() {
        return TL.get();
    }

    public static LoginUser getRequired() {
        LoginUser u = TL.get();
        if (u == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "请先登录");
        }
        return u;
    }

    /**
     * 当前登录人的纳税主体 ID。
     * <p>业务入口缺省公司时统一走这里，不再静默回退"公司 1"——那会把 A 主体的单据/锁/关账
     * 记到 1 号主体名下。未登录或登录人未绑定主体时显式失败（fail-closed）。
     */
    public static Long requireCompanyId() {
        LoginUser u = getRequired();
        Long companyId = u.getCompanyId();
        if (companyId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED,
                    "当前登录人未绑定纳税主体（companyId），请重新登录或切换公司后再操作");
        }
        return companyId;
    }

    public static void clear() {
        TL.remove();
    }
}
