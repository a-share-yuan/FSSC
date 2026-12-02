package com.fssc.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.framework.org.OrgGuard;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.system.entity.SysCompany;
import com.fssc.system.entity.SysNumberRule;
import com.fssc.system.entity.SysNumberRuleSeg;
import com.fssc.system.entity.SysNumberSeq;
import com.fssc.system.mapper.SysCompanyMapper;
import com.fssc.system.mapper.SysNumberRuleMapper;
import com.fssc.system.mapper.SysNumberRuleSegMapper;
import com.fssc.system.mapper.SysNumberSeqMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 单据编号规则（sys_number_rule + sys_number_seq）。
 * <p>
 * 取号并发安全：先 UPDATE sys_number_seq SET current_val = current_val + step
 * 行锁保证唯一，影响行数为 0 时 INSERT 初始行（uk_tenant_rule_cycle 防并发重复，
 * 冲突则重试一次）。编号 = prefix + 日期 + 补零流水号；配置了段定义
 * （sys_number_rule_seg）的规则改按段拼装，无段定义的存量规则行为不变。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NumberRuleService {

    private final SysNumberRuleMapper ruleMapper;
    private final SysNumberSeqMapper seqMapper;
    private final SysNumberRuleSegMapper segMapper;
    private final SysCompanyMapper companyMapper;
    private final OrgGuard orgGuard;

    private static final Set<String> SEG_TYPES = Set.of("FIXED", "COMPANY", "DATE", "SEQ");
    private static final Set<String> RESET_CYCLES = Set.of("NONE", "DAY", "MONTH", "YEAR");

    // 规则 CRUD

    public PageResult<SysNumberRule> page(long pageNum, long pageSize, String keyword) {
        LambdaQueryWrapper<SysNumberRule> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(SysNumberRule::getRuleCode, keyword)
                    .or().like(SysNumberRule::getRuleName, keyword));
        }
        qw.orderByAsc(SysNumberRule::getId);
        Page<SysNumberRule> p = ruleMapper.selectPage(Page.of(pageNum, pageSize), qw);
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    public Long create(SysNumberRule rule) {
        long dup = ruleMapper.selectCount(new LambdaQueryWrapper<SysNumberRule>()
                .eq(SysNumberRule::getRuleCode, rule.getRuleCode()));
        if (dup > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "规则编码已存在: " + rule.getRuleCode());
        }
        rule.setId(null);
        if (rule.getSeqLength() == null) {
            rule.setSeqLength(4);
        }
        if (rule.getResetCycle() == null) {
            rule.setResetCycle("DAY");
        }
        if (rule.getStep() == null) {
            rule.setStep(1);
        }
        if (rule.getStatus() == null) {
            rule.setStatus("NORMAL");
        }
        ruleMapper.insert(rule);
        return rule.getId();
    }

    public void update(SysNumberRule rule) {
        if (ruleMapper.selectById(rule.getId()) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "规则不存在: " + rule.getId());
        }
        ruleMapper.updateById(rule);
    }

    public void enable(Long id, boolean enable) {
        SysNumberRule r = new SysNumberRule();
        r.setId(id);
        r.setStatus(enable ? "NORMAL" : "DISABLED");
        ruleMapper.updateById(r);
    }

    public void delete(Long id) {
        segMapper.hardDeleteByRuleId(id);
        ruleMapper.hardDelete(id);
    }

    // 段定义（多段引擎）：无段＝原单段逻辑；有段＝按 seg_order 拼装

    public List<SysNumberRuleSeg> segs(Long ruleId) {
        return segMapper.selectList(new LambdaQueryWrapper<SysNumberRuleSeg>()
                .eq(SysNumberRuleSeg::getRuleId, ruleId)
                .orderByAsc(SysNumberRuleSeg::getSegOrder));
    }

    /** 全量替换段定义（空列表＝清除段定义，回退单段逻辑） */
    @Transactional(rollbackFor = Exception.class)
    public void saveSegs(Long ruleId, List<SysNumberRuleSeg> segs) {
        SysNumberRule rule = ruleMapper.selectById(ruleId);
        if (rule == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "规则不存在: " + ruleId);
        }
        boolean hasSeq = false;
        if (segs != null) {
            for (SysNumberRuleSeg s : segs) {
                String type = s.getSegType();
                if (type == null || !SEG_TYPES.contains(type)) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "段类型不合法（FIXED/COMPANY/DATE/SEQ）: " + type);
                }
                if ("FIXED".equals(type) && (s.getSegValue() == null || s.getSegValue().isBlank())) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "固定值段必须填写段值");
                }
                if ("DATE".equals(type) && s.getSegValue() != null && !s.getSegValue().isBlank()) {
                    try {
                        DateTimeFormatter.ofPattern(s.getSegValue(), Locale.ROOT);
                    } catch (IllegalArgumentException e) {
                        throw new BizException(ErrorCode.PARAM_INVALID, "日期段格式不合法: " + s.getSegValue());
                    }
                }
                if ("SEQ".equals(type)) {
                    // 多枚 SEQ 段会重复消费同一流水值，拼出的号不唯一，只允许一枚
                    if (hasSeq) {
                        throw new BizException(ErrorCode.PARAM_INVALID, "流水号段只允许配置一个");
                    }
                    hasSeq = true;
                    if (s.getResetCycle() != null && !RESET_CYCLES.contains(s.getResetCycle())) {
                        throw new BizException(ErrorCode.PARAM_INVALID, "流水段重置周期不合法: " + s.getResetCycle());
                    }
                }
            }
        }
        segMapper.hardDeleteByRuleId(ruleId);
        if (segs != null) {
            int order = 1;
            for (SysNumberRuleSeg s : segs) {
                s.setId(null);
                s.setRuleId(ruleId);
                s.setSegOrder(order++);
                segMapper.insert(s);
            }
        }
    }

    // 取号

    /**
     * 按规则编码取下一个单据号（并发安全，行锁 + 唯一键）。
     * 业务侧统一走本方法，禁止手写前缀拼号。
     * 分库改造：sys_number_rule/sys_number_seq 在 master 库；REQUIRES_NEW 挂起外层
     * 可能为 image 库 事务、绑定 master 连接独立取号——外层回滚时号段已消费
     * 出现跳号，属取号服务常规可接受语义。
     */
    @FsscDataSource("master")
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public String next(String ruleCode) {
        SysNumberRule rule = ruleMapper.selectOne(new LambdaQueryWrapper<SysNumberRule>()
                .eq(SysNumberRule::getRuleCode, ruleCode));
        if (rule == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "编号规则不存在: " + ruleCode);
        }
        if ("DISABLED".equals(rule.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "编号规则已停用: " + ruleCode);
        }
        List<SysNumberRuleSeg> segs = segs(rule.getId());
        String cycleKey = cycleKey(rule);
        if (!segs.isEmpty()) {
            // 多段规则的重置周期以 SEQ 段为准（无 SEQ 段沿用规则头）；取号并发机制不变
            for (SysNumberRuleSeg s : segs) {
                if ("SEQ".equals(s.getSegType()) && s.getResetCycle() != null) {
                    cycleKey = cycleKeyOf(s.getResetCycle());
                    break;
                }
            }
        }
        long seq = incrementSeq(rule, cycleKey);
        return segs.isEmpty() ? buildNumber(rule, cycleKey, seq) : buildNumberBySegs(rule, segs, seq);
    }

    /** 计算周期键：DAY→yyyyMMdd / MONTH→yyyyMM / YEAR→yyyy / NONE→"" */
    private String cycleKey(SysNumberRule rule) {
        return cycleKeyOf(rule.getResetCycle());
    }

    private String cycleKeyOf(String cycle) {
        if (cycle == null) {
            cycle = "DAY";
        }
        LocalDate now = LocalDate.now();
        switch (cycle) {
            case "MONTH":
                return now.format(DateTimeFormatter.ofPattern("yyyyMM"));
            case "YEAR":
                return now.format(DateTimeFormatter.ofPattern("yyyy"));
            case "NONE":
                return "";
            default:
                return now.format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        }
    }

    /** 原子自增；无行则插入初始行（并发冲突重试一次） */
    private long incrementSeq(SysNumberRule rule, String cycleKey) {
        Long tenantId = TenantContext.getTenantId();
        int step = rule.getStep() == null ? 1 : rule.getStep();
        int updated = seqMapper.update(null,
                new LambdaUpdateWrapper<SysNumberSeq>()
                        .eq(SysNumberSeq::getTenantId, tenantId)
                        .eq(SysNumberSeq::getRuleCode, rule.getRuleCode())
                        .eq(SysNumberSeq::getCycleKey, cycleKey)
                        .setSql("current_val = current_val + " + step));
        if (updated == 0) {
            try {
                SysNumberSeq init = new SysNumberSeq();
                init.setTenantId(tenantId);
                init.setRuleCode(rule.getRuleCode());
                init.setCycleKey(cycleKey);
                init.setCurrentVal((long) step);
                seqMapper.insert(init);
                return step;
            } catch (Exception e) {
                // 并发插入冲突（uk_tenant_rule_cycle），重试一次自增
                int retry = seqMapper.update(null,
                        new LambdaUpdateWrapper<SysNumberSeq>()
                                .eq(SysNumberSeq::getTenantId, tenantId)
                                .eq(SysNumberSeq::getRuleCode, rule.getRuleCode())
                                .eq(SysNumberSeq::getCycleKey, cycleKey)
                                .setSql("current_val = current_val + " + step));
                if (retry == 0) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "编号取号失败: " + rule.getRuleCode());
                }
            }
        }
        SysNumberSeq cur = seqMapper.selectOne(new LambdaQueryWrapper<SysNumberSeq>()
                .eq(SysNumberSeq::getTenantId, tenantId)
                .eq(SysNumberSeq::getRuleCode, rule.getRuleCode())
                .eq(SysNumberSeq::getCycleKey, cycleKey));
        return cur == null ? step : cur.getCurrentVal();
    }

    /** 编号 = prefix + 日期(可选) + 流水号补零 */
    private String buildNumber(SysNumberRule rule, String cycleKey, long seq) {
        StringBuilder sb = new StringBuilder();
        if (rule.getPrefix() != null) {
            sb.append(rule.getPrefix());
        }
        String df = rule.getDateFormat();
        if (df != null && !df.isBlank()) {
            String datePart = cycleKey;
            // DAY 周期且日期格式非 yyyyMMdd 时按格式重算
            if ("DAY".equals(rule.getResetCycle()) && !"yyyyMMdd".equals(df)) {
                datePart = LocalDate.now().format(DateTimeFormatter.ofPattern(df, Locale.ROOT));
            }
            sb.append(datePart);
        }
        int len = rule.getSeqLength() == null ? 4 : rule.getSeqLength();
        sb.append(String.format(Locale.ROOT, "%0" + len + "d", seq));
        return sb.toString();
    }

    /** 多段拼装：FIXED字面值 / COMPANY当前公司编码 / DATE按段格式 / SEQ补零流水 */
    private String buildNumberBySegs(SysNumberRule rule, List<SysNumberRuleSeg> segs, long seq) {
        StringBuilder sb = new StringBuilder();
        for (SysNumberRuleSeg s : segs) {
            String type = s.getSegType();
            if ("FIXED".equals(type)) {
                if (s.getSegValue() != null) {
                    sb.append(s.getSegValue());
                }
            } else if ("COMPANY".equals(type)) {
                sb.append(currentCompanyCode());
            } else if ("DATE".equals(type)) {
                String df = s.getSegValue() == null || s.getSegValue().isBlank() ? "yyyyMMdd" : s.getSegValue();
                sb.append(LocalDate.now().format(DateTimeFormatter.ofPattern(df, Locale.ROOT)));
            } else if ("SEQ".equals(type)) {
                int len = s.getSeqLength() != null ? s.getSeqLength()
                        : (rule.getSeqLength() == null ? 4 : rule.getSeqLength());
                sb.append(String.format(Locale.ROOT, "%0" + len + "d", seq));
            }
        }
        return sb.toString();
    }

    /** 公司码段取当前登录公司的主数据编码；集团级账号（无公司）无法定位公司码，显式报错不静默拼空 */
    private String currentCompanyCode() {
        Long companyId = orgGuard.currentCompany();
        if (companyId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "当前账号未绑定公司，无法生成含公司码段的编号");
        }
        SysCompany c = companyMapper.selectById(companyId);
        if (c == null || c.getCompanyCode() == null || c.getCompanyCode().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "当前公司主数据缺少公司编码，无法生成含公司码段的编号");
        }
        return c.getCompanyCode();
    }
}
