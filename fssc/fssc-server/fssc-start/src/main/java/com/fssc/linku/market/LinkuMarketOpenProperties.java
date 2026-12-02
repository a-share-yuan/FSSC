package com.fssc.linku.market;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 商超通道（{@code /api/open/linku-market/**}）配置 —— <b>与 BCP 通道完全独立的一组密钥与窗口</b>。
 *
 * <h3>为什么单独一套配置</h3>
 * BCP（制造版，外网）与 LinkU-market（商超版，外网）是两个独立系统，分属不同数据库与进程：
 * <ul>
 *   <li>BCP 走 {@code fssc.linku.secret}（{@code FSSC_LINKU_SECRET}）；</li>
 *   <li>商超走 {@code fssc.linku.market.secret}（{@code FSSC_LINKU_MARKET_SECRET}）。</li>
 * </ul>
 * 共用一把密钥的后果是任一侧轮换都会打断另一侧，且无法按系统独立吊销。
 * 验签算法、头名、时间窗口径与 BCP 通道逐字一致（复用 {@code LinkuOpenGuard} 的参数化重载），
 * 差异只在配置键与 URL 前缀 {@code /api/open/linku-market}。
 *
 * <p><b>配置键用点分隔</b>（{@code fssc.linku.market.secret}）而不是短横线：Spring 的环境变量
 * 松散绑定会把 {@code FSSC_LINKU_MARKET_SECRET} 解析为 {@code fssc.linku.market.secret}，
 * 含短横线的键在环境变量下容易被写成不生效的名字。</p>
 *
 * <p>未配置密钥即 fail-closed：全部商超端点 401，且不写业务表、不写审计。
 * 日志与错误文案均不打印密钥值。</p>
 */
@Slf4j
@Component
public class LinkuMarketOpenProperties {

    /** 商超通道共享密钥（须与 LinkU-market 侧 {@code bcp.linku.secret} 同值）。 */
    @Value("${fssc.linku.market.secret:}")
    private String secret;

    /** 缺省租户（商超请求不带 tenantId，按此过滤/落值）。 */
    @Value("${fssc.linku.market.tenant-id:1}")
    private Long tenantId;

    /** 验签时间窗（秒）：|now − X-BCP-Timestamp| 超窗即 400。 */
    @Value("${fssc.linku.market.max-skew-seconds:300}")
    private long maxSkewSeconds;

    /** 商超版基址（门户进程 8511）。出站回传权威金额时使用。 */
    @Value("${fssc.linku.market.base-url:http://127.0.0.1:8511}")
    private String baseUrl;

    /** 出站连接超时（毫秒）。 */
    @Value("${fssc.linku.market.connect-timeout-ms:5000}")
    private int connectTimeoutMs;

    /** 出站读超时（毫秒）。 */
    @Value("${fssc.linku.market.read-timeout-ms:15000}")
    private int readTimeoutMs;

    /** 出站失败重试次数（仅网络异常与 5xx；4xx 不重试）。 */
    @Value("${fssc.linku.market.max-retries:2}")
    private int maxRetries;

    /** 密钥缺失时的运维提示（不含密钥值）。 */
    public static final String SECRET_HINT =
            "未注入商超通道共享密钥：配置 fssc.linku.market.secret（环境变量 FSSC_LINKU_MARKET_SECRET）为空";

    @PostConstruct
    public void checkSecret() {
        if (!hasSecret()) {
            log.warn("{} —— 全部 /api/open/linku-market/** 端点将以 401 拒绝（fail-closed）；"
                    + "需对接商超统一结算单绑定时注入密钥并重启。", SECRET_HINT);
        }
    }

    public boolean hasSecret() {
        return StringUtils.hasText(secret);
    }

    public String secret() {
        return StringUtils.hasText(secret) ? secret : null;
    }

    public String secretHint() {
        return SECRET_HINT;
    }

    public Long tenantId() {
        return tenantId;
    }

    public long maxSkewSeconds() {
        return maxSkewSeconds;
    }

    /** 基址去掉尾部 '/'，避免拼出双斜杠。 */
    public String baseUrl() {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "";
        }
        String value = baseUrl.trim();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public int connectTimeoutMs() {
        return connectTimeoutMs;
    }

    public int readTimeoutMs() {
        return readTimeoutMs;
    }

    public int maxRetries() {
        return Math.max(0, maxRetries);
    }
}
