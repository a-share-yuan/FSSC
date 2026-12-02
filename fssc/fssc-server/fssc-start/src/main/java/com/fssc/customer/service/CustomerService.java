package com.fssc.customer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;
import org.springframework.transaction.annotation.Transactional;
import com.fssc.common.core.PageResult;
import com.fssc.common.util.AssertUtil;
import com.fssc.common.util.StrUtil;
import com.fssc.customer.entity.CrmCustomer;
import com.fssc.customer.mapper.CrmCustomerMapper;
import com.fssc.masterdata.entity.MdSupplier;
import com.fssc.masterdata.mapper.MdSupplierMapper;
import com.fssc.framework.security.UserContext;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.system.service.NumberRuleService;
import com.fssc.workflow.service.WfEngineFacade;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 客户/往来单位服务（带 tenant_id，租户拦截器自动隔离）。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerService {

    /**
     * 关键字过滤的第四臂＝供应商侧联查。影子行的联系人已不再落 crm 列（清历史后全空），
     * 不要让「按联系人姓名/电话/地址搜客户」这条既有手感在清列那天静默失效。
     * 参数一律走 {0} 占位（不要拼接用户输入）；两侧都锁自家 tenant_id，不依赖拦截器是否会下推进子查询。
     */
    private static final String SUPPLIER_CONTACT_EXISTS =
            "exists (select 1 from md_supplier ms where ms.del_flag = 0"
                    + " and ms.tenant_id = crm_customer.tenant_id"
                    + " and ms.supplier_code = crm_customer.customer_code"
                    + " and (ms.contact_name like concat('%', {0}, '%')"
                    + " or ms.contact_phone like concat('%', {0}, '%')"
                    + " or ms.address like concat('%', {0}, '%')))";

    private final CrmCustomerMapper mapper;
    private final WfEngineFacade wfEngineFacade;
    private final NumberRuleService numberRuleService;
    private final MdSupplierMapper supplierMapper;

    public PageResult<CrmCustomer> page(long pn, long ps, String kw, String status) {
        LambdaQueryWrapper<CrmCustomer> qw = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            qw.eq(CrmCustomer::getStatus, status.trim());
        }
        if (StringUtils.hasText(kw)) {
            qw.and(w -> w.like(CrmCustomer::getCustomerCode, kw)
                    .or().like(CrmCustomer::getCustomerName, kw)
                    .or().like(CrmCustomer::getContactName, kw)
                    .or().apply(SUPPLIER_CONTACT_EXISTS, kw));
        }
        qw.orderByDesc(CrmCustomer::getId);
        Page<CrmCustomer> p = mapper.selectPage(Page.of(pn, ps), qw);
        fillContactFromSupplier(p.getRecords());
        return PageResult.of(p.getRecords(), p.getTotal(), pn, ps);
    }

    public Long create(CrmCustomer e) {
        AssertUtil.notBlank(e.getCustomerName(), ErrorCode.PARAM_INVALID, "客户名称必填");
        AssertUtil.notBlank(e.getCustomerType(), ErrorCode.PARAM_INVALID, "往来类型必填");
        // 名称/税号先规范化再存：全角空格、首尾空白会让「同一客户」在库里变成两条（D-G3-18）
        e.setCustomerName(normalizeName(e.getCustomerName()));
        e.setTaxNo(normalizeTaxNo(e.getTaxNo()));
        // 税号＝档案法定唯一标识，租户内查重（供应商侧早有同规则，客户侧原先漏了）
        assertTaxUnique(e.getTaxNo(), null);
        // 客户编码＝系统取号（Q1 规则：人工只读），杜绝空编码/重复编码建档
        if (StrUtil.isBlank(e.getCustomerCode())) {
            e.setCustomerCode(numberRuleService.next("CRM_CUSTOMER"));
        } else {
            assertCodeUnique(e.getCustomerCode(), null);
        }
        e.setId(null);
        // 客户"未核准/核准/禁用"状态位：建档即 PENDING，核准走 approve()
        if (e.getStatus() == null || "NORMAL".equals(e.getStatus())) e.setStatus("PENDING");
        e.setTenantId(TenantContext.getTenantId());
        mapper.insert(e);
        // 审批流已停用，建档即 PENDING 状态位，核准走 approve() 翻转
        return e.getId();
    }

    /** 当前登录用户（未登录返回 null，审批按候选组角色派单） */
    private Long userId() {
        return UserContext.get() == null ? null : UserContext.get().getUserId();
    }

    public void update(CrmCustomer e) {
        AssertUtil.notBlank(e.getCustomerName(), ErrorCode.PARAM_INVALID, "客户名称必填");
        e.setCustomerName(normalizeName(e.getCustomerName()));
        e.setTaxNo(normalizeTaxNo(e.getTaxNo()));
        assertTaxUnique(e.getTaxNo(), e.getId());
        if (StrUtil.isNotBlank(e.getCustomerCode())) {
            assertCodeUnique(e.getCustomerCode(), e.getId());
        }
        mapper.updateById(e);
    }

    /**
     * 严格解析往来单位：只认<b>已有档案</b>，任何情况下都不新建。
     *
     * 解析顺序：客户ID → 税号 → 名称（唯一命中）。命中多条视为歧义直接报错，
     * 不再用 {@code limit 1} 静默挑一条（另一条会变成永远收不到款的孤儿档案）。</p>
     *
     * @return 命中的档案；名称为空或查无此档返回 null（由调用方决定报错文案）
     */
    public CrmCustomer resolveStrict(Long customerId, String taxNo, String name) {
        if (customerId != null) {
            CrmCustomer c = mapper.selectById(customerId);
            if (c == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "客户档案不存在: id=" + customerId);
            }
            return c;
        }
        String tax = normalizeTaxNo(taxNo);
        if (StrUtil.isNotBlank(tax)) {
            CrmCustomer c = mapper.selectOne(new LambdaQueryWrapper<CrmCustomer>()
                    .eq(CrmCustomer::getTaxNo, tax)
                    .orderByAsc(CrmCustomer::getId)
                    .last("LIMIT 1"));
            if (c != null) return c;
        }
        String n = normalizeName(name);
        if (StrUtil.isBlank(n)) return null;
        List<CrmCustomer> hits = mapper.selectList(new LambdaQueryWrapper<CrmCustomer>()
                .eq(CrmCustomer::getCustomerName, n));
        if (hits.size() == 1) return hits.get(0);
        if (hits.size() > 1) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "客户名称「" + n + "」命中 " + hits.size() + " 条档案，请按税号或客户编码指定具体档案");
        }
        return null;
    }

    /**
     * 供应商主数据 → 往来单位档案（幂等；建档的唯一入口之一）。
     *
     * <p>去重顺序：税号 → 客户编码（沿用 supplier_code）→ 新建。税号缺失时才退回编码去重。
     * 旧版由「往来单位候选」GET 接口按需调用，等于查询接口在写主数据；现改为
     * 供应商核准（{@code SupplierService#approve}）或管理员同步接口显式触发。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public CrmCustomer ensureArchiveFromSupplier(MdSupplier s) {
        if (s == null) return null;
        Long tenantId = TenantContext.getTenantId();
        if (tenantId == null) return null;
        String tax = normalizeTaxNo(s.getTaxNo());
        if (StrUtil.isNotBlank(tax)) {
            CrmCustomer byTax = mapper.selectOne(new LambdaQueryWrapper<CrmCustomer>()
                    .eq(CrmCustomer::getTenantId, tenantId)
                    .eq(CrmCustomer::getTaxNo, tax)
                    .last("LIMIT 1"));
            if (byTax != null) return byTax;
        }
        String code = StrUtil.isBlank(s.getSupplierCode()) ? null : s.getSupplierCode().trim();
        if (code != null) {
            CrmCustomer byCode = mapper.selectOne(new LambdaQueryWrapper<CrmCustomer>()
                    .eq(CrmCustomer::getTenantId, tenantId)
                    .eq(CrmCustomer::getCustomerCode, code)
                    .last("LIMIT 1"));
            if (byCode != null) {
                // 老影子档没有税号：顺手补上，后续开票就能按税号命中
                if (StrUtil.isBlank(byCode.getTaxNo()) && StrUtil.isNotBlank(tax)) {
                    CrmCustomer upd = new CrmCustomer();
                    upd.setId(byCode.getId());
                    upd.setTaxNo(tax);
                    mapper.updateById(upd);
                }
                return byCode;
            }
        }
        CrmCustomer c = new CrmCustomer();
        c.setTenantId(tenantId);
        c.setCustomerCode(code != null ? code : numberRuleService.next("CRM_CUSTOMER"));
        c.setCustomerName(normalizeName(StrUtil.isBlank(s.getSupplierName()) ? code : s.getSupplierName()));
        c.setTaxNo(tax);
        c.setCustomerType("SUPPLIER");
        // 供应商主数据本身已过审，往来单位侧不再二次核准
        c.setStatus("ACTIVE");
        c.setRemark("由供应商主数据同步建档（客户档案唯一入口）");
        mapper.insert(c);
        log.info("[客户档案] 供应商 {} 同步建档为往来单位 customer_id={}", c.getCustomerCode(), c.getId());
        return c;
    }

    /** 可选档校验：未核准(PENDING)/停用(DISABLED)的档案不允许被业务单据引用。 */
    public CrmCustomer requireSelectable(CrmCustomer c) {
        if (c == null) return null;
        // 历史口径并存：手工建档核准后是 ACTIVE，enable() 开关写的是 NORMAL/DISABLED。
        // 二者都算"可用"，只有 PENDING（待核准）与 DISABLED（停用）不可被单据引用。
        String st = c.getStatus() == null ? "" : c.getStatus().trim().toUpperCase();
        if (!"ACTIVE".equals(st) && !"NORMAL".equals(st)) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "客户档案「" + c.getCustomerName() + "」状态为 " + c.getStatus() + "，需先核准后才能被单据引用");
        }
        return c;
    }

    /** 名称规范化：去首尾空白、全角空格转半角、连续空白压一个（保留词间空格，如「ABB (中国)」）。 */
    public static String normalizeName(String name) {
        if (name == null) return null;
        String s = name.replace('\u3000', ' ').replace('\u00A0', ' ').trim();
        return s.replaceAll("\\s{2,}", " ");
    }

    /** 税号规范化：去所有空白、转大写（统一社会信用代码末位可能是字母）。 */
    public static String normalizeTaxNo(String taxNo) {
        if (taxNo == null) return null;
        String s = taxNo.replaceAll("\\s+", "").toUpperCase();
        return s.isEmpty() ? null : s;
    }

    /** 税号租户内唯一（不含自身）；选填字段留空不查重。 */
    private void assertTaxUnique(String taxNo, Long selfId) {
        String tax = normalizeTaxNo(taxNo);
        if (StrUtil.isBlank(tax)) return;
        Long n = mapper.selectCount(new LambdaQueryWrapper<CrmCustomer>()
                .eq(CrmCustomer::getTaxNo, tax)
                .ne(selfId != null, CrmCustomer::getId, selfId));
        AssertUtil.isTrue(n == null || n == 0, ErrorCode.DATA_ALREADY_EXISTS,
                "税号已被其他客户档案占用: " + tax + "（请直接使用该档案，勿重复建档）");
    }

    /** 编码唯一性：租户拦截器已隔离 tenant_id，故按当前租户查重即可 */
    private void assertCodeUnique(String code, Long selfId) {
        Long n = mapper.selectCount(new LambdaQueryWrapper<CrmCustomer>()
                .eq(CrmCustomer::getCustomerCode, code)
                .ne(selfId != null, CrmCustomer::getId, selfId));
        AssertUtil.isTrue(n == null || n == 0, ErrorCode.DATA_ALREADY_EXISTS, "客户编码已存在: " + code);
    }

    public void delete(Long id) {
        mapper.deleteById(id);
    }

    public void enable(Long id, boolean enable) {
        CrmCustomer u = new CrmCustomer();
        u.setId(id);
        u.setStatus(enable ? "NORMAL" : "DISABLED");
        mapper.updateById(u);
    }
    /** 状态位核准：PENDING→ACTIVE（去重） */
    @Transactional(rollbackFor = Exception.class)
    public void approve(Long id) {
        CrmCustomer cust = mapper.selectById(id);
        if (cust == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "客户不存在: " + id);
        }
        if ("ACTIVE".equals(cust.getStatus())) return;
        CrmCustomer upd = new CrmCustomer();
        upd.setId(id);
        upd.setStatus("ACTIVE");
        mapper.updateById(upd);
    }

    /**
     * 供应商影子行的联系人三列（contactName/contactPhone/address）按编码回查 md_supplier 补齐。
     * crm_customer 建档不再拷这三列（同编码 51 行三列逐值全同＝纯冗余；该数为现盘快照，库可被整体重建⇒以现盘为准），出参规则保持不变，界面「带出联系人」照旧。
     * 每页只发一条 IN 查询（客户下拉每页都走这里，不要逐行回查）；只填空缺，人工在客户档案上改过的值不覆盖。
     * 关键字侧另有第四臂＝SUPPLIER_CONTACT_EXISTS 联查供应商侧三列，影子行清空后按 联系人/电话/地址 仍搜得到。
     */
    private void fillContactFromSupplier(List<CrmCustomer> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<String> codes = new LinkedHashSet<>();
        for (CrmCustomer c : rows) {
            boolean anyBlank = StrUtil.isBlank(c.getContactName())
                    || StrUtil.isBlank(c.getContactPhone())
                    || StrUtil.isBlank(c.getAddress());
            if (anyBlank && StrUtil.isNotBlank(c.getCustomerCode())) {
                codes.add(c.getCustomerCode().trim());
            }
        }
        if (codes.isEmpty()) {
            return;
        }
        Map<String, MdSupplier> byCode = supplierMapper.selectList(new LambdaQueryWrapper<MdSupplier>()
                        .in(MdSupplier::getSupplierCode, codes))
                .stream()
                .filter(s -> s.getSupplierCode() != null)
                .collect(Collectors.toMap(s -> s.getSupplierCode().trim(), s -> s, (a, b) -> a));
        for (CrmCustomer c : rows) {
            MdSupplier s = c.getCustomerCode() == null ? null : byCode.get(c.getCustomerCode().trim());
            if (s == null) {
                continue;
            }
            if (StrUtil.isBlank(c.getContactName())) {
                c.setContactName(s.getContactName());
            }
            if (StrUtil.isBlank(c.getContactPhone())) {
                c.setContactPhone(s.getContactPhone());
            }
            if (StrUtil.isBlank(c.getAddress())) {
                c.setAddress(s.getAddress());
            }
        }
    }
}
