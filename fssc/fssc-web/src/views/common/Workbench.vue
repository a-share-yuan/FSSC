<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <div class="workbench">
    <!-- 业务入口卡片 -->
    <div class="biz-entries">
      <div v-for="e in entries" :key="e.path" class="biz-entry" @click="go(e.path)">
        <div class="biz-icon" :style="{ background: e.color }"><el-icon :size="24"><component :is="e.icon" /></el-icon></div>
        <div class="biz-text">
          <div class="biz-title">{{ e.title }}</div>
          <div class="biz-desc">{{ e.desc }}</div>
        </div>
      </div>
    </div>

    <!-- 概览卡片（无权限的卡片不渲染，避免点了才报"缺少权限"） -->
    <el-row class="cm-target-workbench cards" :gutter="16">
      <el-col :span="statSpan"><el-card shadow="hover" class="stat-card" @click="go('/approval')"><div class="stat"><div class="num">{{ stats.todo }}</div><div class="label">我的待办</div></div></el-card></el-col>
      <el-col :span="statSpan"><el-card shadow="hover" class="stat-card" @click="go('/requisition/mine')"><div class="stat"><div class="num">{{ stats.mine }}</div><div class="label">我发起的单据</div></div></el-card></el-col>
      <el-col v-if="canPool" :span="statSpan"><el-card shadow="hover" class="stat-card" @click="go('/sharing/task-pool')"><div class="stat"><div class="num">{{ stats.pool }}</div><div class="label">待派工</div></div></el-card></el-col>
      <el-col v-if="canPay" :span="statSpan"><el-card shadow="hover" class="stat-card" @click="go('/pay')"><div class="stat"><div class="num">{{ stats.pay }}</div><div class="label">付款待执行</div></div></el-card></el-col>
    </el-row>

    <el-row :gutter="16">
      <!-- 我的待办 -->
      <el-col :span="12">
        <el-card :header="$t('common.workbench.My')">
          <div style="margin-bottom: 8px; display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
            <el-date-picker v-model="todoRange" type="daterange" size="small" style="width: 250px"
              value-format="YYYY-MM-DD" range-separator="至" start-placeholder="开始日期" end-placeholder="结束日期"
              clearable @change="onTodoRangeChange" />
            <el-button size="small" @click="exportTableCsv('todo')">{{ $t('common.export') }}</el-button>
            <el-button v-if="todoSel.length" type="success" plain size="small" @click="exportSelected('todo')">导出选中({{ todoSel.length }})</el-button>
            <span v-if="todoTruncated" style="color:#909399;font-size:12px">待办超过 200 条，时间筛选仅覆盖最近 200 条</span>
          </div>
          <SkeletonList v-if="loading.todo" :rows="8" :cols="5" />
          <el-table class="cm-target-workbench" :data="pagedTodo" size="small" stripe v-else max-height="320" :empty-text="$t('common.empty')" v-loading="loading.todo" @selection-change="(val) => todoSel = val" @row-dblclick="openTrace">
            <el-table-column type="selection" width="45" />
            <el-table-column prop="billNo" :label="$t('approval.approvalDialog.Document')" width="150" sortable />
            <!-- W4（非人性化整改）：待办混排报销/借款/付款/合同等，原列表无类型列，逐行点开才知是什么单 -->
            <el-table-column :label="$t('audit.main.Document2')" width="100" sortable>
              <template #default="{ row }">{{ docTypeLabel(row.billType || row.bizType) || '—' }}</template>
            </el-table-column>
            <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip sortable />
            <el-table-column prop="taskName" label="节点" width="110" sortable />
            <el-table-column label="操作" width="212" fixed="right">
              <template #default="{ row }">
                <!-- 主入口——去业务处理页；始终可见，不依赖状态字段 -->
                <el-button link type="primary" size="small" @click="goBiz(row, 'todo')">去处理</el-button>
                <!-- 待办均为待审批项，审批/退回/追溯始终展示（待办行无 status 字段，不能用状态门控） -->
                <el-tooltip content="审批通过" placement="top">
                  <el-button link type="success" size="small" @click="approve(row, BillStatus.APPROVED)"><el-icon><Check /></el-icon></el-button>
                </el-tooltip>
                <el-tooltip content="退回/驳回" placement="top">
                  <el-button link type="danger" size="small" @click="approve(row, BillStatus.REJECTED)"><el-icon><Close /></el-icon></el-button>
                </el-tooltip>
                <el-tooltip content="全链路追溯" placement="top">
                  <el-button link size="small" @click="openTrace(row)"><el-icon><Connection /></el-icon></el-button>
                </el-tooltip>
                <!-- 影像预览：与任务池/付款卡同规则，无影像读权限的岗位不渲染入口 -->
                <el-tooltip v-if="canImage" content="影像预览" placement="top">
                  <el-button link size="small" :loading="imagingTaskId === row.taskId" @click="viewImages(row)"><el-icon><Picture /></el-icon></el-button>
                </el-tooltip>
              </template>
            </el-table-column>
          </el-table>
          <TablePager :pager="pagerTodo" @change="loadTodo" />
        </el-card>
      </el-col>

      <!-- 我的已办（本人视角自助页：后端按当前登录人过滤，不设权限码） -->
      <el-col :span="12">
        <el-card>
          <template #header>
            <div class="card-head">
              <span>我的已办 <el-tag size="small" type="success">{{ stats.done }}</el-tag></span>
              <el-button link type="primary" size="small" @click="go('/requisition/done')">查看全部</el-button>
            </div>
          </template>
          <SkeletonList v-if="loading.done" :rows="8" :cols="5" />
          <el-table :data="pagedDone" size="small" stripe v-else max-height="320" empty-text="暂无已办记录" v-loading="loading.done" @row-dblclick="openTrace">
            <el-table-column label="单据类型" width="100">
              <template #default="{ row }">{{ docTypeLabel(row.bizType) || row.bizType || '—' }}</template>
            </el-table-column>
            <el-table-column prop="taskName" label="办理节点" width="110" show-overflow-tooltip />
            <el-table-column label="处理结果" width="90">
              <template #default="{ row }">
                <el-tag :type="row.action === 'APPROVE' ? 'success' : row.action === 'REJECT' ? 'danger' : 'info'" size="small">{{ wfActionLabel(row.action) || row.action }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="comment" label="意见" min-width="160" show-overflow-tooltip />
            <el-table-column prop="handleTime" label="办理时间" width="160" sortable :formatter="(row, col, val) => formatDateTime(val)" />
            <el-table-column label="操作" width="70" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openTrace(row)">追溯</el-button>
              </template>
            </el-table-column>
          </el-table>
          <TablePager :pager="pagerDone" @change="loadDone" />
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" style="margin-top:16px">
      <!-- 我发起的 -->
      <el-col :span="12">
        <el-card header="我发起的单据">
          <div style="margin-bottom: 8px; display: flex; gap: 8px; align-items: center">
            <el-button size="small" @click="exportTableCsv('mine')">导出</el-button>
            <el-button v-if="mineSel.length" type="success" plain size="small" @click="exportSelected('mine')">导出选中({{ mineSel.length }})</el-button>
            <span v-if="mineApprox" style="color:#909399;font-size:12px">（跨业务域汇总，总数为近似）</span>
          </div>
          <!-- 本卡改跨域聚合（合同／采购／预算／总账／应收／资产…一并按登记人查询）。
               后端取不到归属人列的类型如实报出，此处明示"工作台不按人汇总"，不让列表静默少数据。 -->
          <el-alert v-if="mineUnsupportedText" type="info" :closable="false" show-icon style="margin-bottom: 8px"
                    :title="'以下单据类型暂不支持按发起人汇总，不会出现在本列表，请到对应业务的台账页查看：' + mineUnsupportedText" />
          <SkeletonList v-if="loading.mine" :rows="8" :cols="5" />
          <el-table :data="pagedMine" size="small" stripe v-else max-height="280" empty-text="暂无数据" v-loading="loading.mine" @selection-change="(val) => mineSel = val">
            <el-table-column type="selection" width="45" />
            <el-table-column prop="billNo" label="单号" width="150" sortable />
            <el-table-column label="类型" width="110">
              <template #default="{ row }">{{ row.typeLabel || '—' }}</template>
            </el-table-column>
            <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip sortable />
            <el-table-column label="金额" width="100" sortable>
              <!-- 跨域行取的是各域自己的金额列，部分域（档案／借阅…）本表没有金额列 ⇒ 后端回 NULL。
                   此处显「—」而不是 0.00：把"没有这个字段"显示成"金额为零"是错值，比空值更危险。 -->
              <template #default="{ row }">{{ row.totalAmount == null ? '—' : formatMoney(row.totalAmount) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="billStatusType(row.status)" size="small">{{ billStatusLabel(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="120" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="goBiz(row)">查看</el-button>
                <el-button link size="small" @click="openTrace(row)">追溯</el-button>
              </template>
            </el-table-column>
          </el-table>
          <TablePager :pager="pagerMine" @change="loadMine" />
        </el-card>
      </el-col>
      <!-- 我的抄送 -->
      <el-col :span="12">
        <el-card header="我的抄送">
          <div style="margin-bottom: 8px; display: flex; gap: 8px; align-items: center">
            <el-button size="small" @click="exportTableCsv('cc')">导出</el-button>
            <el-button v-if="ccSel.length" type="success" plain size="small" @click="exportSelected('cc')">导出选中({{ ccSel.length }})</el-button>
          </div>
          <SkeletonList v-if="loading.cc" :rows="8" :cols="5" />
          <el-table :data="pagedCc" size="small" stripe v-else max-height="280" empty-text="暂无数据" v-loading="loading.cc" @selection-change="(val) => ccSel = val">
            <el-table-column type="selection" width="45" />
            <el-table-column prop="bizNo" label="业务单号" width="150" sortable />
            <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip sortable />
            <el-table-column prop="ccUserName" label="抄送人" width="100" sortable />
            <el-table-column label="操作" width="120" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="goBiz(row)">查看</el-button>
                <el-button link size="small" @click="openTrace(row)">追溯</el-button>
              </template>
            </el-table-column>
          </el-table>
          <TablePager :pager="pagerCc" @change="loadCc" />
        </el-card>
      </el-col>
    </el-row>

    <!-- 消息提醒：聚合催办/超时/协同站内信（只读现有消息表，与通知中心同源） -->
    <el-row :gutter="16" style="margin-top:16px">
      <el-col :span="24">
        <el-card>
          <template #header>
            <div class="card-head">
              <span>消息提醒 <el-tag v-if="remindUnread" size="small" type="danger">{{ remindUnread }} 条未读</el-tag></span>
              <div>
                <el-button link type="primary" size="small" @click="loadRemind">刷新</el-button>
                <el-button v-if="remindUnread" link type="primary" size="small" @click="readAllRemind">全部已读</el-button>
              </div>
            </div>
          </template>
          <el-tabs v-model="remindTab">
            <el-tab-pane :label="`全部 (${reminds.length})`" name="all" />
            <el-tab-pane :label="`催办/超时 (${remindUrge.length})`" name="urge" />
            <el-tab-pane :label="`协同消息 (${remindCoop.length})`" name="coop" />
          </el-tabs>
          <SkeletonList v-if="loading.remind" :rows="5" :cols="5" />
          <el-table v-else :data="pagedRemind" size="small" stripe max-height="300" empty-text="暂无提醒消息" v-loading="loading.remind">
            <el-table-column label="类型" width="130">
              <template #default="{ row }">
                <el-tag size="small" :type="remindTagType(row.msgType)">{{ msgTypeLabel(row.msgType) || row.msgType }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="title" label="标题" min-width="160" show-overflow-tooltip />
            <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip />
            <el-table-column prop="createTime" label="时间" width="160" sortable :formatter="(row, col, val) => formatDateTime(val)" />
            <el-table-column label="状态" width="80" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.isRead ? 'info' : 'danger'">{{ row.isRead ? '已读' : '未读' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openRemind(row)">查看</el-button>
                <el-button v-if="!row.isRead" link size="small" @click="readRemind(row)">标记已读</el-button>
              </template>
            </el-table-column>
          </el-table>
          <TablePager :pager="pagerRemind" />
        </el-card>
      </el-col>
    </el-row>

    <!-- 待派工任务池（共享运营，需 sharing:task:list） -->
    <el-row v-if="canPool" :gutter="16" style="margin-top:16px">
      <el-col :span="24">
        <el-card header="待派工任务池（共享运营）">
          <div style="margin-bottom: 8px; display: flex; gap: 8px; align-items: center">
            <el-button size="small" @click="exportTableCsv('pool')">导出</el-button>
            <el-button v-if="poolSel.length" type="success" plain size="small" @click="exportSelected('pool')">导出选中({{ poolSel.length }})</el-button>
          </div>
          <SkeletonList v-if="loading.pool" :rows="8" :cols="5" />
          <el-table :data="pagedPool" size="small" stripe v-else max-height="320" empty-text="暂无数据" v-loading="loading.pool" @selection-change="(val) => poolSel = val">
            <el-table-column type="selection" width="45" />
            <el-table-column prop="billNo" label="业务单号" width="150" sortable />
            <el-table-column label="类型" width="110">
              <template #default="{ row }">{{ taskTypeLabel(row.taskType) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }"><el-tag :type="row.poolStatus === 'WAITING' ? 'warning' : 'info'">{{ poolStatusLabel(row.poolStatus) }}</el-tag></template>
            </el-table-column>
            <el-table-column label="操作" width="190" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="goPoolWork(row)">去处理</el-button>
                <el-button v-if="row.poolStatus === 'WAITING'" link type="success" size="small" @click="receive(row)">抢单</el-button>
                <el-button v-if="row.poolStatus === 'RECEIVED'" link type="success" size="small" @click="finish(row)">完成</el-button>
              </template>
            </el-table-column>
          </el-table>
          <TablePager :pager="pagerPool" @change="loadPool" />
        </el-card>
      </el-col>
    </el-row>

    <!-- 审批/驳回弹窗 -->
    <el-dialog v-model="approveVisible" :title="approveDecision === BillStatus.APPROVED ? '审批通过' : '驳回'" width="420px">
      <el-form ref="approveFormRef" :model="{ comment: approveComment, nextAssigneeUserId: nextPickUserId }" :rules="approveRules" label-width="80px">
        <el-form-item :label="approveDecision === BillStatus.APPROVED ? '审批意见' : '驳回原因'" :required="approveDecision === BillStatus.REJECTED" prop="comment">
          <el-select v-model="approveComment" filterable allow-create default-first-option :placeholder="approveDecision === BillStatus.APPROVED ? '请选择或输入审批意见' : '请选择或输入驳回原因'" style="width: 100%">
            <template v-if="approveDecision === BillStatus.APPROVED">
              <el-option label="同意" value="同意" />
              <el-option label="已核实无误" value="已核实无误" />
              <el-option label="符合规定" value="符合规定" />
            </template>
            <template v-else>
              <el-option label="金额超出预算" value="金额超出预算" />
              <el-option label="发票不合规" value="发票不合规" />
              <el-option label="审批流程不符" value="审批流程不符" />
              <el-option label="资料不完整" value="资料不完整" />
              <el-option label="费用不合理" value="费用不合理" />
              <el-option label="其他" value="其他" />
            </template>
          </el-select>
        </el-form-item>
        <!-- 下一环节为 PICK 取人时，本简易弹窗不查候选人、也不传
             nextAssigneeUserId 的话，提交必吃服务端「需指定办理人」红字且无处可选（UI 死路）。
             此处对齐 ApprovalDialog 规则：PICK 档强制点名，唯一候选自动带出、可改派。 -->
        <el-form-item v-if="approveDecision === BillStatus.APPROVED && nextPick" label="下一环节" prop="nextAssigneeUserId" :required="approveDecision === BillStatus.APPROVED && nextPick">
          <div v-if="!nextPick.candidates.length" class="wb-next-empty">
            节点「{{ nextPick.nodeName }}」当前无可选办理人（该岗位在本公司下无在职非管理员成员），
            请到「系统管理 · 角色授权」补岗后再办理。
          </div>
          <el-select v-else v-model="nextPickUserId" filterable style="width: 100%"
                     :placeholder="`请指定「${nextPick.nodeName}」办理人`">
            <!-- label 必须与"人看得见的名字"同源：el-select 的 filterable 是按 label 过滤的，
                 若 label 空/只有工号，输入姓名必然"无匹配数据"，只剩方向键能选到人。 -->
            <el-option v-for="c in nextPick.candidates" :key="c.userId" :value="c.userId"
                       :label="c.name || c.nickName || c.userName || ('用户' + c.userId)" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button :type="approveDecision === BillStatus.APPROVED ? 'primary' : 'danger'" :loading="approving" @click="doApprove">确认</el-button>
      </template>
    </el-dialog>
  </div>

  <CoachMark ref="wb" :guide-key="_guideKey" :selector="'.cm-target-workbench'" title="工作台" text="这里是您的工作台首页，可查看待办任务、单据统计和快捷入口。" />
<BillTraceDrawer v-model="traceVisible" :bill-id="traceBillId" :biz-type="traceBizType" />
<FileViewer ref="fileViewer" />
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { commonRules, validateForm } from '../../composables/useFormRules'
import SkeletonList from '../../components/SkeletonList.vue'
import {
  Money, Document, Wallet, CreditCard, Coin, Box, Files, DataAnalysis,
  Check, Close, Connection, Picture,
} from '@element-plus/icons-vue'
// billApi.myPage（费用域单表）已由 /tenant/workbench/my-documents 跨域查询替代，不再引入
import { wfApi, flowApi, payApi, sharingApi, messageApi, imageApi, store, http } from '../../api'
import { hasPerm } from '../../utils/perm'
import { pathDenyReason, ensureMenuPaths } from '../../router/pathAccess'
import { statusLabel as _billStatusLabel, statusType as _billStatusType, BillStatus } from '../../constants/billStatus'
import { taskTypeLabel, poolStatusLabel, docTypeLabel, wfActionLabel, msgTypeLabel } from '../../constants/enums'
import { formatDateTime } from '../../utils/format'
import CoachMark from '@/components/CoachMark.vue'
import BillTraceDrawer from '@/components/BillTraceDrawer.vue'
import FileViewer from '@/components/FileViewer.vue'
import { useTablePager } from '../../composables/useTablePager'
import TablePager from '../../components/common/TablePager.vue'
import { goBizPage, resolveBillRoute } from '@/utils/bizEntry'
import { useI18n } from 'vue-i18n'
const { t } = useI18n()
const wb = ref(null)

const router = useRouter()

// 权限守卫
// 工作台是全员默认落地页，但其中「共享运营任务池」「付款待执行」属模块专属数据。
// 无对应权限的角色若照旧无条件请求，会弹出"无该功能/按钮权限：缺少权限：xxx"的误导性报错
// （非管理员用户里多数人不持 sharing:task:list / pay:batch:list）。
// 故按权限跳过请求，并同步隐藏对应卡片。
// 注：store 是 localStorage 支持的普通对象（非 reactive），且登录/会话校验都发生在工作台挂载之前，
// 故这里在 setup 期一次性求值即可，不用 computed 制造"可响应"的假象。
// hasPerm 已抽取至 utils/perm（与 Pay.vue / FlowConfig.vue 共用，避免三份重复实现）
const canPool = hasPerm('sharing:task:list')
const canPay = hasPerm('pay:batch:list')
// 影像预览入口门控码（与影像任务页同一读权限），无此权限时待办行不渲染影像按钮
const canImage = hasPerm('image:batch:list')
// 发票池数据面门控码（与 Approval.vue 同一规则），无此权限时「去处理」不落 #/invoice/query
const canInvPool = hasPerm('inv:list')
// 概览卡片等分铺满（隐藏权限不足的卡片后不留半行空白）
const statSpan = 24 / (2 + (canPool ? 1 : 0) + (canPay ? 1 : 0))

// 业务入口定义（perm 取自该入口对应菜单的权限码，缺省表示全员可见）
const ENTRIES = [
  { title: '我要报销', desc: '员工费用报销', path: '/expense/claim', icon: Money, color: '#409eff', perm: 'exp:bill:submit' },
  { title: '事前申请', desc: '会议/出差/培训', path: '/expense/apply', icon: Document, color: '#67c23a' },
  { title: '借款申请', desc: '借款与还款', path: '/expense/loan', icon: Wallet, color: '#e6a23c', perm: 'exp:bill:list' },
  { title: '对公付款', desc: '对公支付申请', path: '/corp-pay', icon: CreditCard, color: '#f56c6c', perm: ['exp:pay:list', 'exp:pay:submit'] },
  { title: '出纳付款', desc: '付款批次执行', path: '/pay', icon: Coin, color: '#9b59b6', perm: 'op:pay:list' },
  { title: '资产管理', desc: '资产与存货', path: '/asset', icon: Box, color: '#2db7f5', perm: ['asset:list', 'inventory:list'] },
  { title: '合同台账', desc: '合同与付款', path: '/contract', icon: Files, color: '#ff9900', perm: 'contract:list' },
  { title: '管理报表', desc: '报表与分析', path: '/reports', icon: DataAnalysis, color: '#19be3b', perm: 'report:view' },
  { title: '流程导航地图', desc: '7 大域端到端链路', path: '/process-nav', icon: Connection, color: '#606266' },
]
// 入口卡两道校验：① 该入口对应菜单的业务权限码；② 路由守卫同一把钥匙（router/pathAccess）。
// 只过①会漏——如「对公付款」有 exp:pay:list 却不在该角色的菜单树里，点卡片必被弹回工作台并提示无权限。
const entries = computed(() => ENTRIES.filter((e) => {
  const need = e.perm
  if (need && !(Array.isArray(need) ? need.some(hasPerm) : hasPerm(need))) return false
  return !pathDenyReason(e.path)
}))
function go(path) { router.push(path) }

// 查看/全链路追溯统一走单据轨迹抽屉
const traceVisible = ref(false)
const traceBillId = ref(null)
const traceBizType = ref(null)
function openTrace(row) {
  traceBillId.value = row.bizId || row.billId || row.bill_id || row.id
  traceBizType.value = row.bizType || row.billType || null
  traceVisible.value = true
}

// 影像预览：待办行 → 影像批次（先按业务坐标精确查，查不到再按单号前缀兜底）→ 批次页 fileId → 通用查看器。
// 复用影像任务页同一取数链路与 FileViewer，不另造查看器。
const fileViewer = ref(null)
const imagingTaskId = ref(null)
async function viewImages(row) {
  if (imagingTaskId.value) return
  imagingTaskId.value = row.taskId
  try {
    const bizType = row.billType || row.bizType
    const bizId = row.billId ?? row.bizId
    let batches = []
    if (bizType && bizId != null) {
      batches = (await imageApi.batchList({ bizType, bizId, pageSize: 50 }, { silent: true })) || []
    }
    if (!batches.length && row.billNo) {
      batches = (await imageApi.batchList({ keyword: row.billNo, pageSize: 50 }, { silent: true })) || []
    }
    if (!batches.length) { ElMessage.info('该单据暂无影像批次'); return }
    const fileIds = []
    for (const b of batches) {
      const pgs = (await imageApi.pages(b.id, { silent: true })) || []
      for (const p of pgs) if (p.fileId != null) fileIds.push(p.fileId)
    }
    if (!fileIds.length) { ElMessage.info('影像批次中暂无可预览的影像页'); return }
    fileViewer.value?.open(fileIds, '单据影像：' + (row.billNo || row.title || ''))
  } catch (e) {
    if (e?.code === 4030) ElMessage.warning('无影像查看权限，请联系管理员开通')
    else ElMessage.error(e.message)
  } finally {
    imagingTaskId.value = null
  }
}

// 按单据类型进入对应业务处理页（携带 billNo/billId 供落地页定位）；未命中类型兜底打开追溯抽屉
// 跳转前先按路由守卫同一把钥匙预判页面可达性（判据已抽到 router/pathAccess，
// 含「菜单树叶子兜底」一层——无 meta.perms 也无 ROUTE_PERMS 映射的路径靠菜单树判定）。
function billPageBlocked(path) {
  if (!path) return false
  let meta = {}
  try { meta = router.resolve(path).meta || {} } catch { meta = {} }
  return !!pathDenyReason(path, meta)
}

// 与 Approval.vue:isExpenseBill 同一判据（报销类落 /expense/my 或 /expense/apply）
const APPLICANT_SCOPED_ROUTES = ['/expense/my', '/expense/apply']

function goBiz(row, from) {
  const blockedPath = resolveBillRoute(row?.billType || row?.bizType)
  // 待办的办理人不是发起人，而事前申请工作台/我的单据取数口径＝本人发起，
  // 审批人从「我的待办」点去处理会被丢进整页「共 0 条」，且拿不到任何审批动作。
  // 审批工作台对同一判据早已改为「打开单据详情抽屉」（见 Approval.vue goBiz 注释），本卡按同规则落该页。
  if (from === 'todo' && APPLICANT_SCOPED_ROUTES.includes(blockedPath)) {
    if (billPageBlocked('/approval')) {
      ElMessage.info(t('common.workbench.Current'))
      openTrace(row)
      return
    }
    ElMessage.info(t('common.workbench.This'))
    router.push({ path: '/approval' })
    return
  }
  // 与 Approval.vue 同一落点校验——发票池数据面按 inv:list 门控，
  // 无权限岗不跳校验页（落地只会吃「暂无数据」＋一串「缺少权限」报错），改落全链路追溯。
  if (!canInvPool && blockedPath === '/invoice') {
    ElMessage.info(t('common.workbench.Current2'))
    openTrace(row)
    return
  }
  if (!goBizPage(router, row)) {
    // 一表多 bizType 的跨域行（po_order＝PO/PURCHASE/PURCHASE_ORDER_REVIEW 三写、
    // gl_journal_entry＝计提/待摊/其他收入/手工凭证四合一）后端宁缺勿错、不猜类型 ⇒ 行内 bizType 为空，
    // 按 billType 的映射表必然落空。这类行带的是表级台账坐标（ledgerRoute），跳台账并按单号定位。
    if (row.ledgerRoute) {
      if (billPageBlocked(row.ledgerRoute)) {
        ElMessage.info(t('common.workbench.Current3'))
        openTrace(row)
        return
      }
      // 落地页取参有两套既有规则，且各页只认自己那套：
      //   ①kw——台账搜索框（Contract.vue:276／PoOrder.vue:367／PayPlan.vue:113）
      //   ②billNo/billId——readBillDeepLink（GlSpecial.vue:390／BankAccount／BankReconcile）
      // 只写一套 ⇒ 另一半页面跳过去照旧是全量首页。两套一并带上，各页取自己要的，互不干扰。
      const q = {}
      if (row.billNo) { q.kw = row.billNo; q.billNo = row.billNo }
      if (row.billId != null && row.billId !== '') q.billId = row.billId
      router.push({ path: row.ledgerRoute, query: q })
      return
    }
    ElMessage.info(t('common.workbench.Current4'))
    openTrace(row)
  }
}

// 派工池：跳到任务池管理页并按单号定位该任务（无该页权限时兜底打开全链路追溯，不弹回报错）
function goPoolWork(row) {
  if (billPageBlocked('/sharing/task-pool')) {
    ElMessage.info(t('common.workbench.Current5'))
    openTrace(row)
    return
  }
  router.push({ path: '/sharing/task-pool', query: row.billNo ? { keyword: row.billNo } : {} })
}

function billStatusLabel(s) { return _billStatusLabel(s) }
function billStatusType(s) { return _billStatusType(s) }
function formatMoney(val) {
  return Number(val || 0).toFixed(2).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}

const stats = reactive({ todo: 0, mine: 0, done: 0, pool: 0, pay: 0 })

// 跨域汇总的两条如实标注——无归属人列的类型（后端 unsupported）、单表查询封顶（approximate）
const mineUnsupported = ref([])
const mineApprox = ref(false)
const mineUnsupportedText = computed(() => {
  const names = []
  for (const u of mineUnsupported.value || []) {
    const codes = String(u.bizTypes || '').split(',').filter(Boolean)
      .map((c) => docTypeLabel(c.trim()) || c.trim())
    const fallback = [u.label || u.table].filter(Boolean)
    for (const n of (codes.length ? codes : fallback)) if (n && !names.includes(n)) names.push(n)
  }
  return names.join('、')
})

// 各表格独立 selection，互不联动
const todoSel = ref([])
const poolSel = ref([])
const mineSel = ref([])
const ccSel = ref([])

const todos = ref([])
const pools = ref([])
const mines = ref([])
const ccs = ref([])
const doneRows = ref([])
const pagerTodo = useTablePager({ mode: 'server', storageKey: 'wb_todo' })
const pagerPool = useTablePager({ mode: 'server', storageKey: 'wb_pool' })
const pagerMine = useTablePager({ mode: 'server', storageKey: 'wb_mine' })
const pagerCc = useTablePager({ mode: 'server', storageKey: 'wb_cc' })
const pagerDone = useTablePager({ mode: 'server', storageKey: 'wb_done' })
// 提醒消息一次取回本人最近 100 条后按页签本地切片（消息表无聚合查询端点，不新建表）
const pagerRemind = useTablePager({ mode: 'local', storageKey: 'wb_remind' })
const { pagedData: pagedTodo } = pagerTodo
const { pagedData: pagedPool } = pagerPool
const { pagedData: pagedMine } = pagerMine
const { pagedData: pagedCc } = pagerCc
const { pagedData: pagedDone } = pagerDone
const { pagedData: pagedRemind } = pagerRemind
const loading = reactive({ todo: false, pool: false, mine: false, cc: false, done: false, remind: false })

// 待办时间范围筛选：后端待办分页无时间参数，筛选时改取兼容端点全集（上限 200）本地过滤再切片；
// 未筛选时保持原服务端分页路径不变
const todoRange = ref(null)
const todoTruncated = ref(false)
function onTodoRangeChange() {
  pagerTodo.resetPage()
  loadTodo()
}

// 表格元数据：列定义 + 数据源 + selection + 文件名
const TABLE_META = {
  todo: { label: '我的待办', data: () => todos.value, sel: () => todoSel.value, cols: [
    { prop: 'billNo', label: t('approval.approvalDialog.Document') }, { prop: 'title', label: t('useBill.main.Title') }, { prop: 'taskName', label: t('approval.main.Node') } ] },
  pool: { label: '待派工任务池', data: () => pools.value, sel: () => poolSel.value, cols: [
    { prop: 'billNo', label: t('audit.main.Business') }, { prop: 'taskType', label: t('finance.fxReval.Type') }, { prop: 'poolStatus', label: t('common.status') } ] },
  mine: { label: '我发起的单据', data: () => mines.value, sel: () => mineSel.value, cols: [
    { prop: 'billNo', label: t('approval.approvalDialog.Document') }, { prop: 'typeLabel', label: t('finance.fxReval.Type') }, { prop: 'title', label: t('useBill.main.Title') },
    { prop: 'totalAmount', label: t('common.amount') }, { prop: 'status', label: t('common.status') } ] },
  cc: { label: '我的抄送', data: () => ccs.value, sel: () => ccSel.value, cols: [
    { prop: 'bizNo', label: t('audit.main.Business') }, { prop: 'title', label: t('useBill.main.Title') }, { prop: 'ccUserName', label: t('common.workbench.Cc') } ] },
}

async function loadTodo() {
  loading.todo = true
  try {
    await pagerTodo.load(async ({ pageNum, pageSize }) => {
      if (todoRange.value && todoRange.value.length === 2) {
        const all = (await wfApi.todo({ limit: 200 })) || []
        todoTruncated.value = all.length >= 200
        const start = new Date(todoRange.value[0] + 'T00:00:00').getTime()
        const end = new Date(todoRange.value[1] + 'T23:59:59.999').getTime()
        const hit = all.filter((x) => {
          const ts = new Date(x.createTime).getTime()
          return Number.isFinite(ts) && ts >= start && ts <= end
        })
        const from = (pageNum - 1) * pageSize
        todos.value = hit.slice(from, from + pageSize)
        stats.todo = hit.length
        return { list: todos.value, total: hit.length }
      }
      todoTruncated.value = false
      const r = await wfApi.todoPage({ pageNum, pageSize })
      todos.value = r?.list || []
      stats.todo = Number(r?.total) || todos.value.length
      return { list: todos.value, total: r?.total || todos.value.length }
    })
  } catch (e) { ElMessage.error(e.message) } finally { loading.todo = false }
}

async function loadDone() {
  loading.done = true
  try {
    await pagerDone.load(async ({ pageNum, pageSize }) => {
      const r = await http.get('/tenant/workbench/my-done', { params: { pageNum, pageSize } })
      doneRows.value = r?.list || []
      stats.done = Number(r?.total) || doneRows.value.length
      return { list: doneRows.value, total: r?.total || doneRows.value.length }
    })
  } catch (e) { ElMessage.error(e.message) } finally { loading.done = false }
}

async function loadPool() {
  // 服务端分页（后端 pool 已返 PageResult，替代原固定 pageSize:20 截断）
  loading.pool = true
  try {
    await pagerPool.load(async ({ pageNum, pageSize }) => {
      const p = await sharingApi.pool({ pageNum, pageSize })
      pools.value = p?.list || []
      // 数据字段为 poolStatus（非 status），用 x.status 会让待派工统计恒为 0
      stats.pool = pools.value.filter((x) => x.poolStatus === 'WAITING').length
      return { list: pools.value, total: p?.total || pools.value.length }
    })
  } catch (e) { ElMessage.error(e.message) } finally { loading.pool = false }
}

async function loadMine() {
  loading.mine = true
  try {
    await pagerMine.load(async ({ pageNum, pageSize }) => {
      // 跨域「我发起的单据」。旧规则 billApi.myPage → /expense/bill/myPage 只查 exp_bill 一表，
      // 合同／采购／预算／总账／应收／资产等自提单在发起人自己的工作台恒不显示（同一张单
      // 「我的待办」有、「我发起的」却零行）。改走 /tenant/workbench/my-documents——后端
      // MyDocumentService 按 BillRouteRegistry 的「bizType→业务主表→归属人列」逐表查询后内存归并，
      // 取不到归属人列的类型由 unsupported 如实报出（见卡片上方提示条），不静默少数据。
      const r = await http.get('/tenant/workbench/my-documents', { params: { pageNum, pageSize } })
      mines.value = (r?.records || []).map((x) => ({
        ...x,
        // 后端行字段＝docNo／bizId／bizType／amount；本卡列名与 goBiz／openTrace 的入参规则＝billNo／billId／billType／totalAmount
        billNo: x.docNo || '',
        billId: x.bizId ?? null,
        billType: x.bizType || '',
        totalAmount: x.amount ?? null,
        // 跨域行的类型标签：非费用域由后端给域标签，费用族行内自带 bill_type ⇒ 前端补名称表
        typeLabel: x.typeLabel || docTypeLabel(x.bizType) || '',
      }))
      mineUnsupported.value = r?.unsupported || []
      mineApprox.value = !!r?.approximate
      return { list: mines.value, total: r?.total || mines.value.length }
    })
  } catch (e) { ElMessage.error(e.message) } finally { loading.mine = false }
}

async function loadCc() {
  loading.cc = true
  try {
    await pagerCc.load(async ({ pageNum, pageSize }) => {
      const c = await flowApi.myCc({ pageNum, pageSize })
      ccs.value = c?.list || []
      return { list: ccs.value, total: c?.total || ccs.value.length }
    })
  } catch (e) { ElMessage.error(e.message) } finally { loading.cc = false }
}

// ===== 消息提醒（催办/超时/协同）=====
// 只读现有站内信（sys_message），本人视角免权限码（后端 /system/message/page 同站内信规则）。
// 类型归类与通知中心 NotificationCenter 的配色表同源；未登记的新类型落「全部」页签，不静默丢弃。
const remindTab = ref('all')
const reminds = ref([])
const remindUid = store.user?.userId ?? store.user?.id
const URGE_TYPES = ['APPROVAL_URGE', 'TIMEOUT_REMINDER', 'TIMEOUT_ESCALATED', 'WF_STUCK_ALERT']
const COOP_TYPES = ['CC_NOTICE', 'DELEGATE_NEW', 'DELEGATE_DONE', 'DELEGATE_TAKEOVER', 'WF_ADDSIGN']
const remindUrge = computed(() => reminds.value.filter((m) => URGE_TYPES.includes(m.msgType)))
const remindCoop = computed(() => reminds.value.filter((m) => COOP_TYPES.includes(m.msgType)))
const remindFiltered = computed(() => (remindTab.value === 'urge' ? remindUrge.value : remindTab.value === 'coop' ? remindCoop.value : reminds.value))
const remindUnread = computed(() => reminds.value.filter((m) => !m.isRead).length)
watch(remindFiltered, (list) => { pagerRemind.setSource(list); pagerRemind.resetPage() }, { immediate: true })

async function loadRemind() {
  if (!remindUid) return
  loading.remind = true
  try {
    // silent：辅助提醒面，拉取失败不弹全局错误（与通知中心同一规则，可点刷新重试）
    const r = await messageApi.page({ receiverId: remindUid, pageNum: 1, pageSize: 100 }, { silent: true })
    reminds.value = r?.records || r?.list || []
  } catch { /* 忽略 */ } finally { loading.remind = false }
}

async function readRemind(row) {
  try { await messageApi.read(row.id); row.isRead = 1 } catch (e) { ElMessage.error(e.message) }
}

/** 查看＝先回写已读再按消息自带链接直达（与通知中心点击行为一致）；链接失效不打断已读 */
async function openRemind(row) {
  if (!row.isRead) {
    try { await messageApi.read(row.id); row.isRead = 1 } catch { /* 忽略 */ }
  }
  if (row.linkUrl) {
    try { await router.push(row.linkUrl) } catch { /* 历史链接不在路由表时保持当前页 */ }
  }
}

async function readAllRemind() {
  try {
    await messageApi.readAll(remindUid)
    reminds.value.forEach((m) => { m.isRead = 1 })
  } catch (e) { ElMessage.error(e.message) }
}

/** 类型标签配色：与通知中心同一张表，未登记类型落 info 直显原码 */
function remindTagType(t) {
  const map = {
    APPROVAL: 'warning', APPROVAL_URGE: 'warning', CC_NOTICE: 'primary',
    TIMEOUT_REMINDER: 'danger', TIMEOUT_ESCALATED: 'danger', WF_STUCK_ALERT: 'danger',
    ALERT: 'danger', WF_ADDSIGN: 'warning',
    DELEGATE_NEW: 'success', DELEGATE_DONE: 'success', DELEGATE_TAKEOVER: 'success',
    ABNORMAL_INVOICE: 'danger', ARCHIVE_EXPIRE: 'info', DUP_GLOBAL: 'danger', RC_OVERDUE: 'danger',
  }
  return map[t] || 'info'
}

async function load() {
  // 只加载当前身份有权访问的数据源：无权限的卡片不渲染、也不发请求
  const jobs = [loadTodo(), loadDone(), loadMine(), loadCc(), loadRemind()]
  if (canPool) jobs.push(loadPool())
  await Promise.all(jobs)

  // 「我发起(待审)」改取流程侧跨域规则（/workbench/dashboard 的 mine＝
  // wf_instance.start_user_id＝我 且 status=RUNNING 的实例数，天然覆盖全部单据域）。
  // 旧规则是「列表首页若干行里状态不在 APPROVED/PAID/REJECTED 的行数」——列表一旦跨域，
  // 费用状态名称表就套不到合同／采购／总账的列值上，且分页外不计＝两个错叠加。
  try {
    // silent：概览计数属后台统计，失败静默（卡片照旧显示 0，不打断门户加载）
    const d = await http.get('/tenant/workbench/dashboard', { silent: true })
    stats.mine = Number(d?.mine) || 0
    stats.done = Number(d?.done) || 0
  } catch { /* 概览失败不阻断工作台 */ }

  // 付款待执行（需 pay:batch:list；无权限角色直接跳过，避免误导性权限报错）
  if (canPay) {
    try {
      // silent：后台统计徽标，失败静默不进全局错误弹窗（卡片已按权限隐藏）
      const pb = await payApi.batchPage({ pageNum: 1, pageSize: 20 }, { silent: true })
      const list = pb?.list || []
      // 可打款态改为"已审批/付款失败重试"，CONFIRMED（审批在途）不再计入待执行
      stats.pay = list.filter((x) => x.status === BillStatus.APPROVED || x.status === 'FAILED').length
    } catch (e) { /* ignore */ }
  }
}

const approveVisible = ref(false)
const approving = ref(false)
const approveFormRef = ref(null)
const approveDecision = ref('')
const approveComment = ref('')
const approveRow = ref(null)

// 装饰红星转真校验。comment 曾恒定 required——审批通过时也会被无脑拦下，
// 故两条均改条件必填（requiredWhen）：驳回才要原因；下一环节办理人只在 APPROVED+下一节点 PICK 档
// 且确有候选时必填（无候选场景放行给下方原校验报"当前无可选办理人"，消息更精确）。
const approveRules = reactive({
  comment: commonRules.requiredWhen(() => approveDecision.value === BillStatus.REJECTED, '驳回时请选择或输入驳回原因'),
  nextAssigneeUserId: commonRules.requiredWhen(
    () => approveDecision.value === BillStatus.APPROVED && !!nextPick.value && nextPick.value.candidates.length > 0,
    '请指定下一环节办理人后再提交'),
})

// ⑯：PICK 取人档状态。仅当下一节点 mode=PICK 时非空 ⇒ 弹窗渲染点名下拉。
const nextPick = ref(null) // { nodeName, candidates: [{ userId, name }] }
const nextPickUserId = ref(null)

async function approve(row, decision) {
  approveRow.value = row
  approveDecision.value = decision
  approveComment.value = ''
  nextPick.value = null
  nextPickUserId.value = null
  approveVisible.value = true
  // ⑯：通过前预取下一环节取人方式；PICK 档渲染点名下拉（唯一候选自动带出、可改派）。
  // silent：老后端无端点（404/403）时保持 null ⇒ 区块不渲染，提交仍由服务端兜底校验，绝不阻断。
  if (decision === BillStatus.APPROVED && row?.taskId) {
    try {
      const n = await wfApi.nextCandidates(row.taskId, { silent: true })
      if (n && n.mode === 'PICK') {
        nextPick.value = { nodeName: n.nodeName || '下一环节', candidates: Array.isArray(n.candidates) ? n.candidates : [] }
        if (nextPick.value.candidates.length === 1) nextPickUserId.value = nextPick.value.candidates[0].userId
      }
    } catch (_) { /* 静默降级 */ }
  }
}

async function doApprove() {
  if (approving.value) return
  // allow-create 下拉有一个坑：用户打字后直接点【确认】而不按回车，el-select 不会提交这个"新选项"，
  // v-model 仍为空 ⇒ 后面的必填校验静默 return，弹窗不关、无红字、无提示。
  // 这里在确认时把输入框里的字收回模型，等价于"按了回车"。
  if (!String(approveComment.value || '').trim()) {
    const input = approveFormRef.value?.$el?.querySelector?.('.el-select input')
    const typed = input && input.value ? String(input.value).trim() : ''
    if (typed) approveComment.value = typed
  }
  // 先跑表单真校验（驳回原因/下一环节办理人），红字落字段；原手工校验保留作双保险
  if (!(await validateForm(approveFormRef.value))) return
  const decision = approveDecision.value
  const comment = approveComment.value
  if (decision === BillStatus.REJECTED && !comment.trim()) {
    ElMessage.warning(t('common.workbench.Select'))
    return
  }
  // ⑯：PICK 档提交校验——与服务端 enforcePickOnApprove 同一规则，先在前端说破省得吃红字
  if (decision === BillStatus.APPROVED && nextPick.value) {
    if (!nextPick.value.candidates.length) {
      ElMessage.warning(`节点「${nextPick.value.nodeName}」当前无可选办理人，无法通过`)
      return
    }
    if (!nextPickUserId.value) {
      ElMessage.warning(t('common.workbench.Specify'))
      return
    }
  }
  approving.value = true
  try {
    // 决策字符串（APPROVED/REJECTED）映射为后端布尔 approved，避免 REJECTED 被忽略走默认通过
    await wfApi.approve({
      taskId: approveRow.value.taskId,
      approved: decision === BillStatus.APPROVED,
      comment,
      // ⑯：PICK 点名随单上送；非 PICK/驳回传 null（契约：其余节点忽略此字段）
      nextAssigneeUserId: decision === BillStatus.APPROVED && nextPick.value ? (nextPickUserId.value || null) : null,
    })
    ElMessage.success(t('audit.main.Processed'))
    approveVisible.value = false
    await load()
  } catch (e) { ElMessage.error(e.message) } finally { approving.value = false }
}
async function receive(row) {
  try { await sharingApi.receive(row.id); ElMessage.success(t('common.workbench.Task')); await load() } catch (e) { ElMessage.error(e.message) }
}
async function finish(row) {
  // 工作台办结也走带备注的弹窗，
  // 否则一键完成不带任何输入，备注列恒 NULL。
  const { value: remark } = await ElMessageBox.prompt(
    `完成工单 ${row.billNo || row.id}？请填写完成备注（将记录，供审计复核）`, '完成工单', {
      inputType: 'textarea',
      inputPlaceholder: '完成备注（可空）',
      confirmButtonText: '确认完成',
      cancelButtonText: '取消',
      inputValidator: (v) => ((v || '').length > 490 ? '完成备注不得超过 490 字' : true),
    }).catch(() => ({}))
  if (remark === undefined) return // 用户取消
  try { await sharingApi.finish(row.id, remark); ElMessage.success(t('common.workbench.Completed')); await load() } catch (e) { ElMessage.error(e.message) }
}

onMounted(() => { ensureMenuPaths(); load() })

// 通用 CSV 导出（每个表格独立调用）

function toCsv(rows, cols) {
  const header = cols.map((c) => c.label).join(',')
  const lines = rows.map((row) => cols.map((c) => {
    const v = row?.[c.prop]
    if (v == null) return ''
    let s = String(v)
    if (s.includes(',') || s.includes('"') || s.includes('\n')) s = '"' + s.replace(/"/g, '""') + '"'
    return s
  }).join(','))
  return '\ufeff' + [header, ...lines].join('\r\n')
}

function downloadCsv(csv, filename) {
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = filename
  a.click()
  URL.revokeObjectURL(a.href)
}

function exportTableCsv(key) {
  const meta = TABLE_META[key]
  const rows = meta.data()
  if (!rows.length) { ElMessage.warning(t('useBill.main.There')); return }
  const csv = toCsv(rows, meta.cols)
  const date = new Date().toISOString().slice(0, 10)
  downloadCsv(csv, `${meta.label}_${date}.csv`)
  ElMessage.success(t('useBill.main.CSV'))
}

function exportSelected(key) {
  const meta = TABLE_META[key]
  const rows = meta.sel()
  if (!rows.length) { ElMessage.warning(t('utils.csv.Select')); return }
  const csv = toCsv(rows, meta.cols)
  const date = new Date().toISOString().slice(0, 10)
  downloadCsv(csv, `${meta.label}_${date}_selected.csv`)
  ElMessage.success(`${t('utils.csv.Exported')} ${rows.length} 条记录`)
}

// Show guide on first visit
const _guideKey = 'fssc_guide_wb'
try { if (!localStorage.getItem(_guideKey)) { setTimeout(() => wb.value?.show(), 800) } } catch {}
</script>

<style scoped>
.biz-entries {
  display: grid;
  grid-template-columns: repeat(8, 1fr);
  gap: 12px;
  margin-bottom: 16px;
}
.biz-entry {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border-radius: 8px;
  background: var(--app-card-bg, #fff);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
  cursor: pointer;
  transition: box-shadow 0.2s, transform 0.2s;
}
.biz-entry:hover {
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  transform: translateY(-2px);
}
.biz-icon {
  width: 42px;
  height: 42px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  flex-shrink: 0;
}
.biz-title { font-size: 14px; font-weight: 600; color: var(--app-text, #303133); }
.biz-desc { font-size: 12px; color: var(--app-text-secondary, #909399); margin-top: 2px; }
@media (max-width: 1400px) {
  .biz-entries { grid-template-columns: repeat(4, 1fr); }
}
@media (max-width: 768px) {
  .biz-entries { grid-template-columns: repeat(2, 1fr); }
}
.card-head { display: flex; align-items: center; justify-content: space-between; }
.cards { margin-bottom: 16px; }
.stat-card { cursor: pointer; transition: transform 0.2s, box-shadow 0.2s; }
.stat-card:hover { transform: translateY(-2px); box-shadow: 0 4px 12px rgba(0,0,0,0.15) !important; }
.stat { text-align: center; }
.stat .num { font-size: 28px; font-weight: 700; color: #409eff; }
.stat .label { color: #909399; margin-top: 4px; }
</style>
