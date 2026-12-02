package com.fssc.openapi.archive.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.audit.service.AuditTrailService;
import com.fssc.expense.entity.ExpBillAttach;
import com.fssc.expense.mapper.ExpBillAttachMapper;
import com.fssc.framework.facade.BillFacade;
import com.fssc.framework.facade.ImageFacade;
import com.fssc.framework.facade.dto.BillArchiveDTO;
import com.fssc.framework.notify.NotifyService;
import com.fssc.openapi.archive.dto.ArchiveBridgeDto;
import com.fssc.sharing.entity.OpVoucher;
import com.fssc.sharing.mapper.OpVoucherMapper;
import com.fssc.sharing.service.DeliveryService;
import com.fssc.system.entity.SysFile;
import com.fssc.system.entity.SysUser;
import com.fssc.system.mapper.SysUserMapper;
import com.fssc.system.service.FileService;
import com.fssc.system.service.NumberRuleService;
import com.fssc.workflow.entity.WfInstance;
import com.fssc.workflow.mapper.WfInstanceMapper;
import com.fssc.workflow.service.NodeOrgResolver;
import com.fssc.workflow.service.WfEngineFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * 档案桥接通道的数据组装服务。
 *
 * <p>把 FSSC 侧的凭证、单据、附件、用户、流程、编号、审计等能力，
 * 组装成档案系统契约层 {@code AccountingSystemPort} 需要的形状。</p>
 *
 * <p><b>租户隔离</b>：本服务的所有查询都运行在 {@code ArchiveBridgeGuard} 建立好的
 * {@code TenantContext} 内，MyBatis-Plus 的多租户拦截器会自动追加 {@code tenant_id} 条件，
 * 因此方法内部<b>不再手写</b> tenant_id 过滤 —— 少写一处就少漏一处的机会。</p>
 *
 * <p><b>不复制数据</b>：本服务只做"读出来给档案系统看"，不把凭证/单据/用户写入档案库。
 * 档案库只存档案域独有数据（案卷、卷内件、库位、规则、取证包）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArchiveBridgeService {

    private final OpVoucherMapper voucherMapper;
    private final ExpBillAttachMapper billAttachMapper;
    private final SysUserMapper userMapper;
    private final WfInstanceMapper wfInstanceMapper;
    private final FileService fileService;
    private final NumberRuleService numberRuleService;
    private final WfEngineFacade wfEngineFacade;
    private final NodeOrgResolver nodeOrgResolver;
    private final AuditTrailService auditTrailService;
    private final NotifyService notifyService;
    private final BillFacade billFacade;
    private final ImageFacade imageFacade;
    private final DeliveryService deliveryService;

    // ==================== 凭证 ====================

    /**
     * 按凭证号精确查凭证。
     *
     * <p>{@code op_voucher.voucher_no} 在本库<b>没有唯一约束</b>（唯一键在多账簿表
     * {@code gl_book_voucher} 上），同租户内理论上可能重号。此处取<b>最新一条</b>
     * （按 id 倒序），与"凭证是唯一查找入口"的主观预期一致：同号时以最后录入的为准。</p>
     *
     * @param voucherNo 凭证号
     * @return 凭证摘要；不存在返回 null
     */
    public ArchiveBridgeDto.VoucherBriefDto findVoucherByNo(String voucherNo) {
        if (!StringUtils.hasText(voucherNo)) {
            return null;
        }
        OpVoucher v = voucherMapper.selectOne(new LambdaQueryWrapper<OpVoucher>()
                .eq(OpVoucher::getVoucherNo, voucherNo.trim())
                .orderByDesc(OpVoucher::getId)
                .last("limit 1"));
        return toBrief(v);
    }

    /**
     * 按凭证 ID 查凭证。
     *
     * @param voucherId 凭证 ID
     * @return 凭证摘要；不存在返回 null
     */
    public ArchiveBridgeDto.VoucherBriefDto findVoucherById(Long voucherId) {
        if (voucherId == null) {
            return null;
        }
        return toBrief(voucherMapper.selectById(voucherId));
    }

    /**
     * 取凭证的原始凭证附件。
     *
     * <p><b>关联链路</b>：凭证没有直接的附件表，只能经 {@code op_voucher.bill_id}
     * 绕到单据，再由单据牵出两类原始凭证：</p>
     * <ul>
     *   <li>{@code exp_bill_attach} —— 业务附件（发票 / 单据 / 影像）；</li>
     *   <li>{@code img_file} —— 影像页（经 {@link ImageFacade#getFileIdsByBillId}）。</li>
     * </ul>
     * 两者取并集去重后按文件 ID 排序返回，档案侧按"定稿件优先"再排一次。
     *
     * @param voucherId 凭证 ID
     * @return 附件列表；凭证不存在或无附件返回空列表
     */
    public List<ArchiveBridgeDto.SourceAttachmentDto> listVoucherAttachments(Long voucherId) {
        if (voucherId == null) {
            return List.of();
        }
        OpVoucher v = voucherMapper.selectById(voucherId);
        if (v == null || v.getBillId() == null) {
            return List.of();
        }
        return listBillAttachments(v.getBillId());
    }

    /**
     * 取单据的原始凭证附件（发票 / 单据 / 影像）。
     *
     * @param billId 单据 ID
     * @return 附件列表；无附件返回空列表
     */
    public List<ArchiveBridgeDto.SourceAttachmentDto> listBillAttachments(Long billId) {
        if (billId == null) {
            return List.of();
        }
        Set<Long> fileIds = new LinkedHashSet<>();

        // ① 业务附件
        List<ExpBillAttach> attaches = billAttachMapper.selectList(
                new LambdaQueryWrapper<ExpBillAttach>()
                        .eq(ExpBillAttach::getBillId, billId)
                        .orderByAsc(ExpBillAttach::getSort)
                        .orderByAsc(ExpBillAttach::getId));
        for (ExpBillAttach a : attaches) {
            if (a.getFileId() != null) {
                fileIds.add(a.getFileId());
            }
        }

        // ② 影像页
        try {
            List<Long> imageFileIds = imageFacade.getFileIdsByBillId(billId);
            if (imageFileIds != null) {
                imageFileIds.forEach(id -> {
                    if (id != null) {
                        fileIds.add(id);
                    }
                });
            }
        } catch (Exception ex) {
            log.warn("单据 {} 取影像文件失败（仅返回业务附件）: {}", billId, ex.getMessage());
        }

        if (fileIds.isEmpty()) {
            return List.of();
        }
        return buildAttachments(new ArrayList<>(fileIds));
    }

    // ==================== 用户与角色 ====================

    /**
     * 取用户显示名。
     *
     * <p>口径与 FSSC 既有写法一致：{@code nickName} 优先，为空回落 {@code userName}。</p>
     *
     * @param userId 用户 ID
     * @return 显示名；查不到返回 null
     */
    public String resolveUserName(Long userId) {
        if (userId == null) {
            return null;
        }
        SysUser u = userMapper.selectById(userId);
        if (u == null) {
            return null;
        }
        return StringUtils.hasText(u.getNickName()) ? u.getNickName().trim() : u.getUserName();
    }

    /**
     * 按角色码取用户 ID 列表。
     *
     * <p>走 {@link NodeOrgResolver#userIdsGlobalWithRole(String)}（已过滤停用用户与 admin），
     * <b>不用</b> {@code SysUserMapper.selectUserIdsByRoleCodes} —— 后者已废弃且注释明令
     * 禁止在新代码中调用（无 company/scope 条件，会造成跨公司过度知会）。</p>
     *
     * @param roleCode 角色码
     * @return 用户 ID 列表；无匹配返回空列表
     */
    public List<Long> listUserIdsByRole(String roleCode) {
        if (!StringUtils.hasText(roleCode)) {
            return List.of();
        }
        List<Long> ids = nodeOrgResolver.userIdsGlobalWithRole(roleCode.trim());
        return ids == null ? List.of() : ids;
    }

    // ==================== 文件 ====================

    /**
     * 取文件完整性摘要。
     *
     * @param fileIds 文件 ID 集合
     * @return 文件 ID → MD5 摘要（文件不存在或无摘要则不在结果中）
     */
    public Map<Long, String> getFileDigests(List<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SysFile> files = fileService.listByIds(fileIds);
        Map<Long, String> out = new TreeMap<>();
        if (files == null) {
            return out;
        }
        for (SysFile f : files) {
            if (f != null && f.getId() != null && StringUtils.hasText(f.getFileMd5())) {
                out.put(f.getId(), f.getFileMd5());
            }
        }
        return out;
    }

    /**
     * 按文件 ID 集合取文件元数据。
     *
     * @param fileIds 文件 ID 集合
     * @return 文件元数据列表
     */
    public List<ArchiveBridgeDto.FileMetaDto> listFiles(List<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return List.of();
        }
        List<SysFile> files = fileService.listByIds(fileIds);
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        List<ArchiveBridgeDto.FileMetaDto> out = new ArrayList<>(files.size());
        for (SysFile f : files) {
            if (f == null || f.getId() == null) {
                continue;
            }
            out.add(new ArchiveBridgeDto.FileMetaDto(
                    f.getId(), f.getFileName(), f.getFilePath(),
                    f.getFileMd5(), f.getFileSize(), f.getStorageZone()));
        }
        return out;
    }

    /**
     * 生成文件下载令牌（5 分钟有效，一次性）。
     *
     * @param fileId 文件 ID
     * @return 令牌；文件不存在返回 null
     */
    public String createDownloadToken(Long fileId) {
        if (fileId == null) {
            return null;
        }
        try {
            return fileService.createDownloadToken(fileId);
        } catch (Exception ex) {
            log.warn("文件 {} 签发下载令牌失败: {}", fileId, ex.getMessage());
            return null;
        }
    }

    /**
     * 读取文件本体（取证包入包用）。与一次性下载令牌不同，本方法直接返回字节，
     * 供服务端到服务端批量取件；路径与租户由桥接守卫保证。
     *
     * @param fileId 文件 ID
     * @return 文件本体；不存在或已丢失返回 null（档案侧据此标注"本体缺失"）
     */
    public ArchiveBridgeDto.FileBytesDto downloadFileBytes(Long fileId) {
        if (fileId == null) {
            return null;
        }
        try {
            com.fssc.system.entity.SysFile f = fileService.getById(fileId);
            byte[] bytes = fileService.readBytes(f);
            String name = f.getFileName() == null || f.getFileName().isBlank()
                    ? "file-" + fileId : f.getFileName();
            String type = f.getContentType() == null || f.getContentType().isBlank()
                    ? "application/octet-stream" : f.getContentType();
            return new ArchiveBridgeDto.FileBytesDto(bytes, name, type);
        } catch (Exception ex) {
            log.warn("文件 {} 本体读取失败: {}", fileId, ex.getMessage());
            return null;
        }
    }

    /**
     * 把文件迁入档案存储区（{@code storage_zone=ARCHIVE}）。
     *
     * @param fileId 文件 ID
     * @return 迁移后的文件元数据；失败返回 null
     */
    public ArchiveBridgeDto.SourceAttachmentDto moveFileToArchive(Long fileId) {
        if (fileId == null) {
            return null;
        }
        SysFile moved = imageFacade.moveFileToArchive(fileId);
        if (moved == null) {
            return null;
        }
        return new ArchiveBridgeDto.SourceAttachmentDto(
                moved.getId(), moved.getFileName(), fileTypeOf(moved),
                moved.getFilePath(), moved.getFileSize(), moved.getFileMd5(), null, null);
    }

    // ==================== 公司 ====================

    /**
     * 判定公司是否为"原件留存原单位"模式（非集中归档）。
     *
     * <p>唯一读点是 {@link DeliveryService#isNonCentralArchive(Long)}，
     * 本服务不重复实现判定逻辑。</p>
     *
     * @param companyId 公司 ID
     * @return true 表示原件留原单位
     */
    public boolean isNonCentralArchive(Long companyId) {
        return deliveryService.isNonCentralArchive(companyId);
    }

    // ==================== 编号 ====================

    /**
     * 取档案号（编号规则由会计系统统一管理，档案系统不自建号段）。
     *
     * @param ruleCode 规则码，如 {@code ARCHIVE}
     * @return 生成的编号
     */
    public String nextNumber(String ruleCode) {
        return numberRuleService.next(ruleCode);
    }

    // ==================== 流程 ====================

    /**
     * 发起流程（归档 / 借阅 / 销毁三条）。
     *
     * <p>第 3 参在 FSSC 侧是<b>首节点办理人</b>（approver），档案侧契约的
     * {@code startFlow(tenantId, bizType, bizId, userId, title)} 里的 {@code userId}
     * 语义为"发起人"。原档案模块 {@code ArchiveService} 用的也是
     * {@code wfEngineFacade.start("FM_ARCHIVE", archiveId, userId(), title, null)}，
     * 即把当前登录用户同时作为 approver 传入 —— 此处保持完全一致的语义。</p>
     *
     * @param bizType 流程键
     * @param bizId   业务主键
     * @param userId  发起人
     * @param title   标题
     * @return 流程实例 ID
     */
    public String startFlow(String bizType, Long bizId, Long userId, String title) {
        return wfEngineFacade.start(bizType, bizId, userId, title, null);
    }

    /**
     * 判据：某业务是否已有在途流程。
     *
     * @param bizType 流程键
     * @param bizId   业务主键
     * @return true 表示存在在途流程
     */
    public boolean hasActiveTask(String bizType, Long bizId) {
        if (bizType == null || bizId == null) {
            return false;
        }
        return wfEngineFacade.hasActiveTask(bizType, bizId);
    }

    /**
     * 按业务主键集合反查流程实例号。
     *
     * <p>取每个 bizId 的<b>最新一条</b>实例（按 id 升序遍历，后者覆盖前者），
     * 与 {@code ArchiveService.fillArchiveFlowKey} 的既有口径一致。</p>
     *
     * @param bizType 流程键
     * @param ids     业务主键集合
     * @return 业务主键 → 流程实例 ID（无流程的不在结果中）
     */
    public Map<Long, String> findFlowKeys(String bizType, List<Long> ids) {
        if (bizType == null || ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<WfInstance> rows = wfInstanceMapper.selectList(new LambdaQueryWrapper<WfInstance>()
                .eq(WfInstance::getBizType, bizType)
                .in(WfInstance::getBizId, ids)
                .orderByAsc(WfInstance::getId));
        Map<Long, String> out = new LinkedHashMap<>();
        if (rows == null) {
            return out;
        }
        for (WfInstance w : rows) {
            if (w != null && w.getBizId() != null && StringUtils.hasText(w.getProcInstId())) {
                out.put(w.getBizId(), w.getProcInstId());
            }
        }
        return out;
    }

    // ==================== 审计 ====================

    /**
     * 记录档案状态跃迁审计。
     *
     * @param payload 审计载荷
     */
    public void recordAudit(ArchiveBridgeDto.AuditPayloadDto payload) {
        if (payload == null) {
            return;
        }
        auditTrailService.record(payload.bizType(), payload.bizId(), payload.bizNo(),
                payload.objType(), payload.objId(), payload.action(),
                payload.beforeJson(), payload.afterJson(), payload.remark());
    }

    // ==================== 单据 ====================

    /**
     * 取待归档单据清单。
     *
     * <p>用 {@code findPendingBillsForScheduledArchive}（跨租户聚合口径），
     * 再按 tenantId + companyId 过滤 —— 桥接通道一次只服务一个租户，
     * 故按当前 {@code TenantContext} 精确过滤，避免把别的租户的单据混进来。</p>
     *
     * @param tenantId  租户
     * @param companyId 公司 ID（可空＝不限）
     * @param limit     条数上限
     * @return 待归档单据
     */
    public List<ArchiveBridgeDto.PendingBillDto> listPendingArchiveBills(Long tenantId, Long companyId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<BillArchiveDTO> rows = billFacade.findPendingBillsForScheduledArchive(Math.max(limit * 4, limit));
        List<ArchiveBridgeDto.PendingBillDto> out = new ArrayList<>();
        if (rows == null) {
            return out;
        }
        for (BillArchiveDTO d : rows) {
            if (d == null || d.getId() == null) {
                continue;
            }
            if (tenantId != null && d.getTenantId() != null && !tenantId.equals(d.getTenantId())) {
                continue;
            }
            if (companyId != null && d.getCompanyId() != null && !companyId.equals(d.getCompanyId())) {
                continue;
            }
            out.add(new ArchiveBridgeDto.PendingBillDto(
                    d.getId(), d.getBillNo(), d.getCompanyId(),
                    periodOf(d.getPeriodYear(), d.getPeriodMonth()),
                    d.getTotalAmount(), d.getVoucherNo(), d.getTitle()));
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    /**
     * 取单据归档所需的完整快照。
     *
     * @param billId 单据 ID
     * @return 单据快照；不存在返回 null
     */
    public ArchiveBridgeDto.BillSnapshotDto findBillForArchive(Long billId) {
        if (billId == null) {
            return null;
        }
        BillArchiveDTO d = billFacade.findBillForArchive(billId);
        if (d == null) {
            return null;
        }
        return new ArchiveBridgeDto.BillSnapshotDto(
                d.getId(), d.getBillNo(), d.getCompanyId(),
                periodOf(d.getPeriodYear(), d.getPeriodMonth()),
                d.getTotalAmount(), d.getVoucherNo(), d.getTitle(),
                paperSignedOf(d.getDeliveryStatus()));
    }

    /**
     * 回写单据"已归档"标记。
     *
     * @param billId 单据 ID
     * @param userId 操作人
     */
    public void markBillArchived(Long billId, Long userId) {
        billFacade.markArchived(billId, userId, java.time.LocalDateTime.now());
    }

    // ==================== 通知 ====================

    /**
     * 发送站内信通知。
     *
     * <p>FSSC 侧通知只接受单个收件人，此处按收件人列表逐个发送。</p>
     *
     * @param payload 通知载荷
     */
    public void notify(ArchiveBridgeDto.NotifyPayloadDto payload) {
        if (payload == null || payload.toUserIds() == null || payload.toUserIds().isEmpty()) {
            return;
        }
        for (Long userId : payload.toUserIds()) {
            if (userId == null) {
                continue;
            }
            try {
                notifyService.notifyUser(userId, "NOTICE", payload.title(), payload.content(),
                        "ARCHIVE", null, null);
            } catch (Exception ex) {
                log.warn("向用户 {} 发送档案通知失败: {}", userId, ex.getMessage());
            }
        }
    }

    // ==================== 内部工具 ====================

    /** 凭证实体 → 凭证摘要。 */
    private ArchiveBridgeDto.VoucherBriefDto toBrief(OpVoucher v) {
        if (v == null || v.getId() == null) {
            return null;
        }
        BigDecimal amount = v.getDebitTotal() != null ? v.getDebitTotal() : v.getCreditTotal();
        return new ArchiveBridgeDto.VoucherBriefDto(
                v.getId(), v.getVoucherNo(),
                v.getVoucherDate() == null ? null : v.getVoucherDate().toString(),
                periodOf(v.getPeriodYear(), v.getPeriodMonth()),
                v.getCompanyId(), v.getBillId(), amount);
    }

    /** 文件 ID 集合 → 附件列表（补齐文件名/大小/摘要）。 */
    private List<ArchiveBridgeDto.SourceAttachmentDto> buildAttachments(List<Long> fileIds) {
        List<SysFile> files = fileService.listByIds(fileIds);
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        List<ArchiveBridgeDto.SourceAttachmentDto> out = new ArrayList<>(files.size());
        for (SysFile f : files) {
            if (f == null || f.getId() == null) {
                continue;
            }
            out.add(new ArchiveBridgeDto.SourceAttachmentDto(
                    f.getId(), f.getFileName(), fileTypeOf(f),
                    f.getFilePath(), f.getFileSize(), f.getFileMd5(), null, null));
        }
        return out;
    }

    /** 文件类型：优先用后缀，大写；无后缀时用 contentType 推断，再退到 "FILE"。 */
    private static String fileTypeOf(SysFile f) {
        String suffix = f.getFileSuffix();
        if (StringUtils.hasText(suffix)) {
            return suffix.trim().toUpperCase(java.util.Locale.ROOT);
        }
        String name = f.getFileName();
        if (StringUtils.hasText(name)) {
            int dot = name.lastIndexOf('.');
            if (dot > 0 && dot < name.length() - 1) {
                return name.substring(dot + 1).trim().toUpperCase(java.util.Locale.ROOT);
            }
        }
        return "FILE";
    }

    /** 会计期间拼装：{@code YYYY-MM}；缺年份返回 null。 */
    private static String periodOf(Integer year, Integer month) {
        if (year == null || year <= 0) {
            return null;
        }
        int m = (month == null || month <= 0) ? 1 : month;
        return String.format("%04d-%02d", year, m);
    }

    /**
     * 实物签收状态映射。
     *
     * @param deliveryStatus FSSC 的 deliveryStatus
     * @return SIGNED→true；UNSIGNED→false；NOT_REQUIRED 或未知→null
     */
    private static Boolean paperSignedOf(String deliveryStatus) {
        if (!StringUtils.hasText(deliveryStatus)) {
            return null;
        }
        String s = deliveryStatus.trim().toUpperCase(java.util.Locale.ROOT);
        if ("SIGNED".equals(s)) {
            return Boolean.TRUE;
        }
        if ("UNSIGNED".equals(s)) {
            return Boolean.FALSE;
        }
        return null;
    }

    /** 供上层做空值判断的辅助（避免工具类告警）。 */
    static boolean isBlank(String s) {
        return !StringUtils.hasText(s) || Objects.isNull(s);
    }

    /** 保留：供将来按凭证日期做区间查询时使用。 */
    static LocalDate parseDate(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }
}
