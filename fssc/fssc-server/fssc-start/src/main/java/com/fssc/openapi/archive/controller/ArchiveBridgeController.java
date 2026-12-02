package com.fssc.openapi.archive.controller;

import com.fssc.openapi.archive.ArchiveBridgeGuard;
import com.fssc.openapi.archive.ArchiveBridgeProperties;
import com.fssc.openapi.archive.dto.ArchiveBridgeDto;
import com.fssc.openapi.archive.service.ArchiveBridgeService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 会计档案桥接通道（/api/archive-bridge/**）：独立会计档案系统 → FSSC 会计系统。
 *
 * <h3>它解决什么</h3>
 * 档案系统独立成进程后，需要回查凭证、取原始凭证电子件、发起归档/借阅/销毁流程、
 * 记审计、取编号。这些能力全在会计系统侧。本通道把它们以<b>只读为主的服务端到服务端调用</b>
 * 暴露给档案系统，使档案系统<b>不复制任何业务数据</b>：
 * 文件本体始终留在会计系统的存储区，凭证与单据的唯一真相源也始终是会计系统。
 *
 * <h3>返回裸对象而非 Result&lt;T&gt;</h3>
 * 档案系统契约层用 {@code RestClient.body(X.class)} 直接反序列化，
 * 若这里返回 {@code Result<T>} 则档案侧拿到的是 {@code {code,msg,data}} 而非目标结构。
 * 因此本控制器<b>刻意</b>不套 {@code Result</b>，与档案侧契约逐字对齐。
 * 相应地，全局异常处理器对本路径的包装也需绕开（见 {@code ArchiveBridgeExceptionAdvice}）。
 *
 * <h3>鉴权</h3>
 * 路径在 {@code JwtAuthFilter} 白名单内（档案系统不持有 FSSC 的登录 Token），
 * 安全完全由 {@link ArchiveBridgeGuard} 的 HMAC 验签把关；
 * 租户、方法、路径均参与签名原文，请求头无法被篡改。
 * 未配置共享密钥时一律 401（fail-closed）。
 */
@Slf4j
@RestController
@RequestMapping("/api/archive-bridge")
@RequiredArgsConstructor
public class ArchiveBridgeController {

    private final ArchiveBridgeGuard guard;
    private final ArchiveBridgeProperties props;
    private final ArchiveBridgeService service;

    // ==================== 凭证 ====================

