package com.fssc.workflow.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fssc.common.core.ErrorCode;
import com.fssc.common.core.PageResult;
import com.fssc.common.entity.TenantAuditBase;
import com.fssc.common.exception.BizException;
import com.fssc.common.util.AssertUtil;
import com.fssc.framework.tenant.TenantContext;
import com.fssc.workflow.entity.WfBusinessFlow;
import com.fssc.workflow.entity.WfModel;
import com.fssc.workflow.entity.WfNodeConfig;
import com.fssc.workflow.entity.WfProcessConfig;
import com.fssc.workflow.mapper.WfBusinessFlowMapper;
import com.fssc.workflow.mapper.WfModelMapper;
import com.fssc.workflow.mapper.WfNodeConfigMapper;
import com.fssc.workflow.mapper.WfProcessConfigMapper;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.PostConstruct;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/** 流程模型（wf_model，BPMN 草稿，带 tenant_id）。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WfModelService {

    private final WfModelMapper modelMapper;
    private final WfBusinessFlowMapper wfBusinessFlowMapper;
    /** OPT-06 一键复制：节点配置与路由绑定随模型一起克隆 */
    private final WfNodeConfigMapper nodeConfigMapper;
    private final WfProcessConfigMapper processConfigMapper;
    private final WfBpmnTemplateService bpmnTemplateService;
    private final RepositoryService repositoryService;
    /** 每次真实部署把 XML 快照 + 统一 diff 落到仓库目录，流程变更可追溯 */
    private final WfBpmnRepoService bpmnRepoService;
    /** 发布时统计在途旧实例，写进发布日志 */
    private final WfQueryService wfQueryService;
    /** A4：assign_type 可解析性 fast-fail——部署前拒绝"无默认方案的 POST/EXPRESSION 节点" */
    private final WfAssigneeTypeGuard assigneeTypeGuard;

    public PageResult<WfModel> page(long pageNum, long pageSize, String keyword, String category, String status) {
        LambdaQueryWrapper<WfModel> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(WfModel::getModelKey, keyword)
                    .or().like(WfModel::getModelName, keyword));
        }
        if (category != null && !category.isBlank()) {
            qw.eq(WfModel::getCategory, category);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(WfModel::getStatus, status);
        }
        qw.orderByDesc(WfModel::getId);
        Page<WfModel> p = modelMapper.selectPage(Page.of(pageNum, pageSize), qw);
        return PageResult.of(p.getRecords(), p.getTotal(), pageNum, pageSize);
    }

    public WfModel detail(Long id) {
        WfModel m = modelMapper.selectById(id);
        if (m == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型不存在: " + id);
        }
        return m;
    }

    /**
     * 必填办结（批次 2C，与前端 FlowConfig「基本信息」表单 / GenericList 流程模型弹窗同一规则）：
     * modelKey 既是 BPMN 的 process key，也是 wf_node_config / wf_process_config 的关联键，留空即挂不上节点。
     */
    private void validateKeyAndName(WfModel model) {
        AssertUtil.notBlank(model.getModelKey(), ErrorCode.PARAM_INVALID, "请输入模型编码");
        AssertUtil.notBlank(model.getModelName(), ErrorCode.PARAM_INVALID, "请输入模型名称");
    }

    public Long create(WfModel model) {
        validateKeyAndName(model);
        long dup = modelMapper.selectCount(new LambdaQueryWrapper<WfModel>()
                .eq(WfModel::getModelKey, model.getModelKey()));
        if (dup > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型标识已存在: " + model.getModelKey());
        }
        model.setId(null);
        if (model.getVersion() == null) {
            model.setVersion(1);
        }
        if (model.getStatus() == null) {
            model.setStatus("DRAFT");
        }
        modelMapper.insert(model);
        return model.getId();
    }

    public void update(WfModel model) {
        WfModel old = modelMapper.selectById(model.getId());
        if (old == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型不存在: " + model.getId());
        }
        // 整单更新（前端提交完整对象），故与 create 同一规则拦空；publish() 走独立对象不经过本方法
        validateKeyAndName(model);
        boolean redeploy = model.getBpmnXml() != null && !model.getBpmnXml().isBlank()
                && !model.getBpmnXml().equals(old.getBpmnXml());
        // A4 fast-fail：仅重部署路径校验（与 publish 同一规则），且同样先于写库，
        // 避免"库已改、部署被拒"的不一致态；纯字段更新（不重部署）不受影响。
        if (redeploy) {
            assigneeTypeGuard.assertModelAssigneesResolvable(old.getModelKey());
        }
        modelMapper.updateById(model);
        // 流程定义变化 → 重新部署（新版本），保证业务即时使用最新流程
        if (redeploy) {
            deployToEngine(model, old);
        }
    }

    /**
     * 发布（UC09）：写入 BPMN 并<b>无条件</b>重新部署到 Flowable。
     *
     * <p>区别于 {@link #update} 的「仅当内容变化才部署」——发布是用户的显式动作，即便内容与
     * 库中相同也应保证引擎里存在可用的流程定义。
     *
     * <p><b>修复背景</b>：设计器 {@code /wf/designer/publish} 原实现直接
     * {@code modelMapper.updateById}，绕过了本 Service 的部署分支，导致
     * {@code wf_model.deploy_id} 长期为 NULL —— FA_DISPOSE / INV_DISPOSE / CLAIM_G1 等
     * {@code source=TEMPLATE} 的流程<b>从未真正部署进引擎</b>（实例数恒为 0），改了 BPMN 也不生效。
     * 本次改由 Controller 调用本方法，使"发布"名副其实。
     *
     * @param model 含 id 与 bpmnXml；version 由本方法在部署成功后 +1（调用方无需预设）
     */
    public void publish(WfModel model) {
        WfModel old = modelMapper.selectById(model.getId());
        if (old == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型不存在: " + model.getId());
        }
        if (model.getBpmnXml() == null || model.getBpmnXml().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "发布失败：BPMN 内容为空");
        }
        // A4 fast-fail：必须在写库之前校验——publish 先 updateById 再部署，
        // 若部署前才抛错会留下"库中新 XML、引擎中旧定义"的不一致态。
        assigneeTypeGuard.assertModelAssigneesResolvable(old.getModelKey());
        modelMapper.updateById(model);
        deployToEngine(model, old);
    }

    /** 部署到 Flowable 并回写 deploy_id / proc_def_id / version */
    private void deployToEngine(WfModel model, WfModel old) {
        try {
            String key = old.getModelKey();
            String tid = EngineTenantScope.tenantStr();
            if (tid == null) {
                // 发布必须在租户上下文内。无租户部署会写出 TENANT_ID_ 为空的定义，
                // 之后本租户按租户谓词永远查不到它——"发布了却不生效"最难排查的一类。
                throw new BizException(ErrorCode.PARAM_INVALID, "发布失败：缺少租户上下文，无法按租户部署流程定义");
            }
            // (A)：部署打租户。此前四个部署点从未调用 tenantId(...)，
            // 而 wf_model 的唯一键是 (tenant_id, model_key)——两个租户可有同名 model_key，
            // 谁后部署谁接管 latestVersion()，A 家改流程会作用到 B 家的在办与新发起实例。
            Deployment dep = repositoryService.createDeployment()
                    .addString(key + ".bpmn20.xml", model.getBpmnXml())
                    .name(model.getModelName() == null ? key : model.getModelName())
                    .tenantId(tid)
                    .deploy();
            var pd = EngineTenantScope.definitionQuery(repositoryService)
                    .deploymentId(dep.getId()).singleResult();
            WfModel upd = new WfModel();
            upd.setId(model.getId());
            upd.setDeployId(dep.getId());
            upd.setProcDefId(pd == null ? null : pd.getId());
            upd.setVersion(old.getVersion() == null ? 2 : old.getVersion() + 1);
            modelMapper.updateById(upd);
            log.info("流程模型已重新部署: key={}, version={}, deploymentId={}",
                    key, upd.getVersion(), dep.getId());
            // 仓库化落盘 + 在途旧实例计数：属可追溯性增强，任何失败都不回滚发布、不影响业务
            try {
                long inFlight = wfQueryService.countRunningOld(key, pd == null ? null : pd.getId());
                bpmnRepoService.recordPublish(old, model.getBpmnXml(), upd.getVersion(),
                        dep.getId(), pd == null ? null : pd.getId(), (int) inFlight);
                if (inFlight > 0) {
                    log.warn("发布后仍有 {} 个在途实例按旧版本流程执行 modelKey={} newProcDefId={}",
                            inFlight, key, pd == null ? null : pd.getId());
                }
            } catch (Exception repoEx) {
                log.warn("BPMN 发布记录/在途统计失败 modelKey={}", key, repoEx);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception ex) {
            log.error("流程模型重新部署失败 modelKey={}", old.getModelKey(), ex);
            throw new BizException(ErrorCode.PARAM_INVALID, "BPMN 部署失败: " + ex.getMessage());
        }
    }

    /** 模板同步：把 wf_business_flow（需求标准流程）合并为 wf_model 模型（source=TEMPLATE）；已存在则刷新 bpmn_xml（模板生成规则变化时生效） */
    @PostConstruct
    public void initSync() {
        TenantContext.runIgnoreTenant(this::syncFromTemplates);
    }

    public void syncFromTemplates() {
        try {
            List<WfBusinessFlow> flows = wfBusinessFlowMapper.selectList(null);
            for (WfBusinessFlow f : flows) {
                if (f.getNodeJson() == null || f.getNodeJson().isBlank()) continue;
                String key = f.getBizType();
                String xml = bpmnTemplateService.build(f.getFlowName(), key, f.getNodeJson());
                WfModel exist = modelMapper.selectOne(new LambdaQueryWrapper<WfModel>()
                        .eq(WfModel::getModelKey, key).last("limit 1"));
                if (exist != null) {
                    // 已存在：仅当 BPMN 生成规则变化（内容不同）时刷新，保持版本号+1
                    if (exist.getBpmnXml() == null || !exist.getBpmnXml().equals(xml)) {
                        WfModel upd = new WfModel();
                        upd.setId(exist.getId());
                        upd.setBpmnXml(xml);
                        upd.setVersion(exist.getVersion() == null ? 2 : exist.getVersion() + 1);
                        modelMapper.updateById(upd);
                        log.info("模板模型刷新 bpmn: key={}, version={}", key, upd.getVersion());
                    }
                    continue;
                }
                WfModel m = new WfModel();
                m.setTenantId(f.getTenantId());
                m.setModelKey(key);
                m.setModelName(f.getFlowName());
                // category 留空＝未归业务域。曾经写死 "TEMPLATE"，那是 source 的取值串进了分类列，
                // 导致流程配置页「分类」显示成别的字段的内容（历史 18 行同因，需数据侧订正）。
                m.setBizType(key);
                m.setSource("TEMPLATE");
                m.setBpmnXml(xml);
                m.setVersion(1);
                m.setStatus("ACTIVE");
                modelMapper.insert(m);
            }
        } catch (Exception ex) {
            log.error("业务流程模板同步到模型失败", ex);
        }
    }

    /**
     * 启用/停用模型，并联动 Flowable 流程定义的激活/挂起（OPT-04）。
     *
     * <p>只改 {@code wf_model.status} 时引擎不认这张配置表——停用后
     * {@code startProcessInstanceByKey} 照样能发起（启动侧 {@code rejectIfModelOffline}
     * 是第一道闸，这里的 suspend 是第二道，双保险）。
     *
     * <p>定义取法与启动入口统一规则：本租户 {@code latestVersion()}（见 {@link EngineTenantScope}）。
     * 从未部署（查无定义）只改状态不报错。<b>不级联挂起在途实例</b>——与 {@link #delete}
     * 的"不替用户终止在途"统一规则，启停只管后续新发起的单据。
     *
     * <p>引擎动作先于改状态：引擎调用失败则整体不动，避免留下"库已停用、引擎仍可启动"的半态。
     */
    public void enable(Long id, boolean enable) {
        WfModel old = modelMapper.selectById(id);
        if (old == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型不存在: " + id);
        }
        ProcessDefinition def = EngineTenantScope.definitionQuery(repositoryService)
                .processDefinitionKey(old.getModelKey()).latestVersion().singleResult();
        if (def != null) {
            try {
                // 幂等：已挂起/已激活时不再重复调用（引擎对重复操作会抛异常）
                if (enable) {
                    if (def.isSuspended()) {
                        repositoryService.activateProcessDefinitionById(def.getId());
                    }
                } else if (!def.isSuspended()) {
                    repositoryService.suspendProcessDefinitionById(def.getId());
                }
            } catch (Exception ex) {
                log.error("流程定义{}失败 modelKey={} procDefId={}",
                        enable ? "激活" : "挂起", old.getModelKey(), def.getId(), ex);
                throw new BizException(ErrorCode.PARAM_INVALID,
                        (enable ? "启用" : "停用") + "流程定义失败: " + ex.getMessage());
            }
        }
        WfModel m = new WfModel();
        m.setId(id);
        m.setStatus(enable ? "DEPLOYED" : "DISABLED");
        modelMapper.updateById(m);
        log.info("流程模型已{} modelKey={} id={} procDefId={}",
                enable ? "启用" : "停用", old.getModelKey(), id, def == null ? null : def.getId());
    }

    /**
     * 删除模型（物理删，删后释放 model_key 唯一键，见 {@code WfModelMapper.hardDelete} 注释）。
     *
     * <p>先拦在途实例。原实现一句 {@code modelMapper.hardDelete(id)} 裸删，
     * 于是「删模型带在途单」：wf_model 行没了，在跑实例的 {@code proc_inst_id} 仍在引擎里推进，
     * 而节点配置按 model_key 关联（{@code wf_node_config}/{@code wf_process_config}）从此解析不到——
     * 催办/超时/改派这类按节点配置驱动的动作静默失效，单据既不推进也不报警，只在待办里发臭
     * 册载"节点配置失效永不催办"。修法取<b>禁删</b>而非软删：本表 status 名称表
     * （DRAFT/ACTIVE/DEPLOYED/DISABLED，同 {@link #enable}）里没有"已删除"一格，
     * 新造状态会污染所有按 status 过滤的读侧，而"停用"诉求 {@code enable(id,false)} 已是独立动作。
     *
     * <p>在途规则复用类内既有 {@code wfQueryService.countRunningOld(modelKey, null)}
     * （＝{@code wf_instance.model_key = 本模型 && status='RUNNING'}，发布时统计在途旧实例用的
     * 同一个方法、同一张表，不再另立第二套规则）；租户条件由拦截器注入，只数本租户自己的实例。
     *
     * <p>【不做的事】不级联删节点配置、不替用户终止在途实例——那是两码事，需要人工决定。
     */
    public void delete(Long id) {
        WfModel m = modelMapper.selectById(id);
        if (m == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型不存在: " + id);
        }
        long inFlight = wfQueryService.countRunningOld(m.getModelKey(), null);
        if (inFlight > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "该模型有 " + inFlight + " 个在途实例，禁止删除："
                            + "删除会让节点配置按 model_key 失效、在途单既不催办也不推进。"
                            + "请先办结或终止在途实例；只是不想再被使用的话请改用「停用」。modelKey="
                            + m.getModelKey());
        }
        modelMapper.hardDelete(id);
        log.info("流程模型已删除 modelKey={} id={}（删除前在途实例数=0）", m.getModelKey(), id);
    }

    /**
     * 一键复制（OPT-06）：克隆模型 + 节点配置 + 路由绑定，产出可独立演进的草稿副本。
     *
     * <p>副本 {@code version=1 / status=DRAFT}，不携带 deploy_id/proc_def_id，须人工发布后才进引擎；
     * <b>不复制在途实例</b>。租户字段直接取用源行（克隆属本租户内的配置动作）。
     *
     * <p>两处刻意的安全口径：
     * <ul>
     *   <li>BPMN 里的 {@code process id} 同步改写为新 model_key——引擎按 XML 里的 process id
     *       登记定义 key，不改写则副本一旦发布会以<b>源 key</b> 部署新版本，直接接管源流程的在办与新单；</li>
     *   <li>克隆出的路由行 {@code status=DISABLED}——{@code resolveModelKey} 只读 NORMAL，
     *       若直接取用 NORMAL，同 bizType 同 priority 的副本行会立刻参与路由竞争，复制动作本身就改变了线上流向。
     *       副本启用由人工在「流程绑定」里显式打开。</li>
     * </ul>
     *
     * @param newModelKey 新模型编码；留空则按 源编码_COPY（冲突时 _COPY2/_COPY3…）自动生成
     * @param newModelName 新模型名称；留空则 源名称＋"副本"
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> copy(Long id, String newModelKey, String newModelName) {
        WfModel src = modelMapper.selectById(id);
        if (src == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型不存在: " + id);
        }
        String key = newModelKey == null ? "" : newModelKey.trim();
        if (key.isEmpty()) {
            String base = src.getModelKey() + "_COPY";
            key = base;
            for (int i = 2; keyExists(key); i++) {
                if (i > 99) {
                    throw new BizException(ErrorCode.PARAM_INVALID,
                            "自动生成的模型编码均已占用，请手动指定一个新编码");
                }
                key = base + i;
            }
        } else if (keyExists(key)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型标识已存在: " + key);
        }
        if (key.length() > 64) {
            throw new BizException(ErrorCode.PARAM_INVALID, "模型标识不能超过 64 个字符");
        }

        WfModel copy = new WfModel();
        BeanUtils.copyProperties(src, copy);
        resetAudit(copy);
        copy.setModelKey(key);
        copy.setModelName(newModelName == null || newModelName.isBlank()
                ? src.getModelName() + "副本" : newModelName.trim());
        copy.setVersion(1);
        copy.setStatus("DRAFT");
        copy.setDeployId(null);
        copy.setProcDefId(null);
        copy.setTenantId(src.getTenantId());
        copy.setBpmnXml(rewriteProcessKey(src.getBpmnXml(), key));
        modelMapper.insert(copy);

        List<WfNodeConfig> nodes = nodeConfigMapper.selectList(new LambdaQueryWrapper<WfNodeConfig>()
                .eq(WfNodeConfig::getModelKey, src.getModelKey()));
        for (WfNodeConfig n : nodes) {
            WfNodeConfig c = new WfNodeConfig();
            BeanUtils.copyProperties(n, c);
            resetAudit(c);
            c.setModelKey(key);
            c.setTenantId(n.getTenantId());
            nodeConfigMapper.insert(c);
        }

        List<WfProcessConfig> routes = processConfigMapper.selectList(new LambdaQueryWrapper<WfProcessConfig>()
                .eq(WfProcessConfig::getModelKey, src.getModelKey()));
        for (WfProcessConfig r : routes) {
            WfProcessConfig c = new WfProcessConfig();
            BeanUtils.copyProperties(r, c);
            resetAudit(c);
            c.setModelKey(key);
            c.setTenantId(r.getTenantId());
            c.setConfigName(r.getConfigName() + "副本");
            c.setStatus("DISABLED");
            processConfigMapper.insert(c);
        }

        log.info("流程模型已复制 srcKey={} newKey={} newId={} 节点配置={} 路由绑定={}",
                src.getModelKey(), key, copy.getId(), nodes.size(), routes.size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", copy.getId());
        out.put("modelKey", key);
        out.put("modelName", copy.getModelName());
        out.put("nodeCount", nodes.size());
        out.put("routeCount", routes.size());
        return out;
    }

    private boolean keyExists(String modelKey) {
        return modelMapper.selectCount(new LambdaQueryWrapper<WfModel>()
                .eq(WfModel::getModelKey, modelKey)) > 0;
    }

    /** 克隆行落库前清掉主键与审计列：审计人/时间由 MetaObjectHandler 按当前操作人重填，不沿用源行的 */
    private void resetAudit(TenantAuditBase e) {
        e.setId(null);
        e.setCreateBy(null);
        e.setCreateTime(null);
        e.setUpdateBy(null);
        e.setUpdateTime(null);
        e.setDelFlag(null);
    }

    /**
     * 把 BPMN 的 process id（及图形平面 BPMNPlane 的 bpmnElement 引用）改写为新 key。
     * 空 XML（纯草稿）原样返回；有 XML 却解析不出 process 则拒绝复制——
     * 带着旧 key 的副本发布即接管源流程，宁可失败也不产出这种副本。
     */
    private String rewriteProcessKey(String xml, String newKey) {
        if (xml == null || xml.isBlank()) {
            return xml;
        }
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);
            Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            NodeList procs = doc.getElementsByTagNameNS("*", "process");
            if (procs.getLength() == 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "源模型 BPMN 中没有流程定义（process），无法复制");
            }
            Element proc = (Element) procs.item(0);
            String oldId = proc.getAttribute("id");
            proc.setAttribute("id", newKey);
            NodeList planes = doc.getElementsByTagNameNS("*", "BPMNPlane");
            for (int i = 0; i < planes.getLength(); i++) {
                Element plane = (Element) planes.item(i);
                if (oldId.equals(plane.getAttribute("bpmnElement"))) {
                    plane.setAttribute("bpmnElement", newKey);
                }
            }
            StringWriter sw = new StringWriter();
            TransformerFactory.newInstance().newTransformer()
                    .transform(new DOMSource(doc), new StreamResult(sw));
            return sw.toString();
        } catch (BizException be) {
            throw be;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "源模型 BPMN 解析失败，无法复制: " + ex.getMessage());
        }
    }
}
