package com.fssc.linku.market;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.common.exception.BizException;
import com.fssc.masterdata.entity.MdSupplier;
import com.fssc.masterdata.mapper.MdSupplierMapper;
import com.fssc.openapi.linku.service.LinkuOpenQueryService;
import com.fssc.sharing.entity.SupplierRecon;
import com.fssc.sharing.mapper.SupplierReconMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 商超统一结算单绑定（{@code POST /api/open/linku-market/sync/settlement-binding}）。
 *
 * <h3>为什么需要绑定这一步</h3>
 * FSSC 回传权威金额时必须知道"这条金额属于哪一张统一结算单"。供应商在商超建单时 FSSC 对账单
 * 尚未生成，无法在创建请求里预填 FSSC 单号，因此改为<b>结算单确认后由商超上报绑定</b>：
 * 商超带上本单的 AP 应付单号集合与 AR 费用额，FSSC 用自己的单据复算 AP 权威额并落
 * {@code supplier_recon.linku_recon_id}（唯一），后续回传只按这个锚点走。
 *
 * <h3>编码口径：FSSC 不做供应商编码映射</h3>
 * 调用方在出口处已用 {@code PartnerCodeResolver} 把商超内部编码翻译成 FSSC 的 {@code vendor_code}，
 * 本服务只认自己的 {@code vendor_code}，并用「每张申报单据都必须属于该 vendor + company」
 * 做硬校验 —— 传错供应商时单据集合必然对不上，直接 400，不会把金额记到别人头上。
 *
 * <h3>金额口径（方案 A：只认 AP）</h3>
 * <ul>
 *   <li>{@code settlementAmount} = Σ 申报单据的 {@code ap_service_request.amount}（FSSC 真值）；</li>
 *   <li>{@code invoiceAmount} = {@code settlementAmount} + 商超申报的 AR 费用额（FSSC 不对 AR 背书）；</li>
 *   <li>绑定后金额即锁定：同一结算单再次上报但金额不同 ⇒ 409，不允许改口。</li>
 * </ul>
 *
 * <p>本服务只做绑定与金额固化，不发起回传；回传由 {@code SettlementAmountPushService} 在
 * 对账单进入可推送状态时执行（见批 3）。绑定成功后 {@code linku_push_status=BOUND}。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LinkuMarketSettlementBindingService {

    private final SupplierReconMapper reconMapper;
    private final MdSupplierMapper supplierMapper;
    /**
     * 应付腿查询服务 —— 与商超拉取单据池走<b>同一条 SQL</b>。
     *
     * <p>这一条是硬约束：绑定复算的金额必须等于商超在单据池里看到的金额。曾经计划直接查
     * {@code ap_service_request}，但现网应付腿实际读的是 {@code po_order}（OTC 代，且带
     * 「有发票取发票价税合计」规则），两张表口径不同，直查必然算出与商超不一致的权威额。
     * 复用同一查询服务从根上避免这种错配。</p>
     */
    private final LinkuOpenQueryService queryService;
    private final LinkuMarketOpenProperties props;
    private final SettlementAmountPushService pushService;

    /** 绑定请求（由 Controller 从原始请求体解析，字段名与对外契约一致）。 */
    public record BindingCommand(
            String idempotencyKey,
            Long reconId,
            String reconNo,
            Long companyId,
            String vendorCode,
            String partnerCode,
            String period,
            List<String> apBillNos,
            BigDecimal arExpenseAmount) {
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> bind(BindingCommand cmd) {
        Long tenantId = props.tenantId();
        validateBasics(cmd);

        String period = normalizePeriod(cmd.period());

        MdSupplier supplier = supplierMapper.selectOne(new LambdaQueryWrapper<MdSupplier>()
                .eq(MdSupplier::getSupplierCode, cmd.vendorCode().trim())
                .eq(MdSupplier::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (supplier == null) {
            throw new BizException(400, "FSSC 未建档该供应商：" + cmd.vendorCode());
        }

        SupplierRecon stmt = reconMapper.selectOne(new LambdaQueryWrapper<SupplierRecon>()
                .eq(SupplierRecon::getSupplierId, supplier.getId())
                .eq(SupplierRecon::getPeriod, period)
                .eq(SupplierRecon::getTenantId, tenantId)
                .eq(SupplierRecon::getDelFlag, 0)
                .orderByDesc(SupplierRecon::getId)
                .last("LIMIT 1"));
        if (stmt == null) {
            throw new BizException(400, "FSSC 未生成该供应商该期间的对账单："
                    + cmd.vendorCode() + " / " + cmd.period());
        }
        if (stmt.getCompanyId() != null && !Objects.equals(stmt.getCompanyId(), cmd.companyId())) {
            throw new BizException(400, "对账单所属公司(" + stmt.getCompanyId()
                    + ")与结算单公司(" + cmd.companyId() + ")不一致");
        }

        List<String> billNos = cmd.apBillNos() == null ? List.of() : normalizeBillNos(cmd.apBillNos());

        // 先把"已绑给别的结算单"挡在复算之前：这种情况无论金额多少都必须拒绝，
        // 也没必要去查单据（少一次全表 IN 查询，错误信息也更直接）。
        if (stmt.getLinkuReconId() != null && !stmt.getLinkuReconId().equals(cmd.reconId())) {
            throw new BizException(409, "该 FSSC 对账单已绑定统一结算单 " + stmt.getLinkuReconId()
                    + "，不能改绑 " + cmd.reconId());
        }

        List<PayableRow> bills = loadBills(tenantId, cmd.companyId(), supplier.getSupplierCode(),
                cmd.period(), billNos);
        BigDecimal apAmount = sumAmount(bills);

        BigDecimal arExpense = cmd.arExpenseAmount() == null ? BigDecimal.ZERO : cmd.arExpenseAmount();
        if (arExpense.signum() < 0) {
            throw new BizException(400, "AR 费用额不能为负：" + arExpense.toPlainString());
        }
        BigDecimal invoiceAmount = apAmount.add(arExpense);

        // 幂等 / 改口：同一结算单重复绑定同金额 → 返回既存结果；金额变了 → 409。
        if (stmt.getLinkuReconId() != null) {
            boolean sameAmount = sameMoney(stmt.getLinkuApAmount(), apAmount)
                    && sameMoney(stmt.getLinkuArExpenseAmount(), arExpense);
            if (!sameAmount) {
                throw new BizException(409, "该统一结算单已完成绑定且金额已锁定（AP="
                        + money(stmt.getLinkuApAmount()) + "，AR=" + money(stmt.getLinkuArExpenseAmount())
                        + "），本次上报 AP=" + money(apAmount) + "，AR=" + money(arExpense) + "，不允许改口");
            }
            log.info("[商超绑定] 幂等命中 stmtId={} reconId={}", stmt.getId(), cmd.reconId());
            return response(stmt, true);
        }

        Long boundElsewhere = reconMapper.selectCount(new LambdaQueryWrapper<SupplierRecon>()
                .eq(SupplierRecon::getLinkuReconId, cmd.reconId())
                .ne(SupplierRecon::getId, stmt.getId()));
        if (boundElsewhere != null && boundElsewhere > 0) {
            throw new BizException(409, "统一结算单 " + cmd.reconId() + " 已绑定其他 FSSC 对账单");
        }

        SupplierRecon upd = new SupplierRecon();
        upd.setId(stmt.getId());
        upd.setLinkuReconId(cmd.reconId());
        upd.setLinkuBindTime(java.time.LocalDateTime.now());
        upd.setLinkuApAmount(apAmount);
        upd.setLinkuArExpenseAmount(arExpense);
        upd.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_BOUND);
        upd.setLinkuSyncStatus("SYNCED");
        upd.setLinkuSyncTime(java.time.LocalDateTime.now());
        if (stmt.getCompanyId() == null) {
            upd.setCompanyId(cmd.companyId());
        }
        try {
            int changed = reconMapper.updateById(upd);
            if (changed != 1) {
                throw new BizException(409, "对账单状态已变化，绑定未生效，请重试");
            }
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "唯一键冲突：该对账单或该结算单已被绑定");
        }

        stmt.setLinkuReconId(cmd.reconId());
        stmt.setLinkuApAmount(apAmount);
        stmt.setLinkuArExpenseAmount(arExpense);
        stmt.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_BOUND);
        if (stmt.getCompanyId() == null) {
            stmt.setCompanyId(cmd.companyId());
        }

        log.info("[商超绑定] 成功 stmtId={} stmtNo={} reconId={} reconNo={} vendor={} company={} period={} "
                        + "bills={} apAmount={} arExpense={} status={}",
                stmt.getId(), stmt.getReconNo(), cmd.reconId(), cmd.reconNo(), cmd.vendorCode(),
                cmd.companyId(), period, bills.size(), money(apAmount), money(arExpense), stmt.getStatus());

        // 事务提交后再回传，避免 HTTP 往返占用数据库事务；对账单未 CONFIRMED 时推送服务会自行跳过。
        pushService.pushAfterCommit(stmt.getId());
        return response(stmt, false);
    }

    // ==================== 校验 ====================

    private void validateBasics(BindingCommand cmd) {
        if (cmd == null) {
            throw new BizException(400, "请求体不能为空");
        }
        if (cmd.reconId() == null || cmd.reconId() <= 0) {
            throw new BizException(400, "缺少 reconId");
        }
        if (!StringUtils.hasText(cmd.reconNo())) {
            throw new BizException(400, "缺少 reconNo");
        }
        if (cmd.companyId() == null) {
            throw new BizException(400, "缺少 companyId");
        }
        if (!StringUtils.hasText(cmd.vendorCode())) {
            throw new BizException(400, "缺少 vendorCode（商超须按 FSSC 供应商编码发送，不是自身 partnerCode）");
        }
        if (!StringUtils.hasText(cmd.period())) {
            throw new BizException(400, "缺少 period");
        }
        // 商超侧账期是 YYYY-MM，FSSC 对账单存 yyyyMM：两种都收，统一归一化后再比。
        normalizePeriod(cmd.period());
        // 纯 AR 费用结算单没有 AP 单据：允许 apBillNos 为空，但此时必须有 AR 费用额，
        // 否则就是一张既无应付也无费用的空单，绑定毫无意义。
        boolean noApBills = cmd.apBillNos() == null || cmd.apBillNos().isEmpty();
        BigDecimal declaredAr = cmd.arExpenseAmount();
        if (noApBills && (declaredAr == null || declaredAr.signum() <= 0)) {
            throw new BizException(400,
                    "apBillNos 与 arExpenseAmount 不能同时为空：统一结算单至少要有一张 AP 应付单或一笔 AR 费用");
        }
        if (cmd.apBillNos() != null && cmd.apBillNos().size() > 500) {
            throw new BizException(400, "apBillNos 超过 500 张上限");
        }
    }

    /** 账期归一化：{@code 2026-10} 与 {@code 202610} 都接受，统一返回 {@code 202610}。 */
    private static String normalizePeriod(String raw) {
        String value = raw == null ? "" : raw.trim().replace("-", "");
        if (!value.matches("\\d{4}(0[1-9]|1[0-2])")) {
            throw new BizException(400, "period 必须为 YYYY-MM 或 yyyyMM：" + raw);
        }
        return value;
    }

    private List<String> normalizeBillNos(List<String> raw) {
        Set<String> unique = new LinkedHashSet<>();
        for (String no : raw) {
            if (!StringUtils.hasText(no)) {
                throw new BizException(400, "apBillNos 含空单号");
            }
            unique.add(no.trim());
        }
        return new ArrayList<>(unique);
    }

    /**
     * 按单号回查 FSSC 应付腿，复算 AP 权威额。
     *
     * <p>三重过滤（tenant + company + vendor + period）由 {@link LinkuOpenQueryService#payables}
     * 的 SQL 完成：调用方传错供应商、公司或账期时单据必然查不齐，这里直接拒绝，
     * 不会把金额记到错误的对账单上。</p>
     */
    private List<PayableRow> loadBills(Long tenantId, Long companyId, String vendorCode,
                                       String period, List<String> billNos) {
        if (billNos == null || billNos.isEmpty()) {
            // 纯 AR 费用结算单：没有 AP 单据可查，结算额按 0.00 固化。
            return List.of();
        }
        List<Map<String, Object>> rows = queryService.payables(tenantId, companyId, vendorCode, period, 500);
        Map<String, BigDecimal> amountByBill = new LinkedHashMap<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Object billNo = row.get("sourceBillNo");
                Object amount = row.get("amount");
                if (billNo == null || amount == null) {
                    continue;
                }
                amountByBill.put(String.valueOf(billNo).trim(), toDecimal(amount));
            }
        }
        List<String> missing = new ArrayList<>();
        for (String no : billNos) {
            if (!amountByBill.containsKey(no)) {
                missing.add(no);
            }
        }
        if (!missing.isEmpty()) {
            throw new BizException(400,
                    "以下单据在 FSSC 应付腿不存在或不属于该供应商/公司/账期：" + String.join(",", missing));
        }
        List<PayableRow> out = new ArrayList<>(billNos.size());
        for (String no : billNos) {
            out.add(new PayableRow(no, amountByBill.get(no)));
        }
        return out;
    }

    private BigDecimal sumAmount(List<PayableRow> bills) {
        BigDecimal sum = BigDecimal.ZERO;
        for (PayableRow bill : bills) {
            sum = sum.add(bill.amount());
        }
        return sum;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        return new BigDecimal(String.valueOf(value).trim());
    }

    /** 应付腿的一行（单号 + 权威金额）。 */
    private record PayableRow(String billNo, BigDecimal amount) {
    }

    private static boolean sameMoney(BigDecimal left, BigDecimal right) {
        BigDecimal l = left == null ? BigDecimal.ZERO : left;
        BigDecimal r = right == null ? BigDecimal.ZERO : right;
        return l.compareTo(r) == 0;
    }

    private static String money(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private Map<String, Object> response(SupplierRecon stmt, boolean idempotent) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stmtId", stmt.getId());
        data.put("stmtNo", stmt.getReconNo());
        data.put("stmtStatus", stmt.getStatus());
        data.put("settlementAmount", money(stmt.getLinkuApAmount()));
        data.put("invoiceAmount", money((stmt.getLinkuApAmount() == null ? BigDecimal.ZERO : stmt.getLinkuApAmount())
                .add(stmt.getLinkuArExpenseAmount() == null ? BigDecimal.ZERO : stmt.getLinkuArExpenseAmount())));
        data.put("pushStatus", stmt.getLinkuPushStatus());
        data.put("idempotent", idempotent);
        return data;
    }
}
