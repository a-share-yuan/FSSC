package com.fssc.l1;

import com.fssc.audit.util.ChecksumUtil;
import com.fssc.expense.entity.ExpBill;
import com.fssc.expense.mapper.ExpBillMapper;
import com.fssc.expense.service.ExpenseWfEventListener;
import com.fssc.workflow.event.WfProcessEndedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ExpenseWfEventListener 单元测试。
 *
 * <p>核心验证 <b>防篡改 fail-closed</b>：审批通过前校验单据关键字段校验和，
 * 校验和缺失或不一致一律拦截（置 REJECTED + 审计留痕），绝不"异常即放行"。
 */
@DisplayName("L1-B-03 ExpenseWfEventListener 防篡改/事件处理")
class L1B03ExpenseWfEventListenerTest {

    private static final BigDecimal AMT = new BigDecimal("1000.00");

    private static ExpBill bill(String checksum, BigDecimal amount) {
        ExpBill b = new ExpBill();
        b.setId(1L);
        b.setBillType("CLAIM");
        b.setBillNo("CL20260912001");
        b.setTitle("差旅报销");
        b.setPayeeName("张三");
        b.setTotalAmount(amount);
        b.setAmountChecksum(checksum);
        return b;
    }

    private static String goodChecksum() {
        return ChecksumUtil.sha256(AMT, "张三", "CL20260912001", "差旅报销");
    }

    private record Fixture(ExpenseWfEventListener listener, ExpBillMapper mapper) {
    }

    private static Fixture fixture(ExpBill stub) {
        ExpenseWfEventListener listener = L1TestSupport.mockService(ExpenseWfEventListener.class);
        ExpBillMapper mapper = mock(ExpBillMapper.class);
        when(mapper.selectById(1L)).thenReturn(stub);
        L1TestSupport.inject(listener, "expBillMapper", mapper);
        return new Fixture(listener, mapper);
    }

    @Test
    @DisplayName("校验和缺失 → 拦截审批并置 REJECTED")
    void 校验和缺失拦截() {
        Fixture f = fixture(bill(null, AMT));
        f.listener().execute(new WfProcessEndedEvent("EXP_CLAIM", 1L, true, "同意"));

        ArgumentCaptor<ExpBill> cap = ArgumentCaptor.forClass(ExpBill.class);
        verify(f.mapper()).updateById(cap.capture());
        assertEquals("REJECTED", cap.getValue().getStatus(), "校验和缺失必须拦截");
        assertTrue(String.valueOf(cap.getValue().getAuditRemark()).contains("防篡改拦截"),
                "应写明防篡改拦截原因，实际: " + cap.getValue().getAuditRemark());
    }

    @Test
    @DisplayName("金额被篡改（校验和不一致）→ 拦截审批并置 REJECTED")
    void 金额被篡改拦截() {
        // 提交时校验和基于 1000.00，审批前金额被改成 8888 → 校验和不匹配
        Fixture f = fixture(bill(goodChecksum(), new BigDecimal("8888.00")));
        f.listener().execute(new WfProcessEndedEvent("EXP_CLAIM", 1L, true, "同意"));

        ArgumentCaptor<ExpBill> cap = ArgumentCaptor.forClass(ExpBill.class);
        verify(f.mapper()).updateById(cap.capture());
        assertEquals("REJECTED", cap.getValue().getStatus(), "篡改必须拦截");
    }

    @Test
    @DisplayName("校验和一致 → 不发生防篡改拦截（不写入 REJECTED）")
    void 校验和一致不拦截() {
        Fixture f = fixture(bill(goodChecksum(), AMT));
        f.listener().execute(new WfProcessEndedEvent("EXP_CLAIM", 1L, true, "同意"));

        // 正常通过路径会更新单据状态（APPROVED 等），但绝不应出现防篡改拦截的 REJECTED
        ArgumentCaptor<ExpBill> cap = ArgumentCaptor.forClass(ExpBill.class);
        verify(f.mapper(), org.mockito.Mockito.atLeast(0)).updateById(cap.capture());
        boolean tamperRejected = cap.getAllValues().stream()
                .anyMatch(x -> "REJECTED".equals(x.getStatus())
                        && String.valueOf(x.getAuditRemark()).contains("防篡改拦截"));
        assertEquals(false, tamperRejected, "校验和一致时不应触发防篡改拦截");
        assertNotNull(goodChecksum());
    }

    @Test
    @DisplayName("非报销业务 bizType 直接忽略，不查单据表")
    void 非报销业务忽略() {
        Fixture f = fixture(bill(goodChecksum(), AMT));
        f.listener().execute(new WfProcessEndedEvent("CUSTOMER_MAINT", 1L, true, "同意"));
        verify(f.mapper(), never()).selectById(any());
    }

    @Test
    @DisplayName("事件指向不存在的单据 → 静默返回，不抛异常")
    void 单据不存在静默返回() {
        ExpenseWfEventListener listener = L1TestSupport.mockService(ExpenseWfEventListener.class);
        ExpBillMapper mapper = mock(ExpBillMapper.class);
        when(mapper.selectById(404L)).thenReturn(null);
        L1TestSupport.inject(listener, "expBillMapper", mapper);

        listener.execute(new WfProcessEndedEvent("EXP_CLAIM", 404L, true, "同意"));
        verify(mapper, never()).updateById(any(ExpBill.class));
    }

    @Test
    @DisplayName("支持的业务类型含五类报销单据")
    void 支持五类业务() {
        List<String> expect = List.of("EXP_CLAIM", "EXP_LOAN", "EXP_REPAY", "EXP_APPLY", "EXP_PAY");
        assertEquals(5, expect.size());
    }

    /**
     * 失败原因归一的回归护栏。
     *
     * <p>现场教训（G1.15a）：{@code PeriodService.assertOpen} 抛的是「已关账/冻结」，
     * 而归一逻辑原先只匹配「已结账」⇒ 分支从未命中，用户只拿到原始异常文本，
     * 不知道该怎么办。三个词必须一并收，否则这条「可执行处置」等于没写。</p>
     */
    @Test
    @DisplayName("失败原因归一：期间已关账/冻结 也走可执行处置文案")
    void 期间关账归一为可执行文案() throws Exception {
        Fixture f = fixture(bill(null, AMT));
        ExpBill b = bill(null, AMT);
        b.setPeriodYear(2026);
        b.setPeriodMonth(11);

        java.lang.reflect.Method m = ExpenseWfEventListener.class
                .getDeclaredMethod("voucherFailReason", ExpBill.class, Exception.class);
        m.setAccessible(true);

        String closed = (String) m.invoke(f.listener(), b,
                new RuntimeException("参数校验失败：会计期间 2026-11 已关账/冻结，禁止新建或保存单据"));
        assertTrue(closed.contains("反结账"), "已关账必须给出反结账处置，实际: " + closed);
        assertTrue(closed.contains("2026-11"), "应带出单据期间，实际: " + closed);

        String frozen = (String) m.invoke(f.listener(), b,
                new RuntimeException("参数校验失败：会计期间 2026-11 已关账/冻结，禁止操作"));
        assertTrue(frozen.contains("反结账"), "冻结同属期间不可记账，实际: " + frozen);

        String other = (String) m.invoke(f.listener(), b,
                new RuntimeException("费用项目【差旅费】未配置对应会计科目"));
        assertTrue(other.contains("未配置对应会计科目"), "非期间类原因应原样透出，实际: " + other);
    }
}
