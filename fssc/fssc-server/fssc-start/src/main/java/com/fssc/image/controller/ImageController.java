package com.fssc.image.controller;

import com.fssc.common.core.PageQuery;
import com.fssc.common.core.PageResult;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.Result;
import com.fssc.common.exception.BizException;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.framework.facade.BillFacade;
import com.fssc.framework.facade.ImageFacade;
import com.fssc.framework.facade.dto.BillArchiveDTO;
import com.fssc.framework.log.OperLog;
import com.fssc.framework.paging.ListPaging;
import com.fssc.framework.security.annotation.RequiresPerm;
import com.fssc.image.entity.ImgBatch;
import com.fssc.image.entity.ImgFile;
import com.fssc.image.service.ImageService;
import com.fssc.image.service.OcrService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Set;

/** 影像管理（/api/tenant/image/**）：批次上传 + 页面 + OCR 识别 + 单据影像状态回写。
 * 分库改造：类级路由 fssc_image 库（防御性，实际路由由 Service 层注解决定）。 */
@Slf4j
@RestController
@RequestMapping("/api/tenant/image")
@RequiredArgsConstructor
@FsscDataSource("image")
public class ImageController {

    private final ImageService imageService;
    /** 影像统计（报表只读服务的远程取数面；ImageFacade extends ImageStatsFacade） */
    private final ImageFacade imageFacade;
    private final OcrService ocrService;
    /** 单号→单据归属回查（仅单体进程有实现；独立影像服务下为空，见 resolveBill） */
    private final ObjectProvider<BillFacade> billFacadeProvider;

    /** 影像上传允许格式：图片 + PDF/OFD/XML（本地版式解析）；其余一律 BizException 拒绝 */
    private static final Set<String> IMAGE_ALLOWED =
            Set.of("jpg", "jpeg", "png", "bmp", "webp", "pdf", "ofd", "xml");

