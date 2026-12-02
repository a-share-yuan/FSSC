package com.fssc.linku.market;

import com.fssc.common.exception.BizException;
import com.fssc.masterdata.entity.MdSupplier;
import com.fssc.masterdata.mapper.MdSupplierMapper;
import com.fssc.openapi.linku.service.LinkuOpenQueryService;
import com.fssc.sharing.entity.SupplierRecon;
import com.fssc.sharing.mapper.SupplierReconMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商超统一结算单绑定：金额必须由 FSSC 自己的应付单据复算，不能采信调用方上报值。
 *
 * <p>这几条判据都是「转红即事故」的：金额算错会把权威额记到错的对账单上；
 * 归属校验缺失会让 A 供应商的单据绑到 B 供应商的对账单上；幂等缺失会让重推变成二次记账。</p>
 */
@DisplayName("商超结算单绑定：按单号复算 AP 权威额")
class LinkuMarketSettlementBindingServiceTest {

    private static final Long TENANT = 1L;
    private static final Long COMPANY = 1L;
    private static final Long RECON_ID = 5001L;
    private static final Long STMT_ID = 77L;
    private static final String VENDOR = "SUP-006";

    private SupplierReconMapper reconMapper;
    private MdSupplierMapper supplierMapper;
    private LinkuOpenQueryService queryService;
    private LinkuMarketOpenProperties props;
    private SettlementAmountPushService pushService;
    private LinkuMarketSettlementBindingService service;

    @BeforeEach
    void setUp() {
        reconMapper = Mockito.mock(SupplierReconMapper.class);
        supplierMapper = Mockito.mock(MdSupplierMapper.class);
        queryService = Mockito.mock(LinkuOpenQueryService.class);
        props = Mockito.mock(LinkuMarketOpenProperties.class);
        pushService = Mockito.mock(SettlementAmountPushService.class);
        when(props.tenantId()).thenReturn(TENANT);
        service = new LinkuMarketSettlementBindingService(reconMapper, supplierMapper, queryService, props, pushService);
    }

    @Test
    @DisplayName("按单号回查复算：AP=单据合计，invoice=AP+申报AR费用")
    void computesApAmountFromFsscBillsAndLocksBinding() {
        stubSupplier();
        SupplierRecon stmt = statement(null);
        when(reconMapper.selectOne(any())).thenReturn(stmt);
        when(reconMapper.updateById(any(SupplierRecon.class))).thenReturn(1);
        when(queryService.payables(any(), any(), any(), any(), anyInt())).thenReturn(List.of(
                row("YF2026120001", "100.00"),
                row("YF2026120002", "50.00")));

        Map<String, Object> out = service.bind(command(List.of("YF2026120001", "YF2026120002"), "30.00"));

        assertEquals("150.00", out.get("settlementAmount"));
        assertEquals("180.00", out.get("invoiceAmount"));
        assertEquals(STMT_ID, out.get("stmtId"));
        assertEquals(Boolean.FALSE, out.get("idempotent"));

        ArgumentCaptor<SupplierRecon> captor = ArgumentCaptor.forClass(SupplierRecon.class);
        verify(reconMapper).updateById(captor.capture());
        SupplierRecon upd = captor.getValue();
        assertEquals(RECON_ID, upd.getLinkuReconId());
        assertEquals(0, new BigDecimal("150.00").compareTo(upd.getLinkuApAmount()));
        assertEquals(0, new BigDecimal("30.00").compareTo(upd.getLinkuArExpenseAmount()));
        assertEquals(SupplierRecon.LINKU_PUSH_BOUND, upd.getLinkuPushStatus());
        // 绑定成功即排队回传（提交后执行）
        verify(pushService).pushAfterCommit(STMT_ID);
    }

    @Test
    @DisplayName("单据不属于该供应商/公司 ⇒ 拒绝，不写绑定")
    void rejectsBillsNotOwnedByVendor() {
        stubSupplier();
        when(reconMapper.selectOne(any())).thenReturn(statement(null));
        when(queryService.payables(any(), any(), any(), any(), anyInt())).thenReturn(List.of(row("YF2026120001", "100.00")));

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001", "YF2026120002"), "0")));

        assertTrue(ex.getMessage().contains("YF2026120002"), ex.getMessage());
        verify(reconMapper, never()).updateById(any(SupplierRecon.class));
    }

    @Test
    @DisplayName("应付腿查不到的单据（含已作废，SQL 已过滤 VOID）⇒ 拒绝")
    void rejectsBillsMissingFromPayableLeg() {
        stubSupplier();
        when(reconMapper.selectOne(any())).thenReturn(statement(null));
        // 应付腿把 VOID 过滤掉了，商超若仍拿作废单号来绑，只能表现为"查不到"
        when(queryService.payables(any(), any(), any(), any(), anyInt())).thenReturn(List.of());

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001"), "0")));
        assertTrue(ex.getMessage().contains("YF2026120001"), ex.getMessage());
        verify(reconMapper, never()).updateById(any(SupplierRecon.class));
    }