    /**
     * 桥接通道探活（签名往返自检）。
     *
     * <p>档案系统部署后用它确认"两侧密钥是否一致"—— 这是最常见的部署故障
     * （环境变量没注入或注错值），表现为所有取数静默降级为空。此端点只回显
     * 租户与时间戳，<b>不返回任何业务数据</b>。</p>
     *
     * @return 探活回执
     */
    @GetMapping("/ping")
    public Map<String, Object> ping(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            Map<String, Object> ack = new java.util.LinkedHashMap<>();
            ack.put("pong", true);
            ack.put("tenantId", currentTenant(req));
            ack.put("serverTime", java.time.LocalDateTime.now().toString());
            return ack;
        });
    }

    /** 按凭证号查凭证（档案与凭证的关联校验）。 */
    @GetMapping("/voucher/by-no")
    public ArchiveBridgeDto.VoucherBriefDto findVoucherByNo(HttpServletRequest req,
                                                            HttpServletResponse resp,
                                                            @RequestParam String voucherNo) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.findVoucherByNo(voucherNo);
        });
    }

    /** 按凭证 ID 查凭证。 */
    @GetMapping("/voucher/{id}")
    public ArchiveBridgeDto.VoucherBriefDto findVoucherById(HttpServletRequest req,
                                                            HttpServletResponse resp,
                                                            @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.findVoucherById(id);
        });
    }

    /** 取凭证的原始凭证附件（发票 / 单据 / 影像）。 */
    @GetMapping("/voucher/{id}/attachments")
    public List<ArchiveBridgeDto.SourceAttachmentDto> listVoucherAttachments(HttpServletRequest req,
                                                                             HttpServletResponse resp,
                                                                             @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.listVoucherAttachments(id);
        });
    }

    // ==================== 单据 ====================

    /** 取单据的附件。 */
    @GetMapping("/bill/{id}/attachments")
    public List<ArchiveBridgeDto.SourceAttachmentDto> listBillAttachments(HttpServletRequest req,
                                                                          HttpServletResponse resp,
                                                                          @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.listBillAttachments(id);
        });
    }

    /** 取单据归档快照。 */
    @GetMapping("/bill/{id}")
    public ArchiveBridgeDto.BillSnapshotDto findBillForArchive(HttpServletRequest req,
                                                               HttpServletResponse resp,
                                                               @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.findBillForArchive(id);
        });
    }

    /** 取待归档单据清单。 */
    @GetMapping("/bill/pending")
    public List<ArchiveBridgeDto.PendingBillDto> listPendingArchiveBills(HttpServletRequest req,
                                                                           HttpServletResponse resp,
                                                                           @RequestParam(required = false) Long companyId,
                                                                           @RequestParam(defaultValue = "100") int limit) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.listPendingArchiveBills(currentTenant(req), companyId,
                    Math.min(limit, props.maxBatchSize()));
        });
    }

    /** 回写单据"已归档"标记。 */
    @PostMapping("/bill/{id}/mark-archived")
    public String markBillArchived(HttpServletRequest req,
                                   HttpServletResponse resp,
                                   @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            service.markBillArchived(id, null);
            return "OK";
        });
    }

    // ==================== 用户与角色 ====================

    /** 取用户显示名。 */
    @GetMapping("/user/{id}/name")
    public String resolveUserName(HttpServletRequest req,
                                  HttpServletResponse resp,
                                  @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.resolveUserName(id);
        });
    }

    /** 按角色码取用户 ID 列表。 */
    @GetMapping("/role/{code}/users")
    public List<Long> listUserIdsByRole(HttpServletRequest req,
                                        HttpServletResponse resp,
                                        @PathVariable String code) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.listUserIdsByRole(code);
        });
    }

    // ==================== 文件 ====================

    /** 批量取文件完整性摘要。 */
    @PostMapping("/file/digests")
    public Map<Long, String> getFileDigests(HttpServletRequest req,
                                             HttpServletResponse resp,
                                             @RequestBody List<Long> fileIds) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.getFileDigests(cap(fileIds));
        });
    }

    /** 批量取文件元数据。 */
    @PostMapping("/file/list")
    public List<ArchiveBridgeDto.FileMetaDto> listFiles(HttpServletRequest req,
                                                         HttpServletResponse resp,
                                                         @RequestBody List<Long> fileIds) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.listFiles(cap(fileIds));
        });
    }

    /** 生成文件下载令牌（5 分钟有效、一次性）。 */
    @PostMapping("/file/{id}/token")
    public String createDownloadToken(HttpServletRequest req,
                                      HttpServletResponse resp,
                                      @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.createDownloadToken(id);
        });
    }

    /**
     * 下载文件本体（取证包入包用，服务端到服务端）。
     *
     * <p>与 {@code /file/{id}/token} 不同：本端点直接返回裸二进制，文件名放
     * {@code X-File-Name} 头。仍走 HMAC 验签 + 租户上下文，密钥未配置一律 401。
     * 失败时 guard 已写好错误码，此处直接返回，不再覆盖响应。</p>
     */
    @GetMapping("/file/{id}/download")
    public void downloadFile(HttpServletRequest req, HttpServletResponse resp,
                             @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        ArchiveBridgeDto.FileBytesDto dto = guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.downloadFileBytes(id);
        });
        if (dto == null || dto.content() == null || resp.isCommitted()) {
            return;
        }
        resp.setStatus(HttpServletResponse.SC_OK);
        resp.setContentType("application/octet-stream");
        resp.setHeader("X-File-Name", java.net.URLEncoder.encode(dto.fileName(), StandardCharsets.UTF_8));
        resp.setContentLength(dto.content().length);
        resp.getOutputStream().write(dto.content());
        resp.flushBuffer();
    }

    /** 把文件迁入档案存储区。 */
    @PostMapping("/file/{id}/move-to-archive")
    public ArchiveBridgeDto.SourceAttachmentDto moveFileToArchive(HttpServletRequest req,
                                                                  HttpServletResponse resp,
                                                                  @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.moveFileToArchive(id);
        });
    }

    // ==================== 公司 ====================

    /** 判定公司是否为"原件留存原单位"模式。 */
    @GetMapping("/company/{id}/archive-mode")
    public Boolean isNonCentralArchive(HttpServletRequest req,
                                       HttpServletResponse resp,
                                       @PathVariable Long id) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.isNonCentralArchive(id);
        });
    }

    // ==================== 编号 ====================

    /** 取编号（编号规则由会计系统统一管理）。 */
    @PostMapping("/number/{code}")
    public String nextNumber(HttpServletRequest req,
                              HttpServletResponse resp,
                              @PathVariable String code) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.nextNumber(code);
        });
    }

    // ==================== 流程 ====================

    /** 发起流程（归档 / 借阅 / 销毁）。 */
    @PostMapping("/flow/start")
    public String startFlow(HttpServletRequest req,
                            HttpServletResponse resp,
                            @RequestBody ArchiveBridgeDto.FlowStartDto body) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), body == null ? null : body.userId());
            return service.startFlow(body.bizType(), body.bizId(), body.userId(), body.title());
        });
    }

    /** 判据：某业务是否已有在途流程。 */
    @GetMapping("/flow/active")
    public Boolean hasActiveTask(HttpServletRequest req,
                                 HttpServletResponse resp,
                                 @RequestParam String bizType,
                                 @RequestParam Long bizId) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.hasActiveTask(bizType, bizId);
        });
    }

    /** 按业务主键集合反查流程实例号。 */
    @PostMapping("/flow/keys")
    public Map<Long, String> findFlowKeys(HttpServletRequest req,
                                           HttpServletResponse resp,
                                           @RequestBody ArchiveBridgeDto.FlowKeysDto body) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            return service.findFlowKeys(body.bizType(), cap(body.ids()));
        });
    }

    // ==================== 审计与通知 ====================

    /** 记录档案状态跃迁审计。 */
    @PostMapping("/audit")
    public String recordAudit(HttpServletRequest req,
                              HttpServletResponse resp,
                              @RequestBody ArchiveBridgeDto.AuditPayloadDto body) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            service.recordAudit(body);
            return "OK";
        });
    }

    /** 发送站内信通知。 */
    @PostMapping("/notify")
    public String notify(HttpServletRequest req,
                         HttpServletResponse resp,
                         @RequestBody ArchiveBridgeDto.NotifyPayloadDto body) throws IOException {
        String raw = rawBody(req);
        return guard.guard(req, resp, raw, () -> {
            guard.establishOperator(currentTenant(req), null);
            service.notify(body);
            return "OK";
        });
    }

    // ==================== 内部工具 ====================

    /**
     * 读取参与验签的原始请求体。
     *
     * <p>POST 端点的 body 已被 {@code @RequestBody} 反序列化，容器里的流已耗尽，
     * 这里从缓存包装器里取回原文。GET 端点为空串。</p>
     */
    private static String rawBody(HttpServletRequest req) throws IOException {
        if (req instanceof org.springframework.web.util.ContentCachingRequestWrapper wrapper) {
            byte[] buf = wrapper.getContentAsByteArray();
            return buf.length == 0 ? "" : new String(buf, StandardCharsets.UTF_8);
        }
        return "";
    }

    /** 取当前请求头里的租户 ID（守卫内已验签，此处仅用于建立操作人上下文）。 */
    private static Long currentTenant(HttpServletRequest req) {
        String raw = req.getHeader(ArchiveBridgeGuard.HEADER_TENANT);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 批量条数封顶（防超大请求）。 */
    private static <T> List<T> cap(List<T> list) {
        if (list == null) {
            return List.of();
        }
        return list.size() > 1000 ? list.subList(0, 1000) : list;
    }
}