    @RequiresPerm("image:batch:upload")
    @OperLog(module = "IMAGE", operType = "INSERT", desc = "上传影像批次")
    @PostMapping("/batch/upload")
    public Result<Long> upload(@RequestBody UploadReq req) {
        // P2-15：此前 pages 为空 / fileId 为空都会一路写下去——
        //   pages=null 落一个 docCount=0 的空批次（列表多一张卡、什么都点不开）；
        //   fileId=null 落一条没有物理文件的页面行，OCR 走到这里就是「文件不存在: N」。
        // 现在在入口拦下并说清该用哪个端点，不再把问题推迟到 OCR 阶段才暴露。
        if (req == null || req.getPages() == null || req.getPages().isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "未提供影像页数据（pages 为空）。本端点只登记「已入库文件」的 fileId 清单，"
                            + "如需上传文件字节请改用 /batch/upload-multi（multipart）");
        }
        List<ImageService.PageReq> pages = req.getPages();
        for (int i = 0; i < pages.size(); i++) {
            ImageService.PageReq page = pages.get(i);
            if (page == null || page.getFileId() == null) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "第 " + (i + 1) + " 页缺少 fileId：请先把文件上传到文件域再建影像批次，"
                                + "否则该页没有物理文件，OCR 必报「文件不存在」");
            }
        }
        BillRef ref = resolveBill(req.getBizType(), req.getBizId(), req.getBizNo());
        Long id = imageService.uploadBatch(ref.bizType(), ref.bizId(), ref.bizNo(), pages);
        autoOcr(id);
        return Result.success(id);
    }

    /** 标准 MultipartFile 影像上传（前端 el-upload 链路；zone=TEMP/BUSINESS/ARCHIVE，默认 BUSINESS） */
    @RequiresPerm("image:batch:upload")
    @OperLog(module = "IMAGE", operType = "INSERT", desc = "上传影像批次(多文件)")
    @PostMapping(value = "/batch/upload-multi", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Long> uploadMulti(@RequestParam("files") MultipartFile[] files,
                                    @RequestParam(required = false) String bizType,
                                    @RequestParam(required = false) Long bizId,
                                    @RequestParam(required = false) String bizNo,
                                    @RequestParam(required = false) String zone) {
        validateImageFormats(files);
        BillRef ref = resolveBill(bizType, bizId, bizNo);
        Long id = imageService.uploadBatchMulti(files, ref.bizType(), ref.bizId(), ref.bizNo(), zone);
        autoOcr(id);
        return Result.success(id);
    }

    /**
     * 上传影像只给业务单号时，按单号回查单据把归属（bizId/bizType）补齐。
     * 缺这一步时批次的 biz_no 只是一串字符、批次不挂单据：ImageService 发布影像状态事件时
     * 因 bizId 为空直接返回，单据 image_status 永远停在 NONE，档案「待立卷候选」也就取不到
     * 这张单——影像传了却永远进不了归档。单号查不到（非 exp_bill 域/已删除）时保持原样。
     * <p>
     * 回查必须在本方法内完成：ImageService 的上传是 REQUIRES_NEW 且路由 fssc_image，
     * 事务一开连接就绑在影像库上，此时再走主库 Facade 只会复用那条连接而查不到 exp_bill。
     */
    private BillRef resolveBill(String bizType, Long bizId, String bizNo) {
        if (bizId != null || bizNo == null || bizNo.isBlank()) {
            return new BillRef(bizType, bizId, bizNo);
        }
        // 独立影像服务（profile=image）不加载费用域，BillFacade 实现不存在。
        // 这里是「按单号补归属」的锦上添花，缺实现时按无归属继续（ 真机启动发现的硬依赖）。
        BillFacade billFacade = billFacadeProvider.getIfAvailable();
        if (billFacade == null) {
            log.debug("影像服务未装配 BillFacade（独立进程），按单号 {} 回查归属跳过", bizNo);
            return new BillRef(bizType, bizId, bizNo);
        }
        try {
            BillArchiveDTO bill = billFacade.findBillByNo(bizNo.trim());
            if (bill != null) {
                String type = bill.getBillType() == null || bill.getBillType().isBlank()
                        ? bizType : bill.getBillType();
                String no = bill.getBillNo() == null || bill.getBillNo().isBlank()
                        ? bizNo.trim() : bill.getBillNo();
                return new BillRef(type, bill.getId(), no);
            }
        } catch (Exception ex) {
            log.warn("影像上传按单号回查单据失败 bizNo={}（按无归属继续）: {}", bizNo, ex.toString());
        }
        return new BillRef(bizType, bizId, bizNo);
    }

    private record BillRef(String bizType, Long bizId, String bizNo) {
    }

    /** 上传后自动触发 OCR（识别失败不阻塞上传，页面可手动重试） */
    private void autoOcr(Long batchId) {
        try {
            // 未识别现在是 warning（页态 FAILED＋异常池记录），不再以抛错收场 ⇒ 日志如实记生成了几张
            int pooled = ocrService.recognizeBatch(batchId);
            log.info("影像批次 {} 上传后自动OCR完成：生成发票 {} 张", batchId, pooled);
        } catch (Exception e) {
            log.warn("上传后自动OCR失败 batchId={}（可手动重试）", batchId, e);
        }
    }

    /**
     * 批次清单（OCR 记录页的批次下拉等）。
     *
     * <p><b>2026-11-14 压测整改</b>：原实现无 LIMIT，不传参数一次拉 50 万行。
     * 现按 {@link ListPaging} 契约钳位为 1..500、默认 200，多取一行探测下一页，
     * 元数据走 {@code X-Page-*} / {@code X-Truncated}，载荷仍是数组（前端消费方不变）。</p>
     *
     * <p><b>不能只加 LIMIT</b>：下拉依赖完整选项，故同时提供 {@code keyword} 前缀检索，
     * 前端改 {@code remote} 远程搜索；有截断时前端必须提示「请输入批次号继续检索」，
     * 否则又是静默少数据。</p>
     */
    @RequiresPerm("image:batch:list")
    @GetMapping("/batch/list")
    public Result<List<ImgBatch>> batches(@RequestParam(required = false) String bizType,
                                          @RequestParam(required = false) Long bizId,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String pageNum,
                                          @RequestParam(required = false) String pageSize,
                                          HttpServletResponse response) {
        ListPaging pg = ListPaging.of(pageNum, pageSize);
        List<ImgBatch> rows = imageService.batches(bizType, bizId, keyword,
                pg.pageSize() + 1, pg.offset());
        return Result.success(pg.describe(rows, response));
    }

    // 影像任务（创建/查询/封单/状态）

    @RequiresPerm("image:batch:list")
    @GetMapping("/task/page")
    public Result<PageResult<ImgBatch>> taskPage(PageQuery query, String bizType, String keyword,
                                                 String sealStatus, String status) {
        return Result.success(imageService.taskPage(query.getPageNum(), query.getPageSize(),
                bizType, keyword, sealStatus, status));
    }

    @RequiresPerm("image:batch:update")
    @OperLog(module = "IMAGE", operType = "UPDATE", desc = "影像任务封单/解锁")
    @PostMapping("/task/{id}/seal")
    public Result<Void> seal(@PathVariable Long id, @RequestParam Boolean sealed) {
        imageService.seal(id, Boolean.TRUE.equals(sealed));
        return Result.success();
    }

    @RequiresPerm("image:batch:update")
    @OperLog(module = "IMAGE", operType = "UPDATE", desc = "影像任务调阅审核回写")
    @PostMapping("/task/{id}/review-status")
    public Result<Void> reviewStatus(@PathVariable Long id, @RequestParam String reviewStatus) {
        imageService.setReviewStatus(id, reviewStatus);
        return Result.success();
    }

    @RequiresPerm("image:batch:list")
    @GetMapping("/batch/{id}/pages")
    public Result<List<ImgFile>> pages(@PathVariable Long id) {
        return Result.success(imageService.pages(id));
    }

    /**
     * 影像批次总数（报表只读服务经此取数；HTTP 端点＝Facade 的远程实现面）。
     * 权限：影像岗位（image:batch:list）或报表查看（report:view）任一即可 ——
     * 与原先"报表内核直接调 Facade"的可见面一致，不额外收紧。
     */
    @RequiresPerm({"image:batch:list", "report:view"})
    @GetMapping("/stats/batch-count")
    public Result<Long> batchCount() {
        return Result.success(imageFacade.countBatches());
    }

    /** 按业务类型统计影像批次（同上，报表只读服务的远程取数面） */
    @RequiresPerm({"image:batch:list", "report:view"})
    @GetMapping("/stats/by-biz-type")
    public Result<List<Map<String, Object>>> statsByBizType() {
        return Result.success(imageFacade.statBatchByBizType());
    }

    /** 触发 OCR 识别批次（页面 → 发票，可插拔引擎） */
    @RequiresPerm("image:ocr:run")
    @OperLog(module = "IMAGE", operType = "UPDATE", desc = "OCR识别影像批次")
    @PostMapping("/batch/{id}/ocr")
    public Result<Integer> ocr(@PathVariable Long id) {
        return Result.success(ocrService.recognizeBatch(id));
    }

    /**
     * 按附件触发 OCR：附件列表持有的是 fileId，前端不应把它当 batchId 传。
     * 后端按 fileId 解析出所属影像批次后执行识别。
     */
    @RequiresPerm("image:ocr:run")
    @OperLog(module = "IMAGE", operType = "UPDATE", desc = "OCR识别附件")
    @PostMapping("/file/{fileId}/ocr")
    public Result<Integer> ocrByFile(@PathVariable Long fileId) {
        return Result.success(ocrService.recognizeByFile(fileId));
    }

    @RequiresPerm("image:batch:delete")
    @OperLog(module = "IMAGE", operType = "DELETE", desc = "删除影像批次")
    @PostMapping("/batch/{id}/delete")
    public Result<Void> delete(@PathVariable Long id) {
        imageService.deleteBatch(id);
        return Result.success();
    }

    /** 影像格式白名单校验：仅允许图片(jpg/jpeg/png/bmp/webp) + PDF/OFD/XML */
    private void validateImageFormats(MultipartFile[] files) {
        if (files == null) {
            return;
        }
        for (MultipartFile f : files) {
            String name = f == null ? null : f.getOriginalFilename();
            String ext = "";
            if (name != null) {
                int dot = name.lastIndexOf('.');
                if (dot >= 0 && dot < name.length() - 1) {
                    ext = name.substring(dot + 1).toLowerCase();
                }
            }
            if (!IMAGE_ALLOWED.contains(ext)) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "不支持的影像格式（." + ext + "），仅允许 jpg/jpeg/png/bmp/webp/pdf/ofd/xml");
            }
        }
    }

    @Data
    public static class UploadReq {
        private String bizType;
        private Long bizId;
        private String bizNo;
        private List<ImageService.PageReq> pages;
    }
}
