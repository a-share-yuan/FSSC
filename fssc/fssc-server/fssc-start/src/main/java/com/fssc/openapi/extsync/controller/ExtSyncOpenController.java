package com.fssc.openapi.extsync.controller;

import com.fssc.common.core.Result;
import com.fssc.system.service.ExtSyncService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 组织/人员外部同步入站通道（/api/open/ext-sync/push）。
 *
 * <p>外部系统（HR/OA）无业务 Token，本路径在 {@code JwtAuthFilter} 白名单内；
 * 安全完全由令牌把关：令牌即 {@code ext_interface_config(category=EXT_SYNC).api_key}，
 * 未配置启用的通道或令牌不匹配一律拒绝，且不落业务表（默认关闭，按客户启用）。</p>
 *
 * <p>请求体：单对象、对象数组、或 {@code {"data":[...]}}；每行字段见 {@code ExtSyncDto}。
 * 幂等键＝租户＋类型＋外部编码，重复推送只更新不新建。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/open/ext-sync")
@RequiredArgsConstructor
public class ExtSyncOpenController {

    private final ExtSyncService extSyncService;

    @PostMapping("/push")
    public Result<Map<String, Object>> push(@RequestHeader(value = "X-Ext-Sync-Token", required = false) String token,
                                            @RequestBody(required = false) String rawBody,
                                            HttpServletRequest req) {
        long start = System.currentTimeMillis();
        Map<String, Object> r = extSyncService.pushByToken(token, rawBody, req.getRemoteAddr());
        log.info("[外部同步] 推送完成 ip={} 耗时 {}ms 结果={}", req.getRemoteAddr(),
                System.currentTimeMillis() - start, r);
        return Result.success(r);
    }
}
