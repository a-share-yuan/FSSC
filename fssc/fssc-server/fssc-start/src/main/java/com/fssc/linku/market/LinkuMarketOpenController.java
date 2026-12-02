package com.fssc.linku.market;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fssc.common.core.Result;
import com.fssc.openapi.linku.LinkuOpenGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 商超通道入站端点（<b>LinkU-market → FSSC</b>），前缀 {@code /api/open/linku-market}。
 *
 * <p><b>与 BCP 通道的隔离</b>：BCP 走 {@code /api/open/linku/**} + {@code fssc.linku.secret}；
 * 本通道走 {@code /api/open/linku-market/**} + {@code fssc.linku.market.secret}。
 * 验签实现、去重键、审计表（{@code linku_sync_log}）全部复用
 * {@link LinkuOpenGuard#guard(HttpServletRequest, HttpServletResponse, String, String, String, String, long, LinkuOpenGuard.LinkuAction)}
 * 的参数化重载，因此两侧算法逐字一致、密钥互不影响。</p>
 *
 * <p><b>匿名可达但 fail-closed</b>：本前缀已在 {@code JwtAuthFilter} 白名单内（外部系统无业务 Token），
 * 安全完全由 HMAC 验签把关；未配置 {@code fssc.linku.market.secret} 时一律 401，且不落业务表。</p>
 *
 * <p><b>签名原文</b>：POST 取<b>未经框架二次解析的原始请求体</b>（{@link #readBody}），
 * 否则验签必然与对端签名错位。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/open/linku-market")
@RequiredArgsConstructor
public class LinkuMarketOpenController {

    private static final String EVENT_SETTLEMENT_BINDING = "SETTLEMENT_BINDING";

    private final LinkuOpenGuard guard;
    private final LinkuMarketOpenProperties props;
    private final LinkuMarketSettlementBindingService bindingService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 绑定商超统一结算单到 FSSC 供应商对账单。
     *
     * <p>成功返回 {@code stmtId/stmtNo/settlementAmount/invoiceAmount/pushStatus}；
     * 参数或归属错误 400，绑定冲突 409，验签失败 401。重复上报同金额为幂等成功。</p>
     */
    @PostMapping("/sync/settlement-binding")
    public Result<Object> bind(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String raw = readBody(req);
        return guard.guard(req, resp, raw, EVENT_SETTLEMENT_BINDING,
                props.secret(), props.secretHint(), props.maxSkewSeconds(),
                () -> bindingService.bind(parse(raw)));
    }

    // ==================== 工具 ====================

    private String readBody(HttpServletRequest req) throws IOException {
        try (InputStream in = req.getInputStream()) {
            byte[] buf = in.readAllBytes();
            return buf == null || buf.length == 0 ? "" : new String(buf, StandardCharsets.UTF_8);
        }
    }

    private LinkuMarketSettlementBindingService.BindingCommand parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new com.fssc.common.exception.BizException(400, "请求体不能为空");
        }
        final Map<String, Object> body;
        try {
            body = objectMapper.readValue(raw, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            throw new com.fssc.common.exception.BizException(400, "请求体不是合法 JSON");
        }
        return new LinkuMarketSettlementBindingService.BindingCommand(
                str(body.get("idempotencyKey")),
                longOf(body.get("reconId")),
                str(body.get("reconNo")),
                longOf(body.get("companyId")),
                str(body.get("vendorCode")),
                str(body.get("partnerCode")),
                str(body.get("period")),
                stringList(body.get("apBillNos")),
                decimalOf(body.get("arExpenseAmount")));
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Long longOf(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : Long.parseLong(text);
    }

    private static BigDecimal decimalOf(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : new BigDecimal(text);
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Object value) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof List<?> list)) {
            throw new com.fssc.common.exception.BizException(400, "apBillNos 必须是字符串数组");
        }
        List<String> out = new ArrayList<>(list.size());
        for (Object item : (List<Object>) list) {
            out.add(item == null ? null : String.valueOf(item));
        }
        return out;
    }
}
