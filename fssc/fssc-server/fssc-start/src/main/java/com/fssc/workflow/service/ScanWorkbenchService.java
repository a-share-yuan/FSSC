package com.fssc.workflow.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.exception.BizException;
import com.fssc.framework.security.LoginUser;
import com.fssc.framework.security.UserContext;
import com.fssc.workflow.entity.WfScanTask;
import com.fssc.workflow.entity.WfTask;
import com.fssc.workflow.mapper.WfScanTaskMapper;
import com.fssc.workflow.mapper.WfTaskMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 扫描工作台＋扫码审批（OPT-29）。
 *
 * <p>形态：在流程节点配置里把节点的 {@code node_type} 置为 {@code SCAN}（扫描确认），该节点的待办
 * 就从普通待办进入扫描工作台；扫描岗确认（可勾选「已扫描」）即置实例变量 {@code isScan=true}
 * 并办结该节点，流程继续往下走。扫码入口按单号定位在途任务后用既有
 * {@code completeByBill} 直接审批，复用批量审批同一条权限与守卫链。</p>
 *
 * <p>未配置扫描节点的租户：工作台为空、扫码入口仍可用（按单号找在途任务），不产生任何副作用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScanWorkbenchService {

    private final WfScanTaskMapper scanTaskMapper;
    private final WfTaskMapper wfTaskMapper;
    private final WfEngineFacade wfEngineFacade;
    /** 扫描节点唯一真相源：wf_node_config.node_type=SCAN（与节点配置页同源，不另建配置表） */
    private final WfNodeConfigResolver nodeConfigResolver;

    // ------------------------------------------------------------------
    // 查询（含镜像同步）
    // ------------------------------------------------------------------

    public PageResult<WfScanTask> page(long pageNum, long pageSize, String keyword) {
        sync();
        LambdaQueryWrapper<WfScanTask> qw = new LambdaQueryWrapper<WfScanTask>()
                .eq(WfScanTask::getStatus, "PENDING");
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(WfScanTask::getBizNo, keyword)
                    .or().like(WfScanTask::getTitle, keyword)
                    .or().like(WfScanTask::getNodeName, keyword));
        }
        qw.orderByDesc(WfScanTask::getId);
        Page<WfScanTask> p = scanTaskMapper.selectPage(Page.of(pageNum, pageSize), qw);
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    /** 按单据汇总的扫描任务（工作台卡片：一张单几个扫描节点、已扫几个） */
    public List<Map<String, Object>> summary() {
        sync();
        List<WfScanTask> pending = scanTaskMapper.selectList(new LambdaQueryWrapper<WfScanTask>()
                .eq(WfScanTask::getStatus, "PENDING")
                .orderByDesc(WfScanTask::getId));
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (WfScanTask t : pending) {
            String key = (t.getBizType() == null ? "" : t.getBizType()) + ":" + t.getBizId();
            Map<String, Object> row = grouped.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("bizType", t.getBizType());
                m.put("bizId", t.getBizId());
                m.put("bizNo", t.getBizNo());
                m.put("title", t.getTitle());
                m.put("amount", t.getAmount());
                m.put("pendingCount", 0);
                m.put("nodes", new ArrayList<String>());
                return m;
            });
            row.put("pendingCount", ((Integer) row.get("pendingCount")) + 1);
            @SuppressWarnings("unchecked")
            List<String> nodes = (List<String>) row.get("nodes");
            nodes.add(t.getNodeName() == null ? t.getNodeKey() : t.getNodeName());
        }
        return new ArrayList<>(grouped.values());
    }

    /**
     * 从 wf_task 镜像同步扫描任务：只认配置为扫描节点的 (model_key, node_key)。
     * 已办结（不在 PENDING）的扫描行落 DONE，避免工作台挂着已处理的死任务。
     */
    @Transactional(rollbackFor = Exception.class)
    public int sync() {
        Set<String> scanPairs = nodeConfigResolver.scanNodeKeys();
        if (scanPairs.isEmpty()) {
            return 0;
        }
        Set<String> models = new HashSet<>();
        for (String pair : scanPairs) {
            int i = pair.indexOf(':');
            if (i > 0) {
                models.add(pair.substring(0, i));
            }
        }
        if (models.isEmpty()) {
            return 0;
        }
        List<WfTask> tasks = wfTaskMapper.selectList(new LambdaQueryWrapper<WfTask>()
                .eq(WfTask::getStatus, "PENDING")
                .in(WfTask::getModelKey, models));
        Set<String> activeTaskIds = new HashSet<>();
        int created = 0;
        for (WfTask t : tasks) {
            if (!scanPairs.contains(t.getModelKey() + ":" + t.getNodeKey())) {
                continue;
            }
            activeTaskIds.add(t.getTaskId());
            WfScanTask exist = scanTaskMapper.selectOne(new LambdaQueryWrapper<WfScanTask>()
                    .eq(WfScanTask::getTaskId, t.getTaskId()).last("LIMIT 1"));
            if (exist == null) {
                WfScanTask st = new WfScanTask();
                st.setTaskId(t.getTaskId());
                st.setProcInstId(t.getProcInstId());
                st.setModelKey(t.getModelKey());
                st.setNodeKey(t.getNodeKey());
                st.setNodeName(t.getNodeName());
                st.setBizType(t.getBizType());
                st.setBizId(t.getBizId());
                st.setBizNo(t.getBizNo());
                st.setTitle(t.getTitle());
                st.setAmount(t.getAmount());
                st.setStatus("PENDING");
                scanTaskMapper.insert(st);
                created++;
            } else if (!"PENDING".equals(exist.getStatus())) {
                WfScanTask upd = new WfScanTask();
                upd.setId(exist.getId());
                upd.setStatus("PENDING");
                scanTaskMapper.updateById(upd);
            }
        }
        // 已不在 PENDING 的扫描行收口（任务在别处办结/流程终止）
        List<WfScanTask> pendingRows = scanTaskMapper.selectList(new LambdaQueryWrapper<WfScanTask>()
                .eq(WfScanTask::getStatus, "PENDING"));
        for (WfScanTask row : pendingRows) {
            if (!activeTaskIds.contains(row.getTaskId())) {
                WfScanTask upd = new WfScanTask();
                upd.setId(row.getId());
                upd.setStatus("DONE");
                scanTaskMapper.updateById(upd);
            }
        }
        return created;
    }

    // ------------------------------------------------------------------
    // 扫描确认 / 扫码审批
    // ------------------------------------------------------------------

    /**
     * 扫描确认：置实例 isScan=true → 办结该扫描任务 → 本行落 SCANNED。
     * 办理人须是该任务的受理人或候选人（与待办办理同一条可见性规则）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void scan(String taskId, String remark) {
        if (taskId == null || taskId.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "taskId 必填");
        }
        LoginUser u = UserContext.getRequired();
        WfScanTask st = scanTaskMapper.selectOne(new LambdaQueryWrapper<WfScanTask>()
                .eq(WfScanTask::getTaskId, taskId).last("LIMIT 1"));
        if (st == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该任务不在扫描池中（节点未配置为扫描确认或尚未同步）");
        }
        if (!"PENDING".equals(st.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该扫描任务已处理，当前状态: " + st.getStatus());
        }
        WfTask t = wfTaskMapper.selectOne(new LambdaQueryWrapper<WfTask>()
                .eq(WfTask::getTaskId, taskId).last("LIMIT 1"));
        if (t == null || !"PENDING".equals(t.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "任务已办结或不存在");
        }
        assertCanOperate(t, u);
        wfEngineFacade.markScan(st.getProcInstId());
        wfEngineFacade.complete(taskId, true,
                remark == null || remark.isBlank() ? "扫描确认" : remark, u.getUserId());
        WfScanTask upd = new WfScanTask();
        upd.setId(st.getId());
        upd.setStatus("SCANNED");
        upd.setScanUserId(u.getUserId());
        upd.setScanUserName(displayName(u));
        upd.setScanTime(LocalDateTime.now());
        upd.setRemark(remark);
        scanTaskMapper.updateById(upd);
        log.info("扫描确认完成：taskId={} 单据 {} 节点 {} 操作人 {}", taskId, st.getBizNo(), st.getNodeKey(), u.getUserId());
    }

    /**
     * 扫码审批：按单号定位在途任务并直接审批（H5/扫码枪扫单据二维码得到单号）。
     * 走 {@code completeByBill}，与列表页「按单据审批」同一条权限/守卫链。
     *
     * @return 定位到的任务信息（bizType/bizId/任务数）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> approveByBillNo(String bizNo, String comment) {
        if (bizNo == null || bizNo.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "单号必填");
        }
        String no = bizNo.trim();
        List<WfTask> tasks = wfTaskMapper.selectList(new LambdaQueryWrapper<WfTask>()
                .eq(WfTask::getBizNo, no)
                .eq(WfTask::getStatus, "PENDING")
                .orderByDesc(WfTask::getId));
        if (tasks.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "单号 " + no + " 没有在途待办任务");
        }
        WfTask t = tasks.get(0);
        LoginUser u = UserContext.getRequired();
        wfEngineFacade.completeByBill(t.getBizType(), t.getBizId(), true,
                comment == null || comment.isBlank() ? "扫码审批" : comment, u.getUserId());
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("bizType", t.getBizType());
        ret.put("bizId", t.getBizId());
        ret.put("bizNo", no);
        ret.put("nodeName", t.getNodeName());
        ret.put("taskCount", tasks.size());
        log.info("扫码审批完成：单号 {} 任务 {} 节点 {} 操作人 {}", no, t.getTaskId(), t.getNodeKey(), u.getUserId());
        return ret;
    }

    /** 扫描任务按单号定位（扫码后先看清楚是哪张单、当前节点，再决定审批） */
    public Map<String, Object> locate(String bizNo) {
        if (bizNo == null || bizNo.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "单号必填");
        }
        String no = bizNo.trim();
        List<WfTask> tasks = wfTaskMapper.selectList(new LambdaQueryWrapper<WfTask>()
                .eq(WfTask::getBizNo, no)
                .eq(WfTask::getStatus, "PENDING")
                .orderByDesc(WfTask::getId));
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("bizNo", no);
        ret.put("found", !tasks.isEmpty());
        ret.put("tasks", tasks);
        return ret;
    }

    private void assertCanOperate(WfTask t, LoginUser u) {
        Long uid = u.getUserId();
        boolean assignee = t.getAssigneeId() != null && t.getAssigneeId().equals(uid);
        String cand = t.getCandidateIds();
        boolean candidate = cand != null && cand.contains("," + uid + ",");
        if (!assignee && !candidate) {
            throw new BizException(ErrorCode.FORBIDDEN, "当前用户不是该扫描任务的受理人或候选人");
        }
    }

    private static String displayName(LoginUser lu) {
        if (lu == null) {
            return null;
        }
        if (lu.getRealName() != null && !lu.getRealName().isBlank()) {
            return lu.getRealName();
        }
        return lu.getUsername();
    }
}
