package com.fssc.l1;

import com.fssc.common.exception.BizException;
import com.fssc.expense.entity.ExpBill;
import com.fssc.expense.mapper.ExpBillMapper;
import com.fssc.sharing.entity.OpVoucher;
import com.fssc.sharing.entity.OpVoucherLine;
import com.fssc.sharing.mapper.OpVoucherLineMapper;
import com.fssc.sharing.mapper.OpVoucherMapper;
import com.fssc.sharing.service.VoucherService;
import com.fssc.sharing.service.VoucherTemplateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * VoucherService 单元测试：凭证分录的借贷平衡不变量。
 *
 * <p>会计恒等式：Σ借方 == Σ贷方。任何生成路径都必须守住该不变量，
 * 否则凭证无法过账（op_voucher.debit_total / credit_total 由分录汇总推导）。
 */
@DisplayName("L1-B-02 VoucherService 借贷平衡")
class L1B02VoucherServiceTest {

    private static OpVoucherLine line(String direction, String amount) {
        OpVoucherLine l = new OpVoucherLine();
        l.setDirection(direction);
        l.setAmount(new BigDecimal(amount));
        l.setSubjectId(1L);
        return l;
    }

    private static VoucherService svcWith(List<OpVoucherLine> stub) {
        VoucherService svc = L1TestSupport.mockService(VoucherService.class);
        OpVoucherMapper vm = mock(OpVoucherMapper.class);
        OpVoucher v = new OpVoucher();
        v.setId(1L);
        v.setCompanyId(1L);
        when(vm.selectById(anyLong())).thenReturn(v);
        L1TestSupport.inject(svc, "opVoucherMapper", vm);

        OpVoucherLineMapper lm = mock(OpVoucherLineMapper.class);
        when(lm.selectByVoucherId(anyLong())).thenReturn(stub);
        L1TestSupport.inject(svc, "opVoucherLineMapper", lm);
        return svc;
    }

    private static BigDecimal sum(List<OpVoucherLine> lines, String direction) {
        return lines.stream().filter(x -> direction.equals(x.getDirection()))
                .map(OpVoucherLine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    @DisplayName("一借一贷: 借 800 / 贷 800 平衡")
    void 一借一贷平衡() {
        List<OpVoucherLine> lines = svcWith(Arrays.asList(
                line("DEBIT", "800"), line("CREDIT", "800"))).lines(1L);
        assertEquals(2, lines.size());
        BigDecimal dr = sum(lines, "DEBIT");
        BigDecimal cr = sum(lines, "CREDIT");
        assertEquals(0, dr.compareTo(cr), "借贷必须相等，实际 借=" + dr + " 贷=" + cr);
        assertEquals(0, new BigDecimal("800").compareTo(dr));
    }

    @Test
    @DisplayName("多借一贷: 借 300+500 / 贷 800 平衡")
    void 多借一贷平衡() {
        List<OpVoucherLine> lines = svcWith(Arrays.asList(
                line("DEBIT", "300"), line("DEBIT", "500"), line("CREDIT", "800"))).lines(2L);
        BigDecimal dr = sum(lines, "DEBIT");
        BigDecimal cr = sum(lines, "CREDIT");
        assertEquals(0, dr.compareTo(cr));
        assertEquals(0, new BigDecimal("800").compareTo(dr));
    }

    @Test
    @DisplayName("空凭证: 返回空分录")
    void 空凭证() {
        List<OpVoucherLine> lines = svcWith(Collections.emptyList()).lines(3L);
        assertTrue(lines.isEmpty());
    }

    /**
     * 无模板回退的回归护栏。
     *
     * <p>审批回调触发制证时库内仍是 APPROVING（置 APPROVED 在制证之后），此时回退到
     * {@code generate()} 必然撞上它的正面清单（只认 APPROVED/PAID/CLOSED），抛出的
     * 「仅已审批通过的单据可生成凭证，当前状态: APPROVING」与真实原因（没配模板）无关。
     * 现场表现就是「单据已审批、凭证台账却没有凭证」，且无人能看出为什么。</p>
     */
    @Test
    @DisplayName("无模板 + 库内仍 APPROVING → 直接抛可执行文案，不回退到必抛的 generate")
    void 无模板审批中给可执行文案() {
        VoucherService svc = L1TestSupport.mockService(VoucherService.class);

        ExpBill b = new ExpBill();
        b.setId(7L);
        b.setBillNo("JK202611200001");
        b.setStatus("APPROVING");
        b.setTotalAmount(new BigDecimal("5000.00"));
        ExpBillMapper bm = mock(ExpBillMapper.class);
        when(bm.selectById(7L)).thenReturn(b);
        L1TestSupport.inject(svc, "expBillMapper", bm);

        VoucherTemplateService ts = mock(VoucherTemplateService.class);
        when(ts.resolveTemplate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(null);
        L1TestSupport.inject(svc, "voucherTemplateService", ts);

        BizException ex = assertThrows(BizException.class,
                () -> svc.generateByTemplate(7L, "EXP_LOAN"));
        String msg = String.valueOf(ex.getMessage());
        assertTrue(msg.contains("凭证模板"), "必须指出缺的是模板，实际: " + msg);
        assertTrue(msg.contains("EXP_LOAN"), "必须给出期望的 sourceType，实际: " + msg);
        assertFalse(msg.contains("当前状态: APPROVING"),
                "不得再透出与真实原因无关的状态文案，实际: " + msg);
    }
}
