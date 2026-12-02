package com.fssc.expense.action;

import com.fssc.expense.service.CostShareService;
import com.fssc.workflow.event.WfBizAction;
import com.fssc.workflow.event.WfProcessEndedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 独立费用分摊单审批收尾（事件编排总线自动注册，无需 wf_event_action_config 显式行）。
 * <ul>
 *   <li>通过 → {@code applyApproved}：按承担行生成目标组织报销草稿并回写源单分摊状态</li>
 *   <li>驳回 → REJECTED（可改后重提）；申请人撤回 → DRAFT</li>
 * </ul>
 * 生效失败（如源单费用项已不可解析）抛 BizException 冒泡，审批办结失败可见，不生成半套单据。
 */
@Slf4j
@Component("costShareBizAction")
@RequiredArgsConstructor
public class CostShareBizAction implements WfBizAction {

    private final CostShareService costShareService;

    @Override
    public Set<String> bizTypes() {
        return Set.of("COST_SHARE");
    }

    @Override
    public void execute(WfProcessEndedEvent event) {
        Long id = event.getBizId();
        if (id == null || !"COST_SHARE".equals(event.getBizType())) {
            return;
        }
        if (Boolean.TRUE.equals(event.getApproved())) {
            costShareService.applyApproved(id);
            return;
        }
        if (event.withdrawn()) {
            costShareService.markWithdrawn(id);
            return;
        }
        costShareService.markRejected(id, event.getComment());
    }
}
