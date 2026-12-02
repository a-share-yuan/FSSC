package com.fssc.masterdata.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.masterdata.entity.MdFormConfig;
import com.fssc.masterdata.entity.MdFormConfigVersion;
import com.fssc.masterdata.mapper.MdFormConfigMapper;
import com.fssc.masterdata.mapper.MdFormConfigVersionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 表单配置发布与版本化（OPT-18）。
 *
 * <p><b>唯一生效点</b>：md_form_config 没有草稿态，保存即生效（运行时
 * {@code FormBillService.requireConfig} 只认 status=NORMAL 的当前行）。
 * 因此新增/修改/回滚全部收敛到 {@link #publish}：写当前行＋追加一版快照，
 * 不存在第二套生效机制。回滚不是把旧版指针拨回去，而是以旧版内容重新发布，
 * 历史链保持只追加（回滚本身也留一版，事后可追溯谁在何时回滚到哪版）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormConfigService {

    private final MdFormConfigMapper configMapper;
    private final MdFormConfigVersionMapper versionMapper;

    /**
     * 发布表单配置（新增或更新），启用态下追加版本快照。
     *
     * @return 配置ID
     */
    @Transactional(rollbackFor = Exception.class)
    public Long publish(MdFormConfig cfg) {
        if (cfg == null || !StringUtils.hasText(cfg.getFormCode())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "表单编码不能为空");
        }
        if (cfg.getId() == null) {
            configMapper.insert(cfg);
        } else {
            configMapper.updateById(cfg);
        }
        // 快照取落库后的行：updateById 忽略 null 列，入参未带的列以库中现值为准；
        // 新增时 status 由库默认值补 NORMAL，也要以落库行为准
        MdFormConfig persisted = configMapper.selectById(cfg.getId());
        if (persisted != null && isActive(persisted.getStatus())) {
            snapshot(persisted);
        }
        return cfg.getId();
    }

    /** 历史版本分页（新版在前） */
    public PageResult<MdFormConfigVersion> versions(Long configId, PageQuery q) {
        Page<MdFormConfigVersion> p = versionMapper.selectPage(
                Page.of(q.getPageNum(), q.getPageSize()),
                new LambdaQueryWrapper<MdFormConfigVersion>()
                        .eq(MdFormConfigVersion::getConfigId, configId)
                        .orderByDesc(MdFormConfigVersion::getVersion));
        return PageResult.of(p.getRecords(), p.getTotal(), q.getPageNum(), q.getPageSize());
    }

    /**
     * 回滚到指定历史版本：以旧版 config_json 走同一发布点重新发布。
     *
     * @return 回滚发布产生的新版本号
     */
    @Transactional(rollbackFor = Exception.class)
    public Integer rollback(Long configId, Long versionId) {
        MdFormConfig cfg = configMapper.selectById(configId);
        if (cfg == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "表单配置不存在：" + configId);
        }
        MdFormConfigVersion ver = versionMapper.selectById(versionId);
        // 租户条件由 MP 拦截器叠加，跨租户的 versionId 在此查不到；再校验归属防同租户内串配置
        if (ver == null || !Objects.equals(ver.getConfigId(), configId)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "历史版本不存在或不属于该表单配置");
        }
        cfg.setConfigJson(ver.getConfigJson());
        publish(cfg);
        MdFormConfigVersion latest = latestVersion(configId);
        log.info("[form-config] 回滚发布 config={} 源版本=v{} 新版本=v{}",
                configId, ver.getVersion(), latest == null ? null : latest.getVersion());
        return latest == null ? null : latest.getVersion();
    }

    // 内部

    private void snapshot(MdFormConfig persisted) {
        MdFormConfigVersion latest = latestVersion(persisted.getId());
        int next = latest == null ? 1 : latest.getVersion() + 1;
        LoginUser u = UserContext.get();
        MdFormConfigVersion v = new MdFormConfigVersion();
        v.setConfigId(persisted.getId());
        v.setVersion(next);
        v.setConfigJson(persisted.getConfigJson());
        v.setPublishTime(LocalDateTime.now());
        v.setOperator(u != null && u.getUsername() != null ? u.getUsername() : "system");
        versionMapper.insert(v);
    }

    private MdFormConfigVersion latestVersion(Long configId) {
        return versionMapper.selectOne(new LambdaQueryWrapper<MdFormConfigVersion>()
                .eq(MdFormConfigVersion::getConfigId, configId)
                .orderByDesc(MdFormConfigVersion::getVersion)
                .last("LIMIT 1"));
    }

    /** 与运行时 requireConfig 同口径：NORMAL（含建表默认值）即启用 */
    private boolean isActive(String status) {
        return status == null || status.isBlank() || "NORMAL".equalsIgnoreCase(status);
    }
}