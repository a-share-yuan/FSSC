package com.fssc.linku.market;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fssc.common.exception.BizException;
import com.fssc.common.util.HmacSignatures;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 商超版出站客户端（<b>FSSC → LinkU-market</b>）：权威金额回传。
 *
 * <h3>与 BCP 通道的隔离</h3>
 * <ul>
 *   <li>基址 {@code fssc.linku.market.base-url}（默认 {@code http://127.0.0.1:8511}），
 *       与 BCP 的 {@code fssc.bcp.base-url}（8501）互不影响；</li>
 *   <li>密钥 {@code fssc.linku.market.secret}，与 {@code fssc.bcp.secret} 各自独立轮换；</li>
 *   <li>签名算法与头名沿用平台统一口径（{@code HmacSignatures.sign}，与被调方
 *       {@code BcpLinkuOpenGuard} 逐字一致）。</li>
 * </ul>
 *
 * <h3>fail-closed</h3>
 * 未配置密钥或基址时<b>不发出任何请求</b>，直接抛业务异常。绝不回落到默认密钥，
 * 日志与异常文案均不含密钥值。
 *
 * <h3>重试边界</h3>
 * 仅网络异常与 5xx 重试（默认 2 次，退避 200ms×n）；4xx 属确定性错误（参数/归属/状态冲突），
 * 重试只会放大问题，直接上抛并由调用方记录。
 */
@Slf4j
@Component
public class LinkuMarketOpenClient {

    private static final String PATH_SETTLEMENT_AMOUNT_RESULT =
            "/api/open/linku/sync/settlement-amount-result";
    private static final String EVENT_SETTLEMENT_AMOUNT_RESULT = "SETTLEMENT_AMOUNT_RESULT";

    private final LinkuMarketOpenProperties props;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public LinkuMarketOpenClient(LinkuMarketOpenProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.connectTimeoutMs());
        factory.setReadTimeout(props.readTimeoutMs());
        this.restTemplate = new RestTemplate(factory);
    }

    /**
     * 回传权威金额。
     *
     * @param reconId          商超统一结算单主键
     * @param settlementAmount AP 权威应付额（FSSC 按单号集合复算值）
     * @param invoiceAmount    AP 权威额 + 商超申报 AR 费用
     * @param authorityNo      FSSC 供应商对账单号
     * @param payloadJson      权威来源原始 JSON（须含 totalAmount/jykpTotalAmount，对端会校验）
     * @return 被调方返回的 data 节点（含幂等标记等）
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> registerSettlementAmountResult(Long reconId, BigDecimal settlementAmount,
                                                             BigDecimal invoiceAmount, String authorityNo,
                                                             String payloadJson) {
        requireConfigured();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reconId", reconId);
        body.put("settlementAmount", settlementAmount);
        body.put("invoiceAmount", invoiceAmount);
        body.put("authorityNo", authorityNo);
        body.put("payloadJson", payloadJson);
        String raw = toJson(body);
        Object data = exchange(HttpMethod.POST, props.baseUrl() + PATH_SETTLEMENT_AMOUNT_RESULT, raw,
                EVENT_SETTLEMENT_AMOUNT_RESULT).get("data");
        return data instanceof Map ? (Map<String, Object>) data : Map.of();
    }

    // ==================== 传输 ====================

    private Map<String, Object> exchange(HttpMethod method, String url, String rawBody, String eventType) {
        int maxRetries = props.maxRetries();
        RuntimeException last = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                return doExchange(method, url, rawBody, eventType);
            } catch (RetryableFailure e) {
                last = e.cause;
                if (attempt == maxRetries) {
                    break;
                }
                sleepQuietly(200L * (attempt + 1));
                log.warn("[商超通道] 回传失败，准备第 {} 次重试 url={} err={}", attempt + 1, url, e.cause.getMessage());
            }
        }
        log.error("[商超通道] 回传最终失败 url={} event={} err={}", url, eventType,
                last == null ? "unknown" : last.getMessage());
        throw new BizException(500, "商超权威金额回传失败："
                + (last == null ? "unknown" : last.getMessage()));
    }

    private Map<String, Object> doExchange(HttpMethod method, String url, String rawBody, String eventType) {
        long ts = System.currentTimeMillis() / 1000;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application", "json", StandardCharsets.UTF_8));
        headers.set("X-BCP-Timestamp", String.valueOf(ts));
        // 与商超侧 BcpLinkuOpenGuard 同口径：sha256= + hex(HMAC(secret, ts + "." + rawBody))
        headers.set("X-BCP-Signature", HmacSignatures.sign(props.secret(), ts, null, rawBody));
        headers.set("X-BCP-Event-Type", eventType);
        HttpEntity<String> entity = new HttpEntity<>(HttpMethod.POST.equals(method) ? rawBody : null, headers);
        try {
            ResponseEntity<String> resp = restTemplate.exchange(url, method, entity, String.class);
            return parseEnvelope(resp.getBody());
        } catch (HttpStatusCodeException e) {
            int status = e.getStatusCode().value();
            String message = failureMessage(e);
            log.warn("[商超通道] 调用被拒 url={} event={} httpStatus={} message={}",
                    url, eventType, status, message);
            if (status >= 500) {
                throw new RetryableFailure(new BizException(500, message));
            }
            // 4xx：确定性错误，不重试（401 验签/400 参数/409 冲突各有业务含义）
            throw new BizException(status >= 400 && status < 500 ? status : 500, message);
        } catch (ResourceAccessException e) {
            throw new RetryableFailure(new BizException(503, "商超接口不可达：" + e.getMessage()));
        }
    }

    private Map<String, Object> parseEnvelope(String body) {
        Map<String, Object> m = parseJson(body);
        if (!Boolean.TRUE.equals(m.get("success"))) {
            Object message = m.get("message");
            throw new BizException(502, message == null ? "商超接口未返回成功" : String.valueOf(message));
        }
        return m;
    }

    private String failureMessage(HttpStatusCodeException e) {
        Map<String, Object> m = parseJsonQuietly(e.getResponseBodyAsString());
        Object message = m.get("message");
        if (message != null && StringUtils.hasText(String.valueOf(message))) {
            return String.valueOf(message);
        }
        Object code = m.get("code");
        if (code != null && StringUtils.hasText(String.valueOf(code))) {
            return String.valueOf(code);
        }
        return "商超接口调用失败（HTTP " + e.getStatusCode().value() + "）";
    }

    private void requireConfigured() {
        if (!props.hasSecret()) {
            log.warn("商超权威金额回传被拒绝：{}", props.secretHint());
            throw new BizException(503, "商超对接尚未开通，请联系系统管理员完成对接配置后重试");
        }
        if (!StringUtils.hasText(props.baseUrl())) {
            log.warn("商超权威金额回传被拒绝：fssc.linku.market.base-url 为空");
            throw new BizException(503, "商超对接地址未配置，请联系系统管理员");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJson(String body) {
        if (body == null || body.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            throw new BizException(502, "商超接口返回体不是合法 JSON");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonQuietly(String body) {
        if (body == null || body.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String toJson(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new BizException(500, "回传请求体序列化失败：" + e.getMessage());
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 可重试失败的内部标记（网络异常 / 5xx）。 */
    private static final class RetryableFailure extends RuntimeException {
        private final RuntimeException cause;

        private RetryableFailure(RuntimeException cause) {
            super(cause.getMessage(), cause);
            this.cause = cause;
        }
    }
}
