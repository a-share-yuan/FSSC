package com.fssc.openapi.linku;

import com.fssc.common.core.Result;
import com.fssc.connector.callback.InboundCallbackVerifier;
import com.fssc.openapi.linku.mapper.LinkuOpenLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 开放通道守卫的双密钥隔离回归。
 *
 * <p>背景：商超通道（{@code /api/open/linku-market/**}）为复用同一套「验签 → 去重 → 执行 → 审计」
 * 实现，给 {@link LinkuOpenGuard} 增加了参数化的 8 参重载。本类锁住两件事：</p>
 * <ol>
 *   <li><b>BCP 通道行为零变化</b>：5 参重载仍取 {@code fssc.linku.secret}，空值仍 401 且不执行动作；</li>
 *   <li><b>两通道密钥互不串用</b>：8 参重载只认传入的那把密钥，不会回落到 BCP 配置。</li>
 * </ol>
 */
@DisplayName("开放通道守卫：BCP 与商超密钥隔离")
class LinkuOpenGuardTest {

    private InboundCallbackVerifier verifier;
    private LinkuOpenProperties props;
    private LinkuOpenGuard guard;

    @BeforeEach
    void setUp() {
        verifier = Mockito.mock(InboundCallbackVerifier.class);
        props = Mockito.mock(LinkuOpenProperties.class);
        LinkuOpenLogMapper logMapper = Mockito.mock(LinkuOpenLogMapper.class);
        guard = new LinkuOpenGuard(verifier, props, logMapper);
    }

    @Test
    @DisplayName("BCP 通道：密钥未配 ⇒ 401，动作不执行")
    void bcpChannelFailsClosedWithoutSecret() {
        when(props.effectiveSecret()).thenReturn(null);
        when(props.secretHint()).thenReturn("提示");
        when(props.maxSkewSeconds()).thenReturn(300L);
        AtomicBoolean executed = new AtomicBoolean(false);

        MockHttpServletResponse resp = new MockHttpServletResponse();
        Result<Object> out = guard.guard(request(), resp, "{}", "QUERY_PAYABLES",
                () -> {
                    executed.set(true);
                    return "ok";
                });

        assertEquals(401, resp.getStatus());
        assertFalse(out.isSuccess());
        assertFalse(executed.get());
        verify(verifier, never()).verify(any(), any(), any(), any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("BCP 通道：验签用 fssc.linku.secret，不受商超密钥影响")
    void bcpChannelUsesItsOwnSecret() {
        when(props.effectiveSecret()).thenReturn("bcp-secret");
        when(props.maxSkewSeconds()).thenReturn(300L);
        when(verifier.verify(any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(InboundCallbackVerifier.Result.pass());

        MockHttpServletResponse resp = new MockHttpServletResponse();
        Result<Object> out = guard.guard(request(), resp, "{}", "QUERY_PAYABLES", () -> "ok");

        assertTrue(out.isSuccess());
        verify(verifier).verify(eq("bcp-secret"), any(), any(), any(), anyLong(), eq(300L));
    }

    @Test
    @DisplayName("商超通道：只认传入密钥，不回落 BCP 配置")
    void marketChannelUsesPassedSecret() {
        when(props.effectiveSecret()).thenReturn("bcp-secret");
        when(props.maxSkewSeconds()).thenReturn(300L);
        when(verifier.verify(any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(InboundCallbackVerifier.Result.pass());

        MockHttpServletResponse resp = new MockHttpServletResponse();
        Result<Object> out = guard.guard(request(), resp, "{}", "SETTLEMENT_BINDING",
                "market-secret", "提示", 300L, () -> "ok");

        assertTrue(out.isSuccess());
        verify(verifier).verify(eq("market-secret"), any(), any(), any(), anyLong(), eq(300L));
        verify(verifier, never()).verify(eq("bcp-secret"), any(), any(), any(), anyLong(), anyLong());
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/open/linku/query/payables");
        req.setContent("{}".getBytes(StandardCharsets.UTF_8));
        req.addHeader("X-BCP-Timestamp", "1700000000");
        req.addHeader("X-BCP-Signature", "sha256=deadbeef");
        return req;
    }
}
