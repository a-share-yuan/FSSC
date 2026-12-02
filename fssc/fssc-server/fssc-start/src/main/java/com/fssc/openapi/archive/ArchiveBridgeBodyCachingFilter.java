package com.fssc.openapi.archive;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 档案桥接通道的请求体缓存过滤器。
 *
 * <p><b>为什么必须有它</b>：桥接端的 HMAC 签名原文包含<b>请求体原文</b>，
 * 而 Spring 的 {@code @RequestBody} 反序列化会先把请求流读空 —— 控制器拿到的已是
 * 反序列化后的对象，拿不到原文。档案系统侧签的是<b>它实际发出的那串字节</b>，
 * 服务端必须能取到<b>完全相同</b>的原文，否则验签必然失败。</p>
 *
 * <p>{@code ContentCachingRequestWrapper} 在请求被读取前把 body 缓存下来，
 * 后续 {@code @RequestBody} 与缓存读取读到的是同一份字节。</p>
 *
 * <p>顺序：{@link Ordered#HIGHEST_PRECEDENCE} 之后、普通业务过滤器之前，
 * 保证缓存发生在任何读取 body 的动作之前。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ArchiveBridgeBodyCachingFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/api/archive-bridge/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // 已经是包装过的就不要再包（内层 filter 重复包装会丢失缓存）
        if (request instanceof org.springframework.web.util.ContentCachingRequestWrapper) {
            filterChain.doFilter(request, response);
            return;
        }
        // 缓存上限 2MB：桥接端点的请求体都是 ID 列表 / 小 DTO，远小于此；
        // 设上限是防止将来有人往这个路径 POST 大文件把内存吃光。
        int cacheLimit = 2 * 1024 * 1024;
        filterChain.doFilter(new org.springframework.web.util.ContentCachingRequestWrapper(request, cacheLimit), response);
    }
}
