package com.fssc.masterdata.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.common.exception.BizException;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.masterdata.entity.MdFundProject;
import com.fssc.masterdata.entity.MdFundProjectMap;
import com.fssc.masterdata.mapper.MdFundProjectMapper;
import com.fssc.masterdata.mapper.MdFundProjectMapMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 资金计划项目＋公司×业务类型映射 CRUD。
 * 路径并入配置类统一前缀 /api/tenant/masterdata/config/{type}/...（与 MasterConfigController 同形态）；
 * 独立成文件是因为两张表是资金计划域新增主数据，不与既有配置类型共用端点。
 * 编码唯一性走服务侧查重（表带 del_flag 软删，库级唯一键会把「删除后重建同码」变成 1062）。
 */
@RestController
@RequestMapping("/api/tenant/masterdata/config")
@RequiredArgsConstructor
public class MdFundProjectController {

    private final MdFundProjectMapper fundProjectMapper;
    private final MdFundProjectMapMapper fundProjectMapMapper;

    // 资金计划项目

    /** 启用项目选项：资金计划明细行下拉依赖，登录租户用户即可读（同 itemBudgetMap/options 口径） */
    @GetMapping("/fundProject/options")
    public Result<List<MdFundProject>> fundProjectOptions() {
        return Result.success(fundProjectMapper.selectList(
                new LambdaQueryWrapper<MdFundProject>()
                        .eq(MdFundProject::getStatus, "NORMAL")
                        .orderByAsc(MdFundProject::getProjectCode)));
    }

