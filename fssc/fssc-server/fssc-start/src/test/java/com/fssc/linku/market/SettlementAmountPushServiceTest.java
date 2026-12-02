package com.fssc.linku.market;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fssc.common.exception.BizException;
import com.fssc.sharing.entity.SupplierRecon;
import com.fssc.sharing.mapper.SupplierReconMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 权威金额回传：金额口径与失败语义。
 *
 * <p>核心判据是「发出去的两个金额必须与绑定阶段固化的值逐分一致」——
 * 这里既校验调用参数，也校验 payloadJson 里的 totalAmount/jykpTotalAmount，
 * 因为对端会拿这两个字段与登记值对撞，任一错位都会被 400 拒绝。</p>
 */
@DisplayName("商超权威金额回传")
class SettlementAmountPushServiceTest {

    private SupplierReconMapper reconMapper;
    private LinkuMarketOpenClient client;
    private SettlementAmountPushService service;

    @BeforeEach
    void setUp() {
        reconMapper = Mockito.mock(SupplierReconMapper.class);
        client = Mockito.mock(LinkuMarketOpenClient.class);
        service = new SettlementAmountPushService(reconMapper, client, new ObjectMapper());
    }

    @Test
    @DisplayName("未绑定 ⇒ 跳过，不发请求")
    void skipsWhenNotBound() {
        when(reconMapper.selectById(11L)).thenReturn(stmt(null, null, null));

        Map<String, Object> out = service.push(11L);

        assertEquals("SKIPPED", out.get("pushResult"));
        verify(client, never()).registerSettlementAmountResult(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("对账单未确认 ⇒ 跳过（金额未锁定）")
    void skipsWhenNotConfirmed() {
        SupplierRecon stmt = stmt(5001L, "150.00", "30.00");
        stmt.setStatus("SENT");
        when(reconMapper.selectById(11L)).thenReturn(stmt);

        Map<String, Object> out = service.push(11L);

        assertEquals("SKIPPED", out.get("pushResult"));
        verify(client, never()).registerSettlementAmountResult(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("已确认已绑定 ⇒ settlement=AP 权威额，invoice=AP+AR，payload 双字段对齐")
    void pushesApAndCombinedAmounts() throws Exception {
        SupplierRecon stmt = stmt(5001L, "150.00", "30.00");
        when(reconMapper.selectById(11L)).thenReturn(stmt);
        when(reconMapper.updateById(any(SupplierRecon.class))).thenReturn(1);
        when(client.registerSettlementAmountResult(any(), any(), any(), any(), any())).thenReturn(Map.of());

        service.push(11L);

        ArgumentCaptor<BigDecimal> settlement = ArgumentCaptor.forClass(BigDecimal.class);
        ArgumentCaptor<BigDecimal> invoice = ArgumentCaptor.forClass(BigDecimal.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(client).registerSettlementAmountResult(eq(5001L), settlement.capture(), invoice.capture(),
                eq("RC2026120001"), payload.capture());

        assertEquals(0, new BigDecimal("150.00").compareTo(settlement.getValue()));
        assertEquals(0, new BigDecimal("180.00").compareTo(invoice.getValue()));

        JsonNode node = new ObjectMapper().readTree(payload.getValue());
        assertEquals(0, new BigDecimal("150.00").compareTo(node.get("totalAmount").decimalValue()));
        assertEquals(0, new BigDecimal("180.00").compareTo(node.get("jykpTotalAmount").decimalValue()));
        assertEquals("FSSC", node.get("source").asText());
        assertEquals("RC2026120001", node.get("stmtNo").asText());
    }

    @Test
    @DisplayName("回传成功 ⇒ pushStatus=PUSHED，清空错误，次数+1")
    void marksPushedOnSuccess() {
        SupplierRecon stmt = stmt(5001L, "150.00", "30.00");
        stmt.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_BOUND);
        stmt.setLinkuPushTryCount(0);
        when(reconMapper.selectById(11L)).thenReturn(stmt);
        when(reconMapper.updateById(any(SupplierRecon.class))).thenReturn(1);
        when(client.registerSettlementAmountResult(any(), any(), any(), any(), any())).thenReturn(Map.of());

        Map<String, Object> out = service.push(11L);

        assertEquals("PUSHED", out.get("pushResult"));
        ArgumentCaptor<SupplierRecon> captor = ArgumentCaptor.forClass(SupplierRecon.class);
        verify(reconMapper).updateById(captor.capture());
        assertEquals(SupplierRecon.LINKU_PUSH_PUSHED, captor.getValue().getLinkuPushStatus());
        assertEquals(1, captor.getValue().getLinkuPushTryCount());
        assertNull(captor.getValue().getLinkuPushError());
    }

    @Test
    @DisplayName("回传失败 ⇒ FAILED + 错误摘要 + 次数+1，异常上抛，金额不动")
    void marksFailedOnError() {
        SupplierRecon stmt = stmt(5001L, "150.00", "30.00");
        stmt.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_BOUND);
        stmt.setLinkuPushTryCount(2);
        when(reconMapper.selectById(11L)).thenReturn(stmt);
        when(reconMapper.updateById(any(SupplierRecon.class))).thenReturn(1);
        when(client.registerSettlementAmountResult(any(), any(), any(), any(), any()))
                .thenThrow(new BizException(409, "该统一结算单已登记权威金额，不能重复登记"));

        BizException ex = assertThrows(BizException.class, () -> service.push(11L));

        assertEquals(409, ex.getCode());
        ArgumentCaptor<SupplierRecon> captor = ArgumentCaptor.forClass(SupplierRecon.class);
        verify(reconMapper).updateById(captor.capture());
        assertEquals(SupplierRecon.LINKU_PUSH_FAILED, captor.getValue().getLinkuPushStatus());
        assertEquals(3, captor.getValue().getLinkuPushTryCount());
        assertTrue(captor.getValue().getLinkuPushError().contains("不能重复登记"));
        // 金额字段绝不因为回传失败而改动
        assertNull(captor.getValue().getLinkuApAmount());
        assertNull(captor.getValue().getLinkuArExpenseAmount());
    }

    @Test
    @DisplayName("对账单不存在 ⇒ 404")
    void rejectsMissingStatement() {
        when(reconMapper.selectById(11L)).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.push(11L));
        assertEquals(404, ex.getCode());
    }

    private SupplierRecon stmt(Long linkuReconId, String apAmount, String arExpense) {
        SupplierRecon stmt = new SupplierRecon();
        stmt.setId(11L);
        stmt.setReconNo("RC2026120001");
        stmt.setSupplierId(18L);
        stmt.setPeriod("202612");
        stmt.setStatus("CONFIRMED");
        stmt.setLinkuReconId(linkuReconId);
        stmt.setLinkuApAmount(apAmount == null ? null : new BigDecimal(apAmount));
        stmt.setLinkuArExpenseAmount(arExpense == null ? null : new BigDecimal(arExpense));
        return stmt;
    }
}
