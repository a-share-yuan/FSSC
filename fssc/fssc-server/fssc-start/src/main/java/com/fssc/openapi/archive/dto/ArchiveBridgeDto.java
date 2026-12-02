package com.fssc.openapi.archive.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 档案桥接通道的数据传输对象。
 *
 * <p><b>为什么不用 {@code Result<T>}</b>：FSSC 全局约定控制器返回 {@code Result<T>}，
 * 但档案系统的契约层 {@code AccountingSystemHttpClient} 用 {@code RestClient.body(X.class)}
 * <b>直接反序列化裸对象</b>，没有 {@code ResponseBodyAdvice} 拆包。若桥接端点返回
 * {@code Result<T>}，档案侧拿到的将是 {@code {code, msg, data}}，
 * 而 {@code data} 字段名与目标 record 不符，反序列化要么失败要么全为 null。
 * 故本通道一律返回<b>裸对象</b>，与档案侧契约逐字对齐。</p>
 *
 * <p>字段名必须与档案侧 {@code com.fssc.archive.integration} 下的同名 record
 * （{@code VoucherBrief} / {@code SourceAttachment} / {@code PendingBill} /
 * {@code BillSnapshot} / {@code model.SysFile}）<b>逐字一致</b>，改任一侧都要同步改另一侧。</p>
 */
public final class ArchiveBridgeDto {

    private ArchiveBridgeDto() {
    }

    /**
     * 凭证摘要（对应档案侧 {@code VoucherBrief}）。
     */
    public record VoucherBriefDto(Long voucherId,
                                  String voucherNo,
                                  String voucherDate,
                                  String period,
                                  Long companyId,
                                  Long billId,
                                  BigDecimal amount) {
    }

    /**
     * 源附件（对应档案侧 {@code SourceAttachment}）。
     *
     * @param contentHash 内容摘要 —— <b>算法为 MD5</b>（取自 {@code sys_file.file_md5}）。
     *                     档案侧将其用于卷级完整性哈希的输入清单，两侧同源即自洽。
     */
    public record SourceAttachmentDto(Long fileId,
                                      String fileName,
                                      String fileType,
                                      String fileUrl,
                                      Long fileSize,
                                      String contentHash,
                                      String invoiceNo,
                                      BigDecimal amount) {
    }

    /**
     * 待归档单据（对应档案侧 {@code PendingBill}）。
     */
    public record PendingBillDto(Long billId,
                                 String billNo,
                                 Long companyId,
                                 String period,
                                 BigDecimal amount,
                                 String voucherNo,
                                 String title) {
    }

    /**
     * 单据归档快照（对应档案侧 {@code BillSnapshot}）。
     *
     * @param paperSigned 实物是否已签收：{@code deliveryStatus=SIGNED} → true；
     *                    {@code UNSIGNED} → false；{@code NOT_REQUIRED} → null（无需实物）
     */
    public record BillSnapshotDto(Long billId,
                                  String billNo,
                                  Long companyId,
                                  String period,
                                  BigDecimal amount,
                                  String voucherNo,
                                  String title,
                                  Boolean paperSigned) {
    }

    /**
     * 文件元数据（对应档案侧 {@code model.SysFile}）。
     *
     * @param zone 存储区域 —— 对应 FSSC 侧 {@code sys_file.storage_zone}
     */
    public record FileMetaDto(Long id,
                              String fileName,
                              String filePath,
                              String fileMd5,
                              Long fileSize,
                              String zone) {
    }

    /**
     * 文件本体（取证包入包服务端调用）。字节不进 JSON，由控制器写裸响应；
     * 文件名/类型放响应头 X-File-Name / Content-Type。
     */
    public record FileBytesDto(byte[] content, String fileName, String contentType) {
    }

    /**
     * 流程发起请求（对应档案侧 HTTP 客户端的 {@code FlowStart}）。
     */
    public record FlowStartDto(String bizType,
                                Long bizId,
                                Long userId,
                                String title) {
    }

    /**
     * 流程实例反查请求（对应档案侧 HTTP 客户端的 {@code FlowKeys}）。
     */
    public record FlowKeysDto(String bizType, List<Long> ids) {
    }

    /**
     * 审计写入请求（对应档案侧 HTTP 客户端的 {@code AuditPayload}）。
     */
    public record AuditPayloadDto(String bizType,
                                  Long bizId,
                                  String bizNo,
                                  String objType,
                                  String objId,
                                  String action,
                                  String beforeJson,
                                  String afterJson,
                                  String remark) {
    }

    /**
     * 通知发送请求（对应档案侧 HTTP 客户端的 {@code NotifyPayload}）。
     */
    public record NotifyPayloadDto(List<Long> toUserIds, String title, String content) {
    }
}
