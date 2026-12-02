package com.fssc.linku.market;

import com.fssc.connector.callback.InboundCallbackVerifier;
import com.fssc.openapi.linku.LinkuOpenGuard;
import com.fssc.openapi.linku.mapper.LinkuOpenLogMapper;
import com.fssc.openapi.linku.LinkuOpenProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 商超通道 fail-closed：密钥未注入时一律 401，且不触发任何业务动作。
 *
 * <p>这条判据是通道隔离的地基——只要它成立，"没配密钥的商超端点点不动任何数据"
 * 就是结构性保证，而不是靠调用方自觉。</p>
 */
@DisplayName("商超通道：未配密钥即 fail-closed")
class LinkuMarketOpenControllerTest {

    private InboundCallbackVerifier verifier;
    private LinkuMarketOpenProperties marketProps;
    private LinkuMarketSettlementBindingService bindingService;
    private LinkuMarketOpenController controller;

    @BeforeEach
    void setUp() {
        verifier = Mockito.mock(InboundCallbackVerifier.class);
        LinkuOpenProperties bcpProps = Mockito.mock(LinkuOpenProperties.class);
        LinkuOpenLogMapper logMapper = Mockito.mock(LinkuOpenLogMapper.class);
        marketProps = Mockito.mock(LinkuMarketOpenProperties.class);
        bindingService = Mockito.mock(LinkuMarketSettlementBindingService.class);

        LinkuOpenGuard guard = new LinkuOpenGuard(verifier, bcpProps, logMapper);
        controller = new LinkuMarketOpenController(guard, marketProps, bindingService);
    }

    @Test
    @DisplayName("密钥为空：401，且不验签、不调用绑定服务")
    void rejectsWhenSecretMissing() throws Exception {
        when(marketProps.secret()).thenReturn(null);
        when(marketProps.secretHint()).thenReturn("测试提示");
        when(marketProps.maxSkewSeconds()).thenReturn(300L);

        MockHttpServletRequest req = request();
        MockHttpServletResponse resp = new MockHttpServletResponse();

        controller.bind(req, resp);

        assertEquals(401, resp.getStatus());
        verifyNoInteractions(bindingService);
        verify(verifier, never()).verify(any(), any(), any(), any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("签名不对：401，且不调用绑定服务")
    void rejectsWhenSignatureInvalid() throws Exception {
        when(marketProps.secret()).thenReturn("test-secret");
        when(marketProps.secretHint()).thenReturn("测试提示");
        when(marketProps.maxSkewSeconds()).thenReturn(300L);
        when(verifier.verify(any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(InboundCallbackVerifier.Result.fail("invalid X-BCP-Signature"));

        MockHttpServletRequest req = request();
        MockHttpServletResponse resp = new MockHttpServletResponse();

        controller.bind(req, resp);

        assertEquals(401, resp.getStatus());
        verifyNoInteractions(bindingService);
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST",
                "/api/open/linku-market/sync/settlement-binding");
        req.setContent(("{\"reconId\":5001,\"reconNo\":\"RS-1\",\"companyId\":1,"
                + "\"vendorCode\":\"SUP-006\",\"policy\":\"x\"}").getBytes(StandardCharsets.UTF_8));
        return req;
    }
}
