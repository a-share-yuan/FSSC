package com.fssc.invoice.action;

import com.fssc.invoice.service.InvChangeRequestService;
import com.fssc.workflow.event.WfBizAction;
import com.fssc.workflow.event.WfProcessEndedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 发票变更审批收尾（事件编排总线自动注册，无需 wf_event_action_config 显式行）。
 * <ul>
 *   <li>通过 → {@code applyApproved}：复核守卫后调 InvoiceService.applyCorrectEntry 改值生效</li>
 *   <li>驳回 → REJECTED（可改后重提）；申请人撤回 → DRAFT</li>
 * </ul>
 * 生效失败（如审批期间发票被勾稽占用）抛 BizException 冒泡，审批办结失败可见，不改值。
 */
@Slf4j
@Component("invChangeBizAction")
@RequiredArgsConstructor
public class InvChangeBizAction implements WfBizAction {

    private final InvChangeRequestService invChangeRequestService;

    @Override
    public Set<String> bizTypes() {
        return Set.of("INV_CHANGE");
    }

    @Override
    public void execute(WfProcessEndedEvent event) {
        Long id = event.getBizId();
        if (id == null || !"INV_CHANGE".equals(event.getBizType())) {
            return;
        }
        if (Boolean.TRUE.equals(event.getApproved())) {
            invChangeRequestService.applyApproved(id);
            return;
        }
        if (event.withdrawn()) {
            invChangeRequestService.markWithdrawn(id);
            return;
        }
        invChangeRequestService.markRejected(id);
    }
}