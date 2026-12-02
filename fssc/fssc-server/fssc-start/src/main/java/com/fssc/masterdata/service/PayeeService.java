package com.fssc.masterdata.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.audit.service.AuditTrailService;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.util.AssertUtil;
import com.fssc.masterdata.entity.MdPayee;
import com.fssc.masterdata.mapper.MdPayeeMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 主数据 Payee 服务（带 tenant_id，租户拦截器自动隔离） */
@Service
@RequiredArgsConstructor
public class PayeeService {

    private final MdPayeeMapper mapper;
    /** 审计扩面（D 类）：付款账户变更记录 */
    private final AuditTrailService auditTrailService;

    public PageResult<MdPayee> page(long pageNum, long pageSize, String keyword) {
        LambdaQueryWrapper<MdPayee> qw = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            qw.and(w -> w.like(MdPayee::getPayeeName, keyword).or().like(MdPayee::getBankAccount, keyword));
        }
        qw.orderByDesc(MdPayee::getId);
        Page<MdPayee> p = mapper.selectPage(Page.of(pageNum, pageSize), qw);
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    public Long create(MdPayee e) {
        e.setId(null);
        if (e.getStatus() == null) {
            e.setStatus("NORMAL");
        }
        mapper.insert(e);
        return e.getId();
    }

    /**
     * 审计扩面（D 类·付款账户变更）：原先采集旧值，**仅当银行账户/开户行实际变化时**记录
     * （规则：before/after 只含本次实际变化字段；取不到旧实体则不写、不伪造）。
     */
    public void update(MdPayee e) {
        MdPayee old = e.getId() == null ? null : mapper.selectById(e.getId());
        mapper.updateById(e);
        if (old == null) {
            return;
        }
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        if (e.getBankAccount() != null && !Objects.equals(old.getBankAccount(), e.getBankAccount())) {
            before.put("bankAccount", old.getBankAccount());
            after.put("bankAccount", e.getBankAccount());
        }
        if (e.getBankName() != null && !Objects.equals(old.getBankName(), e.getBankName())) {
            before.put("bankName", old.getBankName());
            after.put("bankName", e.getBankName());
        }
        if (before.isEmpty()) {
            return; // 本次未改银行账户字段，不写无意义审计
        }
        auditTrailService.recordUpdate("PAYEE", e.getId(), old.getPayeeName(), "md_payee",
                String.valueOf(e.getId()), before, after, "付款方银行账户变更");
    }

    public void enable(Long id, boolean enable) {
        MdPayee u = new MdPayee();
        u.setId(id);
        u.setStatus(enable ? "NORMAL" : "DISABLED");
        mapper.updateById(u);
    }

    public void delete(Long id) {
        mapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 个人中心收款信息自助。
    // 个人收款账户＝md_payee 的 EMPLOYEE 行、ref_id=用户ID——与付款一致性校验
    // （PayBatchService 按 payeeType+refId 核对账号）同一判据，不另立账户表。
    // 归属一律由服务端按登录人强制赋值/校验，客户端带来的 payeeType/refId 不作数。
    // ------------------------------------------------------------------

    /** 本人名下收款账户清单（默认账户优先，其余按登记先后倒序） */
    public List<MdPayee> mine(Long userId) {
        return mapper.selectList(new LambdaQueryWrapper<MdPayee>()
                .eq(MdPayee::getPayeeType, "EMPLOYEE")
                .eq(MdPayee::getRefId, userId)
                .orderByDesc(MdPayee::getIsDefault)
                .orderByDesc(MdPayee::getId));
    }

    /** 自助新增本人收款账户 */
    public Long createMine(MdPayee e, Long userId, String realName) {
        validateMineFields(e);
        long dup = mapper.selectCount(new LambdaQueryWrapper<MdPayee>()
                .eq(MdPayee::getPayeeType, "EMPLOYEE")
                .eq(MdPayee::getRefId, userId)
                .eq(MdPayee::getBankAccount, e.getBankAccount()));
        AssertUtil.isTrue(dup == 0, ErrorCode.PARAM_INVALID, "该银行账号已在您名下登记，请勿重复添加");
        e.setId(null);
        e.setPayeeType("EMPLOYEE");
        e.setRefId(userId);
        if (!StringUtils.hasText(e.getPayeeName())) {
            e.setPayeeName(realName);
        }
        e.setAccountType("PRIVATE");
        if (!StringUtils.hasText(e.getCurrencyCode())) {
            e.setCurrencyCode("CNY");
        }
        // 默认位/状态不开放自助变更，避免个人通道把付款默认账户改掉
        e.setIsDefault(0);
        e.setStatus("NORMAL");
        return create(e);
    }

    /** 自助修改本人收款账户：先验归属，再只放行收款信息字段（归属/状态/默认位不可经此通道变更） */
    public void updateMine(MdPayee e, Long userId) {
        AssertUtil.notNull(e.getId(), ErrorCode.PARAM_INVALID, "缺少账户ID");
        MdPayee old = mapper.selectById(e.getId());
        AssertUtil.notNull(old, ErrorCode.NOT_FOUND, "收款账户不存在或已删除");
        AssertUtil.isTrue("EMPLOYEE".equals(old.getPayeeType()) && userId.equals(old.getRefId()),
                ErrorCode.PERMISSION_DENIED, "只能维护本人名下的收款账户");
        validateMineFields(e);
        // 同账号重复登记校验（排除自身）
        long dup = mapper.selectCount(new LambdaQueryWrapper<MdPayee>()
                .eq(MdPayee::getPayeeType, "EMPLOYEE")
                .eq(MdPayee::getRefId, userId)
                .eq(MdPayee::getBankAccount, e.getBankAccount())
                .ne(MdPayee::getId, old.getId()));
        AssertUtil.isTrue(dup == 0, ErrorCode.PARAM_INVALID, "该银行账号已在您名下登记，请勿重复添加");
        MdPayee u = new MdPayee();
        u.setId(old.getId());
        u.setPayeeName(e.getPayeeName());
        u.setBankName(e.getBankName());
        u.setBankBranch(e.getBankBranch());
        u.setBankAccount(e.getBankAccount());
        // updateById 跳过 null 字段：联行号清空时以空串落库，否则"删掉联行号"保存后仍是旧值
        u.setBankCode(e.getBankCode() == null ? "" : e.getBankCode());
        u.setRemark(e.getRemark());
        // 复用既有更新通道：银行账号/开户行实际变化时自动写审计轨迹
        update(u);
    }

    /** 字段规则与管理端银行账户（MdBankAccount）一致：户名/开户行/账号必填，联行号选填、填则 12 位 */
    private void validateMineFields(MdPayee e) {
        AssertUtil.notBlank(e.getPayeeName(), ErrorCode.PARAM_INVALID, "请输入开户名");
        AssertUtil.notBlank(e.getBankName(), ErrorCode.PARAM_INVALID, "请输入开户行");
        AssertUtil.notBlank(e.getBankAccount(), ErrorCode.PARAM_INVALID, "请输入银行账号");
        e.setBankAccount(e.getBankAccount().trim());
        AssertUtil.isTrue(e.getBankAccount().matches("\\d{6,30}"), ErrorCode.PARAM_INVALID, "银行账号应为 6-30 位数字");
        if (StringUtils.hasText(e.getBankCode())) {
            e.setBankCode(e.getBankCode().trim());
            AssertUtil.isTrue(e.getBankCode().matches("\\d{12}"), ErrorCode.PARAM_INVALID, "联行号应为 12 位数字");
        } else {
            e.setBankCode(null);
        }
    }
}
