package com.fssc.openapi.archive;

import com.fssc.common.core.Result;
import com.fssc.common.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * 档案桥接通道的异常处理（限定路径，优先级高于全局异常处理器）。
 *
 * <p><b>为什么需要单独一个 advice</b>：全局 {@code GlobalExceptionHandler} 把所有异常
 * 收敛为 {@code Result<T>}（HTTP 200 + {@code {code,msg,data}}），这是前端契约。
 * 但档案系统契约层用 {@code RestClient.body(X.class)} 直接反序列化裸对象，
 * 若桥接端点被全局处理器包成 {@code Result}，档案侧拿到的是
 * {@code {code,msg,data}} —— 与目标结构不符，反序列化要么报错要么全为 null，
 * 表现为"接口调不通"或"取到空数据"，极难排查。</p>
 *
 * <p>故本 advice 只处理 {@code /api/archive-bridge/**} 路径，输出<b>裸对象</b>：
 * 成功时返回目标结构，出错时返回 {@code {"error":"...","code":...}} 并带上真实 HTTP 状态码
 * （401/400/404/500），让档案侧的 {@code RestClient} 能按状态码区分
 * "自己传错了"与"服务端故障"。</p>
 *
 * <p>{@link Order} 取最高优先级，确保先于全局处理器命中。</p>
 */
@Slf4j
@Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.fssc.openapi.archive")
public class ArchiveBridgeExceptionAdvice {

    /** 业务异常：按业务码映射 HTTP 状态。 */
    @ExceptionHandler(BizException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleBiz(BizException ex,
                                                                                  HttpServletRequest req,
                                                                                  HttpServletResponse resp) {
        int status = statusOf(ex.getCode());
        log.warn("档案桥接业务异常 uri={} code={} msg={}", req.getRequestURI(), ex.getCode(), ex.getMessage());
        resp.setStatus(status);
        return org.springframework.http.ResponseEntity.status(status)
                .body(Map.of("error", String.valueOf(ex.getMessage()), "code", ex.getCode()));
    }

    /** 兜底异常：500 + 裸错误对象。 */
    @ExceptionHandler(Exception.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleOther(Exception ex,
                                                                                    HttpServletRequest req,
                                                                                    HttpServletResponse resp) {
        log.error("档案桥接内部错误 uri={} err={}", req.getRequestURI(), ex.getMessage(), ex);
        resp.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
        return org.springframework.http.ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", String.valueOf(ex.getMessage()), "code", 500));
    }

    /** 业务码 → HTTP 状态：只放行标准 4xx/5xx，其余按参数错误 400。 */
    private static int statusOf(int code) {
        if (code >= 400 && code <= 599) {
            return code;
        }
        return code >= 500 ? 500 : 400;
    }

    /** 保留 Result 引用，避免误用；桥接端点一律返回裸对象。 */
    @SuppressWarnings("unused")
    private static final Class<?> FORBIDDEN_WRAPPER = Result.class;
}
