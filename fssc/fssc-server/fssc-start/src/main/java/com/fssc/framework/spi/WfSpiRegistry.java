package com.fssc.framework.spi;

import com.fssc.common.core.ErrorCode;
import com.fssc.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 工作流代码级 SPI 注册表——{@link WfTodoExtender}/{@link WfApprovalHook} 的统一收口。
 *
 * <p><b>为什么用 ObjectProvider 而非 List 注入</b>：List 注入在无实现 Bean 时会启动失败
 * （Spring 找不到元素类型），ObjectProvider 无实现时返回空流，保证"无扩展 = 零行为变化"。
 * {@code orderedStream()} 尊重 {@code @Order}，扩展点执行顺序可预期。</p>
 *
 * <p><b>异常隔离策略</b>（三条语义刻意不同，集团定制方须理解）：
 * <ul>
 *   <li>待办 enrich 抛异常 → 记日志并保留入参列表，绝不因定制逻辑让待办打不开；</li>
 *   <li>审批 before 抛异常 → 包装为 BizException 上抛，<b>阻断本次审批</b>（风控卡点）；</li>
 *   <li>审批 after 抛异常 → 记日志吞掉，审批已落地不可回退。</li>
 * </ul>
 * </p>
 */
@Component
@RequiredArgsConstructor
public class WfSpiRegistry {

    private static final Logger log = LoggerFactory.getLogger(WfSpiRegistry.class);

    private final ObjectProvider<WfTodoExtender> todoExtenders;
    private final ObjectProvider<WfApprovalHook> approvalHooks;

    /** 待办行后处理：无实现或异常均返回入参（零回归 + 故障隔离） */
    public List<Map<String, Object>> enrichTodo(String stage, Long userId, List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) {
            return items;
        }
        List<Map<String, Object>> result = items;
        for (WfTodoExtender ext : todoExtenders.orderedStream().toList()) {
            try {
                List<Map<String, Object>> r = ext.enrich(stage, userId, result);
                if (r != null) {
                    result = r;
                }
            } catch (Exception e) {
                log.warn("[WF-SPI] 待办扩展 {} 执行失败（已忽略，保留原列表）stage={} userId={}",
                        ext.getClass().getSimpleName(), stage, userId, e);
            }
        }
        return result;
    }

    /** 审批前：任一钩子抛异常即阻断（包装为 403 业务异常，附原始原因） */
    public void beforeApprove(String taskId, boolean approved, Long userId, Map<String, Object> ctx) {
        for (WfApprovalHook hook : approvalHooks.orderedStream().toList()) {
            try {
                hook.before(taskId, approved, userId, ctx);
            } catch (BizException e) {
                throw e; // 业务异常原样上抛，保留错误码与提示
            } catch (Exception e) {
                log.warn("[WF-SPI] 审批前置钩子 {} 拒绝本次审批 taskId={}",
                        hook.getClass().getSimpleName(), taskId, e);
                throw new BizException(ErrorCode.FORBIDDEN,
                        "审批被扩展规则阻断：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            }
        }
    }

    /** 审批后：异常只记日志（审批已落地，不回退） */
    public void afterApprove(String taskId, boolean approved, Long userId, Map<String, Object> ctx) {
        for (WfApprovalHook hook : approvalHooks.orderedStream().toList()) {
            try {
                hook.after(taskId, approved, userId, ctx);
            } catch (Exception e) {
                log.warn("[WF-SPI] 审批后置钩子 {} 执行失败（审批已落地，不回退）taskId={}",
                        hook.getClass().getSimpleName(), taskId, e);
            }
        }
    }
}
