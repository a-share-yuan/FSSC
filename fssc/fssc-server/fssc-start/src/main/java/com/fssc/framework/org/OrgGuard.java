package com.fssc.framework.org;

import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import org.springframework.stereotype.Component;

/**
 * 组织合法性中央守卫（按"数据权限-组织维度"校验，三路体检后统一办结）。
 *
 * <p>体检结论：tenant_id 由拦截器强制隔离可靠；但租户内分子公司(company_id)在
 * 读路径（page/detail/报表全租户可见+IDOR）、写路径（companyId 前端传值即采信）、
 * 操作路径（complete 零操作人校验）三条边均无防线。本组件提供统一守卫：</p>
 * <ul>
 *   <li>{@link #assertCompanyAllowed} —— 写入守卫：payload 公司必须等于登录人公司；</li>
 *   <li>{@link #enforceCompany()} —— 读取注入：返回当前用户强制公司范围（null=集团级不限制）；</li>
 *   <li>{@link #assertVisible} —— 详情可见性：本公司 或 本人单据 或 集团级账号。</li>
 * </ul>
 * 兼容策略（演示/集团岗零破坏）：company_id 为 NULL 的集团级账号一律放行；
 * 单据公司为空（主数据/无公司维度域）放行（fail-open，不卡无组织维度流程）。
 */
@Component
public class OrgGuard {

    /** 当前登录用户所属公司；未登录或集团级账号返回 null */
    public Long currentCompany() {
        LoginUser u = UserContext.get();
        return u == null ? null : u.getCompanyId();
    }

    /** 读取侧强制公司范围：集团级账号返回 null（不限制），普通用户返回其公司ID */
    public Long enforceCompany() {
        return currentCompany();
    }

    /**
     * 写入守卫：payload 携带的 companyId 必须与登录人公司一致。
     * 集团级账号（无公司）或 payload 未指定公司时放行（后者由写入路径兜底赋值）。
     */
    public void assertCompanyAllowed(Long companyId) {
        Long mine = currentCompany();
        if (mine == null || companyId == null) {
            return;
        }
        if (!mine.equals(companyId)) {
            throw new BizException(ErrorCode.FORBIDDEN,
                    "组织合法性校验不通过：无权以该公司主体建单/操作（单据公司 " + companyId + " ≠ 当前用户公司 " + mine
                            + "）。规则：单据公司必须等于建单人所属公司；请改用目标公司 " + companyId
                            + " 下的提单人建单，或先切换到该公司（X-Company-Id）后再操作。");
        }
    }

    /**
     * 写侧公司归属——"新增/编辑单据"统一入口（2026-12-01 销售退货单"保存成功但查不到"事故）。
     *
     * <p>与 {@link #assertCompanyAllowed} 的差别正是那次事故需要的两点：</p>
     * <ol>
     *   <li><b>本租户全部档（data_scope=1）放行跨公司</b>：共享中心集团岗要给子公司建单，
     *       按 assertCompanyAllowed 会被当成越权拒掉；</li>
     *   <li><b>返回可写入值并强制非空</b>：payload 未带公司时回填登录人公司；
     *       两者都没有（未归属公司的账号又没选）直接报「所属公司必填」，
     *       不再让 {@code company_id = NULL} 落库——那种行在所有
     *       {@code company_id = 登录人公司} 的列表里都查不到，表现就是"保存成功、列表空"。</li>
     * </ol>
     *
     * <p>调用方必须在 {@code fillCompanyCoords} 之前调用，并把返回值写回实体：
     * {@code r.setCompanyId(orgGuard.resolveWritableCompany(r.getCompanyId()))}。</p>
     *
     * @param companyId 前端传入的公司；可为 null（表示未指定）
     * @return 最终应写入记录的公司 ID，保证非空
     * @throws BizException 公司为空且账号未归属公司（PARAM_INVALID），或越权指定他公司（FORBIDDEN）
     */
    public Long resolveWritableCompany(Long companyId) {
        LoginUser u = UserContext.getRequired();
        Long mine = u.getCompanyId();
        Integer scope = u.getDataScope();
        boolean tenantWide = scope != null && scope <= 1;   // 1 = 本租户全部
        if (companyId == null) {
            if (mine != null) {
                return mine;                                  // 未指定：落到本人公司
            }
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "所属公司必填：当前账号未归属任何公司，请先选择所属公司再保存");
        }
        if (tenantWide || mine == null || mine.equals(companyId)) {
            return companyId;                                 // 集团档/集团岗/本公司
        }
        throw new BizException(ErrorCode.FORBIDDEN,
                "无权以该公司主体建单：所选公司 " + companyId + " 与当前用户公司 " + mine
                        + " 不一致。请把「所属公司」改为本公司（" + mine + "）后保存。");
    }

    /**
     * 详情可见性守卫：本公司单据、本人提交的单据、集团级账号、集团数据范围账号可见；否则拒绝。
     *
     * <p>合规修复（H-01，公司31 DRAFT 凭证无法过账）：共享中心集团岗（如 GROUP_GL 集团总账会计）
     * 所属公司为公司1，但需跨公司（如公司31）执行过账等集团核算职责。其角色
     * data_scope=1（全部数据权限，AuthService 登录时多角色取最宽 min 聚合进 Token），
     * 本守卫对 data_scope=1 的用户豁免公司维度可见性限制；其余数据范围不受影响。</p>
     *
     * @param billCompany 单据所属公司（可为 null=无公司维度，放行）
     * @param applyUserId 单据提交人（可为 null）
     */
    public void assertVisible(Long billCompany, Long applyUserId) {
        Long mine = currentCompany();
        if (mine == null || billCompany == null || billCompany.equals(mine)) {
            return;
        }
        LoginUser u = UserContext.get();
        // 集团数据范围豁免：data_scope=1（全部数据权限）放行跨公司查看/操作
        if (u != null && u.getDataScope() != null && u.getDataScope() == 1) {
            return;
        }
        if (u != null && applyUserId != null && applyUserId.equals(u.getUserId())) {
            return;
        }
        throw new BizException(ErrorCode.FORBIDDEN, "无权查看他公司单据（单据公司 " + billCompany + "）");
    }
}