    @RequiresPerm("md:fundproject:list")
    @GetMapping("/fundProject/page")
    public Result<PageResult<MdFundProject>> fundProjectPage(PageQuery q, String keyword) {
        LambdaQueryWrapper<MdFundProject> w = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            w.and(x -> x.like(MdFundProject::getProjectCode, keyword)
                    .or().like(MdFundProject::getProjectName, keyword));
        }
        w.orderByDesc(MdFundProject::getId);
        Page<MdFundProject> p = fundProjectMapper.selectPage(Page.of(q.getPageNum(), q.getPageSize()), w);
        return Result.success(PageResult.of(p.getRecords(), p.getTotal(), q.getPageNum(), q.getPageSize()));
    }

    @RequiresPerm("md:fundproject:create")
    @OperLog(module = "MD_CONFIG", operType = "INSERT", desc = "新增资金计划项目")
    @PostMapping("/fundProject/create")
    public Result<Long> fundProjectCreate(@RequestBody MdFundProject entity) {
        assertProjectCodeUnique(entity.getProjectCode(), null);
        if (entity.getDirection() == null || entity.getDirection().isBlank()) entity.setDirection("OUT");
        if (entity.getStatus() == null || entity.getStatus().isBlank()) entity.setStatus("NORMAL");
        entity.setId(null);
        fundProjectMapper.insert(entity);
        return Result.success(entity.getId());
    }

    @RequiresPerm("md:fundproject:update")
    @OperLog(module = "MD_CONFIG", operType = "UPDATE", desc = "更新资金计划项目")
    @PostMapping("/fundProject/update")
    public Result<Void> fundProjectUpdate(@RequestBody MdFundProject entity) {
        if (entity.getId() == null || fundProjectMapper.selectById(entity.getId()) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "资金计划项目不存在: " + entity.getId());
        }
        assertProjectCodeUnique(entity.getProjectCode(), entity.getId());
        fundProjectMapper.updateById(entity);
        return Result.success();
    }

    @RequiresPerm("md:fundproject:delete")
    @OperLog(module = "MD_CONFIG", operType = "DELETE", desc = "删除资金计划项目")
    @PostMapping("/fundProject/{id}/delete")
    public Result<Void> fundProjectDelete(@PathVariable Long id) {
        long used = fundProjectMapMapper.selectCount(
                new LambdaQueryWrapper<MdFundProjectMap>().eq(MdFundProjectMap::getFundProjectId, id));
        if (used > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该项目已被公司映射引用，请先删除映射再删除项目");
        }
        fundProjectMapper.deleteById(id);
        return Result.success();
    }

    private void assertProjectCodeUnique(String code, Long excludeId) {
        if (code == null || code.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "项目编码不能为空");
        }
        LambdaQueryWrapper<MdFundProject> w = new LambdaQueryWrapper<MdFundProject>()
                .eq(MdFundProject::getProjectCode, code);
        if (excludeId != null) w.ne(MdFundProject::getId, excludeId);
        if (fundProjectMapper.selectCount(w) > 0) {
            throw new BizException(ErrorCode.DATA_ALREADY_EXISTS, "项目编码已存在: " + code);
        }
    }

    // 公司×业务类型→资金计划项目映射

    @RequiresPerm("md:fundprojectmap:list")
    @GetMapping("/fundProjectMap/page")
    public Result<PageResult<MdFundProjectMap>> fundProjectMapPage(PageQuery q, String keyword) {
        LambdaQueryWrapper<MdFundProjectMap> w = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            w.and(x -> x.like(MdFundProjectMap::getCompanyName, keyword)
                    .or().like(MdFundProjectMap::getFundProjectName, keyword));
        }
        w.orderByDesc(MdFundProjectMap::getId);
        Page<MdFundProjectMap> p = fundProjectMapMapper.selectPage(Page.of(q.getPageNum(), q.getPageSize()), w);
        return Result.success(PageResult.of(p.getRecords(), p.getTotal(), q.getPageNum(), q.getPageSize()));
    }

    @RequiresPerm("md:fundprojectmap:create")
    @OperLog(module = "MD_CONFIG", operType = "INSERT", desc = "新增资金计划项目映射")
    @PostMapping("/fundProjectMap/create")
    public Result<Long> fundProjectMapCreate(@RequestBody MdFundProjectMap entity) {
        assertMapUnique(entity, null);
        if (entity.getStatus() == null || entity.getStatus().isBlank()) entity.setStatus("NORMAL");
        entity.setId(null);
        fundProjectMapMapper.insert(entity);
        return Result.success(entity.getId());
    }

    @RequiresPerm("md:fundprojectmap:update")
    @OperLog(module = "MD_CONFIG", operType = "UPDATE", desc = "更新资金计划项目映射")
    @PostMapping("/fundProjectMap/update")
    public Result<Void> fundProjectMapUpdate(@RequestBody MdFundProjectMap entity) {
        if (entity.getId() == null || fundProjectMapMapper.selectById(entity.getId()) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "资金计划项目映射不存在: " + entity.getId());
        }
        assertMapUnique(entity, entity.getId());
        fundProjectMapMapper.updateById(entity);
        return Result.success();
    }

    @RequiresPerm("md:fundprojectmap:delete")
    @OperLog(module = "MD_CONFIG", operType = "DELETE", desc = "删除资金计划项目映射")
    @PostMapping("/fundProjectMap/{id}/delete")
    public Result<Void> fundProjectMapDelete(@PathVariable Long id) {
        fundProjectMapMapper.deleteById(id);
        return Result.success();
    }

    /** 同公司同业务类型只允许一条有效映射（多命中会让计划行归类不唯一） */
    private void assertMapUnique(MdFundProjectMap entity, Long excludeId) {
        if (entity.getCompanyId() == null || entity.getBizType() == null || entity.getBizType().isBlank()
                || entity.getFundProjectId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "公司、业务类型、资金计划项目均不能为空");
        }
        MdFundProject project = fundProjectMapper.selectById(entity.getFundProjectId());
        if (project == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "资金计划项目不存在: " + entity.getFundProjectId());
        }
        LambdaQueryWrapper<MdFundProjectMap> w = new LambdaQueryWrapper<MdFundProjectMap>()
                .eq(MdFundProjectMap::getCompanyId, entity.getCompanyId())
                .eq(MdFundProjectMap::getBizType, entity.getBizType());
        if (excludeId != null) w.ne(MdFundProjectMap::getId, excludeId);
        if (fundProjectMapMapper.selectCount(w) > 0) {
            throw new BizException(ErrorCode.DATA_ALREADY_EXISTS, "该公司此业务类型已配置映射，请直接编辑既有行");
        }
    }
}