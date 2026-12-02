package com.fssc.invoice.action;

import com.fssc.invoice.service.InvHandoverService;
import com.fssc.workflow.event.WfBizAction;
import com.fssc.workflow.event.WfProcessEndedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 发票交接审批收尾（事件编排总线自动注册）。
 * 通过 → APPROVED（待接收）；保管状态转移不在这里——须接收方本人确认（confirm）才更新台账，
 * 审批腿与确认腿分开，确认断开时单据停在待接收。
 */
@Slf4j
@Component("invHandoverBizAction")
@RequiredArgsConstructor
public class InvHandoverBizAction implements WfBizAction {

    private final InvHandoverService invHandoverService;

    @Override
    public Set<String> bizTypes() {
        return Set.of("INV_HANDOVER");
    }

    @Override
    public void execute(WfProcessEndedEvent event) {
        Long id = event.getBizId();
        if (id == null || !"INV_HANDOVER".equals(event.getBizType())) {
            return;
        }
        if (Boolean.TRUE.equals(event.getApproved())) {
            invHandoverService.markApproved(id);
            return;
        }
        if (event.withdrawn()) {
            invHandoverService.markWithdrawn(id);
            return;
        }
        invHandoverService.markRejected(id);
    }
}