    @Test
    @DisplayName("供应商未建档 ⇒ 400")
    void rejectsUnknownVendor() {
        when(supplierMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001"), "0")));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains(VENDOR), ex.getMessage());
    }

    @Test
    @DisplayName("对账单不存在 ⇒ 400，提示未生成")
    void rejectsMissingStatement() {
        stubSupplier();
        when(reconMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001"), "0")));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("未生成"), ex.getMessage());
    }

    @Test
    @DisplayName("对账单公司与结算单公司不一致 ⇒ 400")
    void rejectsCompanyMismatch() {
        stubSupplier();
        SupplierRecon stmt = statement(null);
        stmt.setCompanyId(36L);
        when(reconMapper.selectOne(any())).thenReturn(stmt);

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001"), "0")));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("公司"), ex.getMessage());
    }

    @Test
    @DisplayName("同结算单同金额重推 ⇒ 幂等，不重复写库")
    void idempotentForSameReconAndAmounts() {
        stubSupplier();
        SupplierRecon stmt = statement(RECON_ID);
        stmt.setLinkuApAmount(new BigDecimal("150.00"));
        stmt.setLinkuArExpenseAmount(new BigDecimal("30.00"));
        when(reconMapper.selectOne(any())).thenReturn(stmt);
        when(queryService.payables(any(), any(), any(), any(), anyInt())).thenReturn(List.of(
                row("YF2026120001", "100.00"),
                row("YF2026120002", "50.00")));

        Map<String, Object> out = service.bind(command(List.of("YF2026120001", "YF2026120002"), "30.00"));

        assertEquals(Boolean.TRUE, out.get("idempotent"));
        verify(reconMapper, never()).updateById(any(SupplierRecon.class));
        verify(pushService, never()).pushAfterCommit(any());
    }

    @Test
    @DisplayName("已绑定后改金额 ⇒ 409，金额不可改口")
    void rejectsAmountChangeAfterBinding() {
        stubSupplier();
        SupplierRecon stmt = statement(RECON_ID);
        stmt.setLinkuApAmount(new BigDecimal("150.00"));
        stmt.setLinkuArExpenseAmount(new BigDecimal("30.00"));
        when(reconMapper.selectOne(any())).thenReturn(stmt);
        when(queryService.payables(any(), any(), any(), any(), anyInt())).thenReturn(List.of(
                row("YF2026120001", "100.00"),
                row("YF2026120002", "50.00")));

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001", "YF2026120002"), "31.00")));
        assertEquals(409, ex.getCode());
        verify(reconMapper, never()).updateById(any(SupplierRecon.class));
    }

    @Test
    @DisplayName("对账单已绑其他结算单 ⇒ 409，不能改绑")
    void rejectsRebindToAnotherRecon() {
        stubSupplier();
        when(reconMapper.selectOne(any())).thenReturn(statement(9999L));

        BizException ex = assertThrows(BizException.class,
                () -> service.bind(command(List.of("YF2026120001"), "0")));
        assertEquals(409, ex.getCode());
        verify(reconMapper, never()).updateById(any(SupplierRecon.class));
    }

    @Test
    @DisplayName("纯 AR 费用结算单：AP 权威额固化为 0.00，invoice=申报费用")
    void bindsPureArSettlementWithZeroApAmount() {
        stubSupplier();
        when(reconMapper.selectOne(any())).thenReturn(statement(null));
        when(reconMapper.updateById(any(SupplierRecon.class))).thenReturn(1);

        Map<String, Object> out = service.bind(new LinkuMarketSettlementBindingService.BindingCommand(
                "RS-202612-002", RECON_ID, "RS-202612-002", COMPANY, VENDOR, "V003", "202612",
                List.of(), new BigDecimal("40.00")));

        assertEquals("0.00", out.get("settlementAmount"));
        assertEquals("40.00", out.get("invoiceAmount"));
        verify(pushService).pushAfterCommit(STMT_ID);
    }

    // ==================== 夹具 ====================

    private void stubSupplier() {
        MdSupplier supplier = new MdSupplier();
        supplier.setId(18L);
        supplier.setSupplierCode(VENDOR);
        supplier.setSupplierName("弘毅贸易有限公司");
        supplier.setTenantId(TENANT);
        when(supplierMapper.selectOne(any())).thenReturn(supplier);
    }

    private SupplierRecon statement(Long linkuReconId) {
        SupplierRecon stmt = new SupplierRecon();
        stmt.setId(STMT_ID);
        stmt.setReconNo("RC2026120001");
        stmt.setSupplierId(18L);
        stmt.setSupplierName("弘毅贸易有限公司");
        stmt.setCompanyId(COMPANY);
        stmt.setPeriod("202612");
        stmt.setStatus("CONFIRMED");
        stmt.setLinkuReconId(linkuReconId);
        stmt.setDelFlag(0);
        return stmt;
    }

    /** 应付腿返回行（与 LinkuOpenQueryMapper.selectPayables 的列别名一致）。 */
    private java.util.Map<String, Object> row(String billNo, String amount) {
        java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("sourceBillNo", billNo);
        row.put("companyId", COMPANY);
        row.put("partnerId", VENDOR);
        row.put("amount", new BigDecimal(amount));
        row.put("status", "APPROVED");
        return row;
    }

    private LinkuMarketSettlementBindingService.BindingCommand command(List<String> billNos, String arExpense) {
        return new LinkuMarketSettlementBindingService.BindingCommand(
                "RS-202612-001", RECON_ID, "RS-202612-001", COMPANY, VENDOR, "V003", "202612",
                billNos, new BigDecimal(arExpense));
    }
}
