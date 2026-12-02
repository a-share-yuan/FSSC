package com.fssc.workflow.action;

import com.fssc.audit.service.AuditTrailService;
import com.fssc.arflow.entity.ArPreInvoice;
import com.fssc.arflow.mapper.ArPreInvoiceMapper;
import com.fssc.customer.entity.CrmCustomer;
import com.fssc.customer.service.CustomerService;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.invoice.entity.InvInvoice;
import com.fssc.framework.facade.InvoiceDomainFacade;
import com.fssc.receivable.entity.RcReceivable;
import com.fssc.receivable.mapper.RcReceivableMapper;
import com.fssc.sharing.service.VoucherService;
import com.fssc.workflow.event.WfBizAction;
import com.fssc.workflow.event.WfProcessEndedEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * 开票审批收尾（事件编排总线）。
 * <p>
 * INVOICE_ISSUE 审批通过 → inv_invoice.status: DRAFT → ISSUED
 */
@Slf4j
@Component("invoiceIssueBizAction")
@RequiredArgsConstructor
public class InvoiceIssueBizAction implements WfBizAction {

    private final InvoiceDomainFacade invoiceFacade;
    private final RcReceivableMapper receivableMapper;
    private final VoucherService voucherService;
    /** 客户档案唯一入口：开票落账只解析、不建户（D-G3-18）。 */
    private final CustomerService customerService;
    private final ArPreInvoiceMapper arPreInvoiceMapper;
    /** 审计扩面：审批最终状态状态跃迁记录 */
    private final AuditTrailService auditTrailService;

    @Override
    public Set<String> bizTypes() {
        return Set.of("INVOICE_ISSUE");
    }

    @Override
    public void execute(WfProcessEndedEvent event) {
        Long invoiceId = event.getBizId();
        if (invoiceId == null) return;
        InvInvoice invoice = invoiceFacade.findById(invoiceId);
        if (invoice == null) {
            log.warn("开票收尾: 不存在的发票 {}", invoiceId);
            return;
        }
        try {
            // 审计扩面：改状态前采集旧值
            String oldStatus = invoice.getStatus();
            String newStatus = Boolean.TRUE.equals(event.getApproved()) ? "ISSUED" : "REJECTED";
            invoiceFacade.updateStatus(invoiceId, newStatus);
            Map<String, Object> auditBefore = new LinkedHashMap<>();
            auditBefore.put("status", oldStatus);
            Map<String, Object> auditAfter = new LinkedHashMap<>();
            auditAfter.put("status", newStatus);
            auditTrailService.recordUpdate(event.getBizType(), invoiceId, invoice.getInvoiceNo(), "inv_invoice",
                    String.valueOf(invoiceId), auditBefore, auditAfter,
                    (Boolean.TRUE.equals(event.getApproved()) ? "审批通过" : "审批驳回")
                            + (event.getComment() == null || event.getComment().isBlank() ? "" : "：" + event.getComment()));
            // 合规开票审批通过 → 生成应收单 + 收入确认凭证（销项闭环）
            if (Boolean.TRUE.equals(event.getApproved())) {
                try {
                    createReceivableAndVoucher(invoice, invoiceId);
                } catch (Exception ex2) {
                    log.error("开票 {} 生成应收单/凭证失败: {}", invoice.getInvoiceNo(), ex2.getMessage(), ex2);
                }
            }
            log.info("发票 {} 审批{}: DRAFT → {}", invoice.getInvoiceNo(),
                    Boolean.TRUE.equals(event.getApproved()) ? "通过" : "驳回",
                    Boolean.TRUE.equals(event.getApproved()) ? "ISSUED" : "REJECTED");
        } catch (Exception ex) {
            log.error("开票 {} 审批收尾失败: {}", invoiceId, ex.getMessage(), ex);
        }
    }

