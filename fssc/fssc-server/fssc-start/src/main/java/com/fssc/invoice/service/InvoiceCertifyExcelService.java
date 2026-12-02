package com.fssc.invoice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;
import com.fssc.framework.datasource.FsscDataSource;
import com.fssc.invoice.entity.InvInvoice;
import com.fssc.invoice.mapper.InvInvoiceMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 认证结果 Excel 导入（税务勾选平台结果回写）。
 * <p>
 * 模板列：发票代码/发票号码/认证状态/认证所属期/认证日期/转出原因。
 * 按「发票代码+号码」定位发票（数电票代码为空串），状态映射：
 * 已勾选→CERTIFIED、未勾选→NOT_CERTIFIED、进项转出→REVERSED。
 * <p>
 * 状态迁移全部委托 {@link InvoiceService#certify}/{@code cancelCertify}/{@code transferOut}，
 * 复用其全部守卫（专票才可抵扣、REVERSED 不可复勾、转出仅限 CERTIFIED 等）。
 * <b>本入口不开外层事务</b>：逐行委托的 service 方法各自带事务独立提交——
 * 若包在外层事务里，某行失败被 catch 后内层代理已把事务标记 rollback-only，
 * 最终整批提交抛 UnexpectedRollbackException，成功行也被回滚。
 * 未知票号/非法行逐行报错跳过，不落库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FsscDataSource("invoice")
public class InvoiceCertifyExcelService {

    /** 导入/模板统一列头 */
    public static final String[] HEADERS = {
            "发票代码", "发票号码", "认证状态", "认证所属期", "认证日期", "转出原因",
    };

    private final InvInvoiceMapper invInvoiceMapper;
    private final InvoiceService invoiceService;

    public record ImportResult(int updated, int skipped, List<String> errors) {
    }

    /** 导入模板 xlsx（含两行示例：数电票勾选＋纸质票进项转出），返回字节流 */
    public byte[] template() {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("认证结果导入");
            Row head = sheet.createRow(0);
            for (int c = 0; c < HEADERS.length; c++) {
                head.createCell(c).setCellValue(HEADERS[c]);
                sheet.setColumnWidth(c, 18 * 256);
            }
            Row sample1 = sheet.createRow(1);
            sample1.createCell(0).setCellValue("");
            sample1.createCell(1).setCellValue("24312000000012345678");
            sample1.createCell(2).setCellValue("已勾选");
            sample1.createCell(3).setCellValue("202611");
            sample1.createCell(4).setCellValue("2026-11-15");
            sample1.createCell(5).setCellValue("");
            Row sample2 = sheet.createRow(2);
            sample2.createCell(0).setCellValue("011002100111");
            sample2.createCell(1).setCellValue("12345678");
            sample2.createCell(2).setCellValue("进项转出");
            sample2.createCell(3).setCellValue("");
            sample2.createCell(4).setCellValue("");
            sample2.createCell(5).setCellValue("集体福利");
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "认证导入模板生成失败：" + e.getMessage());
        }
    }

    /** 导入认证结果：逐行回写，错误行收集返回（成功行独立提交，不受失败行影响） */
    public ImportResult importCertify(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请上传认证结果 Excel 文件");
        }
        List<Map<String, String>> rows = new ArrayList<>();
        try (InputStream in = file.getInputStream(); XSSFWorkbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            Row header = null;
            int headerRowIdx = -1;
            for (int i = 0; i <= Math.min(sheet.getLastRowNum(), 5); i++) {
                Row r0 = sheet.getRow(i);
                if (r0 != null && "发票代码".equals(text(fmt, r0.getCell(0)))) {
                    header = r0;
                    headerRowIdx = i;
                    break;
                }
            }
            if (header == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "未找到表头行（第一列须为「发票代码」），请使用标准模板");
            }
            Map<String, Integer> colIdx = new LinkedHashMap<>();
            for (int c = 0; c < header.getLastCellNum(); c++) {
                String name = text(fmt, header.getCell(c));
                if (name != null && !name.isBlank()) {
                    colIdx.put(name, c);
                }
            }
            for (String h : new String[]{"发票号码", "认证状态"}) {
                if (!colIdx.containsKey(h)) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "模板缺少必需列：「" + h + "」");
                }
            }
            for (int i = headerRowIdx + 1; i <= sheet.getLastRowNum(); i++) {
                Row r0 = sheet.getRow(i);
                if (r0 == null || isBlank(r0)) {
                    continue;
                }
                Map<String, String> row = new LinkedHashMap<>();
                row.put("_excelRow", String.valueOf(i + 1));
                row.put("code", text(fmt, cell(r0, colIdx, "发票代码")));
                row.put("no", text(fmt, cell(r0, colIdx, "发票号码")));
                row.put("status", text(fmt, cell(r0, colIdx, "认证状态")));
                row.put("period", text(fmt, cell(r0, colIdx, "认证所属期", "所属期")));
                row.put("date", text(fmt, cell(r0, colIdx, "认证日期")));
                row.put("reason", text(fmt, cell(r0, colIdx, "转出原因")));
                rows.add(row);
            }
        } catch (IOException e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "认证结果文件解析失败：" + e.getMessage());
        }
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件中没有可导入的数据行");
        }

        int updated = 0;
        List<String> errors = new ArrayList<>();
        for (Map<String, String> row : rows) {
            int excelRow = Integer.parseInt(row.get("_excelRow"));
            try {
                if (applyRow(row)) {
                    updated++;
                }
            } catch (Exception ex) {
                String msg = ex.getMessage() == null ? "处理异常" : ex.getMessage();
                errors.add("第" + excelRow + "行：" + msg + "，该行已跳过");
            }
        }
        log.info("[invoice] 认证结果导入：回写 {} 行，错误 {} 行", updated, errors.size());
        return new ImportResult(updated, errors.size(), errors);
    }

    /** 单行回写；返回 true＝有回写/已达目标态。校验失败抛 BizException（上层转逐行报错）。 */
    private boolean applyRow(Map<String, String> row) {
        String no = row.get("no");
        if (no == null || no.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "发票号码必填");
        }
        // 数电票无代码：空代码归一为空串（与 inv_invoice.invoice_code NOT NULL DEFAULT '' 一致）
        String code = row.get("code") == null ? "" : row.get("code").trim();
        InvInvoice inv = invInvoiceMapper.selectOne(new LambdaQueryWrapper<InvInvoice>()
                .eq(InvInvoice::getInvoiceCode, code)
                .eq(InvInvoice::getInvoiceNo, no.trim())
                .orderByAsc(InvInvoice::getId)
                .last("limit 1"));
        if (inv == null) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "发票代码+号码未找到（代码「" + code + "」号码「" + no + "」）");
        }
        String target = mapStatus(row.get("status"));
        String period = normalizePeriod(row.get("period"));
        LocalDateTime certifyDate = parseDate(row.get("date"));
        List<Long> ids = List.of(inv.getId());
        switch (target) {
            case "CERTIFIED" -> {
                if (period == null) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "已勾选行必须填写认证所属期(如 202611)");
                }
                if (!"CERTIFIED".equals(inv.getCertifyStatus())) {
                    // 委托原守卫：REVERSED 不可复勾、非专票不可抵扣，均由此抛出转逐行报错
                    invoiceService.certify(ids, period);
                }
                // 回写税务平台口径的所属期/认证日期（已勾选票也允许按文件纠正）
                LambdaUpdateWrapper<InvInvoice> uw = new LambdaUpdateWrapper<InvInvoice>()
                        .set(InvInvoice::getCertifyPeriod, period)
                        .eq(InvInvoice::getId, inv.getId());
                if (certifyDate != null) {
                    uw.set(InvInvoice::getCertifyDate, certifyDate);
                }
                invInvoiceMapper.update(null, uw);
                return true;
            }
            case "NOT_CERTIFIED" -> {
                if ("REVERSED".equals(inv.getCertifyStatus())) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "发票已进项转出，不可回置为未勾选");
                }
                invoiceService.cancelCertify(ids);
                return true;
            }
            case "REVERSED" -> {
                String reason = row.get("reason");
                if (reason == null || reason.isBlank()) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "进项转出行必须填写转出原因");
                }
                // 委托原守卫：仅 CERTIFIED 可转出，未勾选票由此抛出转逐行报错
                invoiceService.transferOut(ids, reason);
                return true;
            }
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "无法识别的认证状态：" + row.get("status"));
        }
    }

    /** 状态映射：中文口径优先，兼容直接填英文状态码 */
    private String mapStatus(String s) {
        if (s == null || s.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "认证状态必填（已勾选/未勾选/进项转出）");
        }
        String v = s.trim();
        return switch (v) {
            case "已勾选", "勾选", "已认证", "CERTIFIED" -> "CERTIFIED";
            case "未勾选", "未认证", "取消勾选", "NOT_CERTIFIED" -> "NOT_CERTIFIED";
            case "进项转出", "转出", "REVERSED" -> "REVERSED";
            default -> throw new BizException(ErrorCode.PARAM_INVALID,
                    "无法识别的认证状态「" + v + "」（应为 已勾选/未勾选/进项转出）");
        };
    }

    /** 所属期归一 yyyyMM（兼容 yyyy-MM），空返回 null；非法显式报错（与 certify 统一规则） */
    private String normalizePeriod(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String v = s.trim();
        String ym;
        if (v.matches("\\d{6}")) {
            ym = v;
        } else if (v.matches("\\d{4}-\\d{2}")) {
            ym = v.substring(0, 4) + v.substring(5, 7);
        } else {
            throw new BizException(ErrorCode.PARAM_INVALID, "认证所属期格式不正确：" + s + "（应为 yyyyMM 或 yyyy-MM）");
        }
        int m = Integer.parseInt(ym.substring(4, 6));
        if (m < 1 || m > 12) {
            throw new BizException(ErrorCode.PARAM_INVALID, "认证所属期月份非法：" + s + "（月份须为 01~12）");
        }
        return ym;
    }

    /** 认证日期解析 yyyy-MM-dd（兼容 yyyy/MM/dd），空返回 null */
    private LocalDateTime parseDate(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String v = s.trim().replace('/', '-');
        try {
            return LocalDate.parse(v, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();
        } catch (Exception e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "认证日期格式不正确：" + s + "（应为 yyyy-MM-dd）");
        }
    }

    // 解析工具（与 BudgetItemExcelService 同一形态）

    private Cell cell(Row r, Map<String, Integer> colIdx, String... names) {
        for (String name : names) {
            Integer idx = colIdx.get(name);
            if (idx != null) {
                return r.getCell(idx);
            }
        }
        return null;
    }

    private boolean isBlank(Row r) {
        for (int c = r.getFirstCellNum(); c < r.getLastCellNum(); c++) {
            Cell cell = r.getCell(c);
            if (cell != null && cell.getCellType() != CellType.BLANK
                    && cell.toString() != null && !cell.toString().isBlank()) {
                return false;
            }
        }
        return true;
    }

    private String text(DataFormatter fmt, Cell cell) {
        if (cell == null) {
            return null;
        }
        String v = fmt.formatCellValue(cell).trim();
        return v.isEmpty() ? null : v;
    }
}