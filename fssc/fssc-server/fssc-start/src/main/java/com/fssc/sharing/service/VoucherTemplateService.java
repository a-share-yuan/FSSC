package com.fssc.sharing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.sharing.entity.VoucherTemplate;
import com.fssc.sharing.entity.VoucherTemplateLine;
import com.fssc.sharing.mapper.VoucherTemplateLineMapper;
import com.fssc.sharing.mapper.VoucherTemplateMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 凭证模板管理服务：CRUD + 按来源类型和金额区间匹配最合适的模板 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoucherTemplateService {

    private final VoucherTemplateMapper voucherTemplateMapper;
    private final VoucherTemplateLineMapper voucherTemplateLineMapper;

    /** 创建模板，校验 templateCode 唯一性 */
    public Long create(VoucherTemplate tpl) {
        long dup = voucherTemplateMapper.selectCount(
                new LambdaQueryWrapper<VoucherTemplate>()
                        .eq(VoucherTemplate::getTemplateCode, tpl.getTemplateCode()));
        if (dup > 0) {
            throw new BizException(ErrorCode.DATA_ALREADY_EXISTS, "模板编码已存在: " + tpl.getTemplateCode());
        }
        tpl.setId(null);
        if (tpl.getPriority() == null) tpl.setPriority(5);
        if (tpl.getStatus() == null) tpl.setStatus("NORMAL");
        voucherTemplateMapper.insert(tpl);
        return tpl.getId();
    }

    /** 更新模板 */
    public void update(VoucherTemplate tpl) {
        VoucherTemplate exist = voucherTemplateMapper.selectById(tpl.getId());
        if (exist == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板不存在: " + tpl.getId());
        }
        // 如果修改了编码，检查唯一性
        if (tpl.getTemplateCode() != null && !tpl.getTemplateCode().equals(exist.getTemplateCode())) {
            long dup = voucherTemplateMapper.selectCount(
                    new LambdaQueryWrapper<VoucherTemplate>()
                            .eq(VoucherTemplate::getTemplateCode, tpl.getTemplateCode()));
            if (dup > 0) {
                throw new BizException(ErrorCode.DATA_ALREADY_EXISTS, "模板编码已存在: " + tpl.getTemplateCode());
            }
        }
        voucherTemplateMapper.updateById(tpl);
    }

    /** 删除模板 */
    public void delete(Long id) {
        VoucherTemplate exist = voucherTemplateMapper.selectById(id);
        if (exist == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板不存在: " + id);
        }
        // 逻辑删行仍占用 template_code，会把「删除后重建同码模板」变成 1062；退场时改写为历史态让码位可用
        String code = exist.getTemplateCode();
        if (code != null && !code.contains("#")) {
            exist.setTemplateCode(code + "#" + exist.getId());
            voucherTemplateMapper.updateById(exist);
        }
        voucherTemplateMapper.deleteById(id);
        // 行定义随模板退场（物理删，行表无软删）
        voucherTemplateLineMapper.delete(
                new LambdaQueryWrapper<VoucherTemplateLine>().eq(VoucherTemplateLine::getTemplateId, id));
    }

    /** 模板行定义查询（按行号升序）；空列表＝该模板走原单借贷科目对路径 */
    public List<VoucherTemplateLine> listLines(Long templateId) {
        return voucherTemplateLineMapper.selectList(
                new LambdaQueryWrapper<VoucherTemplateLine>()
                        .eq(VoucherTemplateLine::getTemplateId, templateId)
                        .orderByAsc(VoucherTemplateLine::getLineNo));
    }

    /**
     * 行定义整表重存（先物理删后插＋重编行号）。
     * 清空全部行并保存＝回到单借贷科目对兜底路径（存量模板默认态）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveLines(Long templateId, List<VoucherTemplateLine> lines) {
        if (voucherTemplateMapper.selectById(templateId) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板不存在: " + templateId);
        }
        List<VoucherTemplateLine> rows = lines == null ? new ArrayList<>() : lines;
        for (VoucherTemplateLine l : rows) {
            validateLine(l);
        }
        voucherTemplateLineMapper.delete(
                new LambdaQueryWrapper<VoucherTemplateLine>().eq(VoucherTemplateLine::getTemplateId, templateId));
        int no = 1;
        LocalDateTime now = LocalDateTime.now();
        for (VoucherTemplateLine l : rows) {
            l.setId(null);
            l.setTemplateId(templateId);
            l.setTenantId(TenantContext.getTenantId());
            l.setLineNo(no++);
            l.setCreateTime(now);
            voucherTemplateLineMapper.insert(l);
        }
    }

    /** 行合法性：方向/来源二值、科目与金额表达式非空、固定比例可解析且非负（生成侧同口径再校验一次） */
    private void validateLine(VoucherTemplateLine l) {
        if (!"D".equals(l.getDirection()) && !"C".equals(l.getDirection())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板行借贷方向必须为 D（借）或 C（贷）");
        }
        if (!"FIXED".equals(l.getSubjectSource()) && !"FIELD".equals(l.getSubjectSource())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板行科目来源必须为 FIXED（固定编码）或 FIELD（单据字段）");
        }
        if (l.getSubjectValue() == null || l.getSubjectValue().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板行科目编码/字段名不能为空");
        }
        if (!"FIXED_RATIO".equals(l.getAmountSource()) && !"FIELD".equals(l.getAmountSource())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板行金额来源必须为 FIXED_RATIO（固定比例）或 FIELD（单据金额字段）");
        }
        if (l.getAmountExpr() == null || l.getAmountExpr().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模板行金额比例/字段名不能为空");
        }
        if ("FIXED_RATIO".equals(l.getAmountSource())) {
            BigDecimal ratio;
            try {
                ratio = new BigDecimal(l.getAmountExpr().trim());
            } catch (NumberFormatException ex) {
                throw new BizException(ErrorCode.PARAM_INVALID, "模板行固定比例不是合法数值: " + l.getAmountExpr());
            }
            if (ratio.signum() < 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "模板行固定比例不能为负: " + l.getAmountExpr());
            }
        }
    }

    /** 按ID查询 */
    public VoucherTemplate getById(Long id) {
        return voucherTemplateMapper.selectById(id);
    }

    /** 分页查询 */
    public PageResult<VoucherTemplate> page(PageQuery q, String keyword, String sourceType, String status) {
        LambdaQueryWrapper<VoucherTemplate> w = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            w.and(x -> x.like(VoucherTemplate::getTemplateName, keyword)
                    .or().like(VoucherTemplate::getTemplateCode, keyword));
        }
        if (sourceType != null && !sourceType.isBlank()) {
            w.eq(VoucherTemplate::getSourceType, sourceType);
        }
        if (status != null && !status.isBlank()) {
            w.eq(VoucherTemplate::getStatus, status);
        }
        w.orderByAsc(VoucherTemplate::getPriority).orderByDesc(VoucherTemplate::getId);
        Page<VoucherTemplate> p = voucherTemplateMapper.selectPage(
                Page.of(q.getPageNum(), q.getPageSize()), w);
        return PageResult.of(p.getRecords(), p.getTotal(), q.getPageNum(), q.getPageSize());
    }

    /** 按来源类型查询启用的模板列表 */
    public List<VoucherTemplate> listBySourceType(String sourceType) {
        return voucherTemplateMapper.selectList(
                new LambdaQueryWrapper<VoucherTemplate>()
                        .eq(VoucherTemplate::getSourceType, sourceType)
                        .eq(VoucherTemplate::getStatus, "NORMAL")
                        .orderByAsc(VoucherTemplate::getPriority));
    }

    /**
     * 按来源类型和金额解析匹配模板。
     * 匹配规则：sourceType 精确匹配，金额在 [amountMin, amountMax] 区间内。
     * 返回 priority 最小的匹配模板，无匹配返回 null。
     */
    public VoucherTemplate resolveTemplate(String sourceType, BigDecimal amount) {
        List<VoucherTemplate> templates = voucherTemplateMapper.selectList(
                new LambdaQueryWrapper<VoucherTemplate>()
                        .eq(VoucherTemplate::getSourceType, sourceType)
                        .eq(VoucherTemplate::getStatus, "NORMAL")
                        .orderByAsc(VoucherTemplate::getAmountMin));
        for (VoucherTemplate t : templates) {
            if (amount == null) {
                return t;
            }
            BigDecimal min = t.getAmountMin() == null ? BigDecimal.ZERO : t.getAmountMin();
            BigDecimal max = t.getAmountMax();
            if (amount.compareTo(min) >= 0 && (max == null || amount.compareTo(max) <= 0)) {
                return t;
            }
        }
        return null;
    }
}