    /** 开票审批通过后生成应收单并确认收入凭证（客户按购买方名称匹配主数据，无则新建） */
    private void createReceivableAndVoucher(InvInvoice invoice, Long invoiceId) {
        BigDecimal amount = invoice.getAmount() == null ? BigDecimal.ZERO : invoice.getAmount();
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            log.warn("开票 {} 金额为 0，跳过应收单生成", invoice.getInvoiceNo());
            return;
        }
        // 修复补充：开票 UI(Invoice.vue 销售开票 tab)将「购买方名称」绑定在 invoiceTitle(发票抬头)，
        // buyerName 多为 NULL——客户解析优先 buyerName，为空回落 invoiceTitle，保证应收单能挂到真实购买方。
        CrmCustomer customer = resolveBuyer(invoice);
        if (customer == null) {
            // 不允许兜底建户：查不到就报错留痕，由人工先把客户档案补对
            throw new IllegalStateException("开票 " + invoice.getInvoiceNo()
                    + " 的购买方无法匹配客户档案（customer_id=" + invoice.getCustomerId()
                    + "，名称=" + invoice.getInvoiceTitle() + "），已中止落账");
        }
        // 双轨应收收敛（D-G3-03）：发票已挂来源应收单时，债权已由来源应收单确认，
        // 不再生成第二条 AR-INV 应收；仅落预制发票供门户提取，避免账龄重复计数。
        // 无来源的发票仍走原逻辑（是否全面单轨待财务口径确认）。
        if (isReceivableSource(invoice.getSourceDocType()) && invoice.getSourceDocId() != null) {
            createPreInvoice(invoice, invoiceId, customer);
            log.info("开票 {} 已关联来源应收单 {}，不重复生成应收", invoice.getInvoiceNo(), invoice.getSourceDocId());
            return;
        }
        RcReceivable rec = new RcReceivable();
        rec.setTenantId(TenantContext.getTenantId());
        rec.setBillNo("AR-INV-" + (invoice.getInvoiceNo() == null ? String.valueOf(invoiceId) : invoice.getInvoiceNo()));
        rec.setCustomerId(customer.getId());
        rec.setBillDate(invoice.getInvoiceDate() != null ? invoice.getInvoiceDate() : LocalDate.now());
        rec.setDueDate(rec.getBillDate().plusDays(30));
        rec.setCurrencyCode(invoice.getCurrencyCode() == null ? "CNY" : invoice.getCurrencyCode());
        rec.setAmount(amount);
        rec.setReceivedAmount(BigDecimal.ZERO);
        rec.setRemainAmount(amount);
        rec.setStatus("NORMAL");
        rec.setSourceDocType("INVOICE_ISSUE");
        rec.setSourceDocId(invoiceId);
        rec.setCompanyId(invoice.getCompanyId());
        receivableMapper.insert(rec);
        voucherService.generateReceivableVoucher(rec);
        // 销项开票闭环：同步落 ar_pre_invoice（INVOICED），供 BCP/CCP 开票数据源提取。
        // 原实现只有应收单+凭证，BCP 侧 AR 发票池永远取不到 FSSC 销售发票（G3 缺陷 D-G3-01）。
        createPreInvoice(invoice, invoiceId, customer);
        log.info("开票 {} 已生成应收单并确认收入凭证", invoice.getInvoiceNo());
    }

    /** 来源单据是否为应收单（兼容历史命名：RC / RC_RECEIVABLE / RECEIVABLE） */
    private boolean isReceivableSource(String sourceDocType) {
        if (sourceDocType == null) return false;
        String v = sourceDocType.trim().toUpperCase();
        return "RC".equals(v) || "RC_RECEIVABLE".equals(v) || "RECEIVABLE".equals(v);
    }

    /** 落预制发票（已开票态），BCP 提取按 ar_pre_invoice 取数 */
    private void createPreInvoice(InvInvoice invoice, Long invoiceId, CrmCustomer customer) {
        String preNo = invoice.getInvoiceNo() == null ? "PI-" + invoiceId : invoice.getInvoiceNo();
        Long dup = arPreInvoiceMapper.selectCount(new LambdaQueryWrapper<ArPreInvoice>()
                .eq(ArPreInvoice::getPreInvoiceNo, preNo));
        if (dup != null && dup > 0) {
            log.info("开票 {} 预制发票已存在，跳过", preNo);
            return;
        }
        BigDecimal tax = invoice.getTaxAmount() == null ? BigDecimal.ZERO : invoice.getTaxAmount();
        BigDecimal total = invoice.getAmount() == null ? BigDecimal.ZERO : invoice.getAmount();
        BigDecimal net = invoice.getNetAmount() != null ? invoice.getNetAmount() : total.subtract(tax);
        ArPreInvoice pi = new ArPreInvoice();
        pi.setTenantId(TenantContext.getTenantId());
        pi.setPreInvoiceNo(preNo);
        pi.setCompanyId(invoice.getCompanyId());
        pi.setCustomerCode(customer.getCustomerCode());
        pi.setCustomerName(customer.getCustomerName());
        pi.setInvoiceType(invoice.getInvoiceType());
        pi.setCcy(invoice.getCurrencyCode() == null ? "CNY" : invoice.getCurrencyCode());
        pi.setAmount(net);
        pi.setTaxAmount(tax);
        pi.setTotalAmount(total);
        pi.setLineCount(1);
        pi.setSplitDim("SINGLE_LINE");
        pi.setStatus(ArPreInvoice.ST_INVOICED);
        pi.setInvoiceNo(invoice.getInvoiceNo());
        pi.setInvoiceDate(invoice.getInvoiceDate() != null ? invoice.getInvoiceDate() : LocalDate.now());
        pi.setPrintedFlag(0);
        pi.setRemark("FSSC 销售开票审批通过自动生成");
        arPreInvoiceMapper.insert(pi);
        log.info("开票 {} 已同步预制发票（ar_pre_invoice）", preNo);
    }

    /**
     *
     * <p>旧实现按名称精确匹配、查不到就 INSERT 一条 {@code CUST+毫秒} 的新客户，
     * 于是「万宸精工股份有限公司」与「C2001 万宸精工股份有限公司」分裂成两个 customer_id，
     * 应收按 customer_id 归集 ⇒ 收款 FIFO 只看到其中一半，账龄/信用/对账单全部分叉（D-G3-18）。
     * 现在：开票单上有 customer_id 就用它；否则按税号 → 名称唯一命中；都不中返回 null 由上层报错。</p>
     */
    private CrmCustomer resolveBuyer(InvInvoice invoice) {
        String name = invoice.getBuyerName() != null && !invoice.getBuyerName().isBlank()
                ? invoice.getBuyerName() : invoice.getInvoiceTitle();
        String taxNo = invoice.getBuyerTaxNo() != null && !invoice.getBuyerTaxNo().isBlank()
                ? invoice.getBuyerTaxNo() : invoice.getTaxNo();
        return customerService.resolveStrict(invoice.getCustomerId(), taxNo, name);
    }
}
