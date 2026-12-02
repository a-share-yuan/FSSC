package com.fssc.framework.spi;

import java.util.Map;

/**
 * 【代码级 SPI】审批办理前后钩子——集团客户在审批落地前后插自定义逻辑的标准接入位。
 *
 * <p>使用场景：集团自有审计/风控要在审批通过前做外部校验（不满足则拒绝），
 * 或在审批落地后同步外部系统（推送待办中心、写审计日志）。</p>
 *
 * <p><b>before 失败语义</b>：实现方抛 {@code RuntimeException} 即阻断本次审批（事务回滚，
 * 由注册表包装为业务异常上抛）——这是"集团风控卡点"的关键能力。
 * <b>after 失败语义</b>：仅记日志、不回滚已完成的审批（审批主链不可因旁路通知失败而回退）。
 * 两个语义刻意不同，实现方须理解清楚。</p>
 *
 * <p>无实现时注册表直接跳过，审批行为与扩展前完全一致（零回归）。</p>
 */
public interface WfApprovalHook {

    /**
     * 审批落地前。抛异常阻断审批。
     *
     * @param taskId   任务 ID
     * @param approved true=通过 false=驳回
     * @param userId   办理人 ID
     * @param ctx      上下文（comment/nextAssignee/bizType/bizId 等，只读约定）
     */
    default void before(String taskId, boolean approved, Long userId, Map<String, Object> ctx) {
        // 默认 no-op
    }

    /**
     * 审批落地后。异常只记日志、不回滚。
     *
     * @param taskId   任务 ID
     * @param approved true=通过 false=驳回
     * @param userId   办理人 ID
     * @param ctx      上下文（只读约定）
     */
    default void after(String taskId, boolean approved, Long userId, Map<String, Object> ctx) {
        // 默认 no-op
    }
}
