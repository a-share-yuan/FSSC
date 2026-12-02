package com.fssc.expense.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fssc.common.enums.DataScope;
import com.fssc.expense.entity.ExpBill;
import com.fssc.expense.entity.ExpLoanOffset;
import com.fssc.expense.mapper.ExpBillMapper;
import com.fssc.expense.mapper.ExpLoanOffsetMapper;
import com.fssc.framework.security.DataScopeHolder;
import com.fssc.masterdata.entity.MdLoanInitial;
import com.fssc.masterdata.mapper.MdLoanInitialMapper;
import com.fssc.system.entity.SysUser;
import com.fssc.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 借款在贷余额的统一读口径（额度强控 / 我的统计 / 借款台账 / 还款 FIFO 共用）。
 *
 * <p><b>为什么集中在这里：</b>在贷余额原先散在 {@code ExpenseMineStatService}（SQL 聚合）与
 * {@code ExpenseBillService#loanLedger}（逐单累加）两处，期初余额（{@code md_loan_initial}）
 * 并入后若各处各加一遍，迟早有一处漏加。本类只做<b>读侧</b>聚合，不写任何台账：
 * 冲抵流水与余额减记的唯一写点仍在 {@code ExpenseWfEventListener.repayLoan / offsetLoansByClaim}。</p>
 *
 * <p><b>期初余额的核销载体：</b>期初行不产生单据，其已冲抵额复用 {@code exp_loan_offset} 同一张台账，
 * {@code loan_bill_id} 记为期初行主键的<b>负数哨兵</b>（{@link #sentinelOf}）——真实借款单主键恒为正，
 * 两个坐标系不撞号。于是驳回/撤回/反审核的既有作废算式
 * （{@code invalidateLoanOffsetFlows} 按 billId+type 逐条逻辑作废）对期初流水同样生效，
 * 期初剩余＝导入余额 − Σ存活哨兵流水，自动随作废回补，无需第二套核销/回退机制。
 * {@code recalcLoanBalance} 对哨兵主键 selectById 落空即返回，不受影响。</p>
 *
 * <p>在贷单据口径与 {@code ExpenseMineStatService#LOAN_OPEN_STATUSES} 逐字同源：
 * APPROVED／PARTIAL_REPAID／REPAID 且 {@code loan_balance > 0}（REPAID 余额归零后自然不进求和）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanBalanceService {

    /** 在贷单据状态面（与 ExpenseMineStatService / LoanApply.vue 同一份枚举，不另立判据） */
    public static final List<String> LOAN_OPEN_STATUSES = List.of("APPROVED", "PARTIAL_REPAID", "REPAID");

    private final ExpBillMapper expBillMapper;
    private final ExpLoanOffsetMapper expLoanOffsetMapper;
    private final MdLoanInitialMapper mdLoanInitialMapper;
    private final SysUserMapper sysUserMapper;

    /** 期初行在 exp_loan_offset.loan_bill_id 上的哨兵值（负数，与真实借款单主键不撞号） */
    public static long sentinelOf(Long initialId) {
        return -initialId;
    }

    /** 是否期初哨兵流水（loan_bill_id 为负） */
    public static boolean isInitialFlow(ExpLoanOffset o) {
        return o != null && o.getLoanBillId() != null && o.getLoanBillId() < 0;
    }

    /** 某用户名下期初行（FIFO 序：importDate 最前，同日按 id 升序）——还款核销队列的队首 */
    public List<MdLoanInitial> initialRows(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return mdLoanInitialMapper.selectList(new LambdaQueryWrapper<MdLoanInitial>()
                .eq(MdLoanInitial::getUserId, userId)
                .orderByAsc(MdLoanInitial::getImportDate)
                .orderByAsc(MdLoanInitial::getId));
    }

    /** 单条期初行的剩余未还＝导入余额 − Σ存活哨兵冲抵流水（下限 0，超额冲抵留 warn 不藏值） */
    public BigDecimal initialRemaining(MdLoanInitial row) {
        if (row == null || row.getId() == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal balance = row.getBalance() == null ? BigDecimal.ZERO : row.getBalance();
        BigDecimal consumed = initialConsumed(row.getId());
        BigDecimal remaining = balance.subtract(consumed);
        if (remaining.signum() < 0) {
            log.warn("期初借款行 {}（用户 {}）冲抵流水合计 {} 已超导入余额 {}，剩余按 0 计，请核对冲抵流水",
                    row.getId(), row.getUserId(), consumed, balance);
            return BigDecimal.ZERO;
        }
        return remaining;
    }

    /** 单条期初行已被冲抵额（Σ存活哨兵流水，逻辑删除行由 @TableLogic 自动排除） */
    public BigDecimal initialConsumed(Long initialId) {
        BigDecimal consumed = BigDecimal.ZERO;
        for (ExpLoanOffset o : expLoanOffsetMapper.selectList(new LambdaQueryWrapper<ExpLoanOffset>()
                .eq(ExpLoanOffset::getLoanBillId, sentinelOf(initialId)))) {
            consumed = consumed.add(o.getOffsetAmount() == null ? BigDecimal.ZERO : o.getOffsetAmount());
        }
        return consumed;
    }

    /** 某用户名下期初未还合计（金额口径；期初不计借款笔数） */
    public BigDecimal initialBalance(Long userId) {
        BigDecimal sum = BigDecimal.ZERO;
        for (MdLoanInitial row : initialRows(userId)) {
            sum = sum.add(initialRemaining(row));
        }
        return sum;
    }

    /** 某用户名下在贷单据余额合计（apply_user_id 口径＝款项归属人，代理人不承债） */
    public BigDecimal openLoanBalance(Long userId) {
        if (userId == null) {
            return BigDecimal.ZERO;
        }
        QueryWrapper<ExpBill> qw = new QueryWrapper<ExpBill>()
                .select("COALESCE(SUM(loan_balance),0) AS bal")
                .eq("apply_user_id", userId)
                .eq("bill_type", "LOAN")
                .in("status", LOAN_OPEN_STATUSES)
                .gt("loan_balance", BigDecimal.ZERO);
        return firstDecimal(expBillMapper.selectMaps(qw));
    }

    /** 在贷总余额＝在贷单据余额＋期初未还（额度累计与台账统一规则） */
    public BigDecimal outstandingBalance(Long userId) {
        return openLoanBalance(userId).add(initialBalance(userId));
    }

    /**
     * 数据范围收窄后的期初行（台账用）。{@code md_loan_initial} 无公司/部门列，
     * 不能套 {@code DataScopeKit.apply}（公司列传 null 时 COMPANY 档会退化成无条件＝跨公司泄漏），
     * 故按借款人 {@code sys_user} 的公司/部门在 Java 侧执行与 DataScopeKit 相同的五级降级规则。
     * 非 @DataScope 方法（载体为空）不干预，返回全租户期初行。
     */
    public List<MdLoanInitial> scopedInitialRows() {
        List<MdLoanInitial> rows = mdLoanInitialMapper.selectList(new LambdaQueryWrapper<MdLoanInitial>()
                .orderByAsc(MdLoanInitial::getImportDate)
                .orderByAsc(MdLoanInitial::getId));
        DataScopeHolder.Scope s = DataScopeHolder.get();
        if (s == null || s.getScope() <= DataScope.TENANT.getCode() || rows.isEmpty()) {
            return rows;
        }
        Map<Long, SysUser> users = usersOf(rows);
        List<MdLoanInitial> out = new ArrayList<>();
        for (MdLoanInitial row : rows) {
            if (row.getUserId() == null) {
                continue; // 无归属人的期初行无法定范围，从严不展示
            }
            if (s.getScope() == DataScope.SELF.getCode()) {
                if (row.getUserId().equals(s.getUserId())) {
                    out.add(row);
                }
                continue;
            }
            SysUser u = users.get(row.getUserId());
            Long companyId = u == null ? null : u.getCompanyId();
            Long deptId = u == null ? null : u.getDeptId();
            if (s.getScope() == DataScope.COMPANY.getCode()) {
                if (companyId != null && companyId.equals(s.getCompanyId())) {
                    out.add(row);
                }
            } else { // DEPT / DEPT_AND_CHILD：无部门信息降级本公司（与 DataScopeKit 同规则）
                Set<Long> child = s.getDeptAndChild();
                if (deptId != null && s.getDeptId() != null) {
                    boolean hit = s.getScope() == DataScope.DEPT_AND_CHILD.getCode()
                            && child != null && !child.isEmpty()
                            ? child.contains(deptId) : deptId.equals(s.getDeptId());
                    if (hit) {
                        out.add(row);
                    }
                } else if (companyId != null && companyId.equals(s.getCompanyId())) {
                    out.add(row);
                }
            }
        }
        return out;
    }

    /** 期初行归属人的公司/部门（台账展示与范围过滤共用，一次批查） */
    public Map<Long, SysUser> usersOf(List<MdLoanInitial> rows) {
        Set<Long> ids = rows.stream().map(MdLoanInitial::getUserId).filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        Map<Long, SysUser> out = new HashMap<>();
        if (!ids.isEmpty()) {
            for (SysUser u : sysUserMapper.selectBatchIds(ids)) {
                out.put(u.getId(), u);
            }
        }
        return out;
    }

    private static BigDecimal firstDecimal(List<Map<String, Object>> rows) {
        // 与 ExpenseMineStatService 同一兜法：全 NULL 行 selectMaps 会塞 null 元素
        Map<String, Object> row = rows == null ? Map.of()
                : rows.stream().filter(Objects::nonNull).findFirst().orElse(Map.of());
        Object v = row.get("bal");
        if (v == null) {
            return BigDecimal.ZERO;
        }
        return v instanceof BigDecimal ? (BigDecimal) v : new BigDecimal(v.toString());
    }
}