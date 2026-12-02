package com.fssc.system.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.Result;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.system.entity.SysExtOrgMap;
import com.fssc.system.service.ExtSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 组织/人员外部同步（/api/tenant/system/ext-sync/**）：
 * 通道状态、外部编码映射台账、手动拉取。外部推送走 /api/open/ext-sync/push（令牌鉴权）。
 */
@RestController
@RequestMapping("/api/tenant/system/ext-sync")
@RequiredArgsConstructor
public class ExtSyncController {

    private final ExtSyncService extSyncService;

    @RequiresPerm("system:extsync:list")
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.success(extSyncService.status());
    }

    @RequiresPerm("system:extsync:list")
    @GetMapping("/mappings")
    public Result<PageResult<SysExtOrgMap>> mappings(PageQuery query,
                                                     @RequestParam(required = false) String extType,
                                                     @RequestParam(required = false) String keyword) {
        return Result.success(extSyncService.mappingPage(query.getPageNum(), query.getPageSize(), extType, keyword));
    }

    @RequiresPerm("system:extsync:pull")
    @OperLog(module = "EXT_SYNC", operType = "UPDATE", desc = "组织人员同步手动拉取")
    @PostMapping("/pull")
    public Result<Map<String, Object>> pull() {
        return Result.success(extSyncService.pullNow());
    }
}
