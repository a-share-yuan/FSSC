package com.fssc.framework.spi;

import java.util.List;
import java.util.Map;

/**
 * 【代码级 SPI】待办行后处理扩展点——集团客户定制待办逻辑的标准接入位。
 *
 * <p>使用场景：集团自有待办中心要改字段/加标签/重排序/按外部规则过滤时，
 * 实现一个本接口并注册为 Spring Bean 即可，<b>不改 FSSC 核心代码</b>。</p>
 *
 * <p>调用时机：{@code WfTaskController.buildTodoItems} 组装完标准待办行之后、返回前端之前。
 * 多个实现按 {@code @Order} 顺序串行；某个实现抛异常由 {@link WfSpiRegistry} 隔离并记日志，
 * 不影响其他扩展与标准待办行。</p>
 *
 * <p><b>零回归约定</b>：无实现时注册表直接返回原列表，行为与扩展前完全一致。
 * 实现方应返回新列表或就地修改后返回，不得返回 null（返回 null 被忽略）。</p>
 */
public interface WfTodoExtender {

    /** 扩展点阶段：与待办入口同口径 */
    String STAGE_TODO = "todo";
    String STAGE_TODO_PAGE = "todoPage";

    /**
     * 待办行后处理。
     *
     * @param stage  {@link #STAGE_TODO} 或 {@link #STAGE_TODO_PAGE}
     * @param userId 当前办理人 ID
     * @param items  标准待办行（每行 Map，含 bizType/bizId/taskId/procInstId/单据字段等）
     * @return 处理后的行列表；返回 null 视为放弃修改（保留入参）
     */
    default List<Map<String, Object>> enrich(String stage, Long userId, List<Map<String, Object>> items) {
        return items;
    }
}
