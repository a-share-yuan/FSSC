<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>发票交接单</b>
        <span style="color:#909399; font-size:12px">纸质发票实物交接：制单→审批→接收方确认接收，确认后自动更新台账保管经手人与保管备注</span>
      </div>
    </template>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap">
      <el-input v-model="kw" placeholder="交接单号" clearable style="width:200px" @keyup.enter="reload" />
      <el-select v-model="status" placeholder="状态" clearable style="width:130px" @change="reload">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="审批中" value="APPROVING" />
        <el-option label="待接收" value="APPROVED" />
        <el-option label="已接收" value="RECEIVED" />
        <el-option label="已驳回" value="REJECTED" />
      </el-select>
      <el-button v-permission="'inv:handover'" type="primary" @click="reload">查询</el-button>
      <el-button v-permission="'inv:handover'" @click="load">刷新</el-button>
      <el-button v-permission="'inv:handover'" type="success" @click="openCreate">制单</el-button>
    </div>

    <SkeletonList v-if="loading && !rows.length" :rows="8" :cols="8" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无数据">
      <el-table-column prop="handoverNo" label="交接单号" width="160" show-overflow-tooltip sortable />
      <el-table-column label="移交方" min-width="130" show-overflow-tooltip>
        <template #default="{ row }">{{ row.fromUserName || '—' }}<span v-if="row.fromDeptName" style="color:#909399">（{{ row.fromDeptName }}）</span></template>
      </el-table-column>
      <el-table-column label="接收方" min-width="130" show-overflow-tooltip>
        <template #default="{ row }">{{ row.toUserName || '—' }}<span v-if="row.toDeptName" style="color:#909399">（{{ row.toDeptName }}）</span></template>
      </el-table-column>
      <el-table-column prop="handoverDate" label="制单日期" width="105" align="center" sortable />
      <el-table-column prop="lineCount" label="清单行数" width="90" align="center" />
      <el-table-column prop="copies" label="份数合计" width="90" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="confirmTime" label="接收时间" width="150" align="center" />
      <el-table-column label="操作" width="200" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-permission="'inv:handover'" link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 'DRAFT' || row.status === 'REJECTED'" v-permission="'inv:handover'"
                     link type="success" size="small" @click="doSubmit(row)">提交</el-button>
          <el-button v-if="row.status === 'APPROVING'" v-permission="'inv:handover'"
                     link type="danger" size="small" @click="doWithdraw(row)">撤回</el-button>
          <el-button v-if="row.status === 'APPROVED' && isReceiver(row)" v-permission="'inv:handover'"
                     link type="warning" size="small" @click="doConfirm(row)">接收确认</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />

    <!-- 制单：接收方＋清单（纸质票） -->
    <el-dialog v-model="createVisible" title="新建交接单" width="760px">
      <el-form label-width="90px" :model="createForm">
        <el-form-item label="移交方">
          <span>{{ currentUserName }}</span>
        </el-form-item>
        <el-form-item label="接收方" required>
          <el-select v-model="createForm.toUserId" filterable placeholder="选择接收方（本公司用户）" style="width:100%">
            <el-option v-for="u in userOptions" :key="u.id" :label="(u.nickName || u.userName) + (u.deptName ? '（' + u.deptName + '）' : '')" :value="u.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="createForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="交接说明（可空）" />
        </el-form-item>
        <el-form-item label="交接清单" required>
          <div style="display:flex; gap:8px; width:100%; margin-bottom:8px">
            <el-select v-model="pickInvoiceId" filterable remote clearable :remote-method="searchInvoices"
                       :loading="invLoading" placeholder="搜索纸质发票（号码/销方）" style="flex:1">
              <el-option v-for="i in invOptions" :key="i.id"
                         :label="(i.invoiceCode ? i.invoiceCode + ' / ' : '') + i.invoiceNo + '（' + (i.sellerName || '—') + '）'"
                         :value="i.id" />
            </el-select>
            <el-button type="primary" plain @click="addLine">添加</el-button>
          </div>
          <el-table :data="createForm.lines" size="small" border empty-text="请添加交接发票">
            <el-table-column prop="invoiceNo" label="发票号码" width="160" show-overflow-tooltip />
            <el-table-column prop="sellerName" label="销方" min-width="130" show-overflow-tooltip />
            <el-table-column label="价税合计" width="110" align="right">
              <template #default="{ row }">{{ fmt(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="份数" width="110" align="center">
              <template #default="{ row }">
                <el-input-number v-model="row.copies" :min="1" :max="999" size="small" style="width:90px" />
              </template>
            </el-table-column>
            <el-table-column label="备注" min-width="120">
              <template #default="{ row }">
                <el-input v-model="row.remark" size="small" maxlength="200" placeholder="可空" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="70" align="center">
              <template #default="{ $index }">
                <el-button link type="danger" size="small" @click="createForm.lines.splice($index, 1)">移除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveCreate">保存草稿</el-button>
      </template>
    </el-dialog>

    <!-- 详情 -->
    <el-dialog v-model="detailVisible" title="交接单详情" width="820px">
      <el-descriptions v-if="detail.handover" :column="2" border size="small" style="margin-bottom:12px">
        <el-descriptions-item label="交接单号">{{ detail.handover.handoverNo }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(detail.handover.status)" size="small">{{ statusText(detail.handover.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="移交方">{{ detail.handover.fromUserName || '—' }}（{{ detail.handover.fromDeptName || '—' }}）</el-descriptions-item>
        <el-descriptions-item label="接收方">{{ detail.handover.toUserName || '—' }}（{{ detail.handover.toDeptName || '—' }}）</el-descriptions-item>
        <el-descriptions-item label="制单日期">{{ detail.handover.handoverDate }}</el-descriptions-item>
        <el-descriptions-item label="接收时间">{{ detail.handover.confirmTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="备注" :span="2">{{ detail.handover.remark || '—' }}</el-descriptions-item>
        <el-descriptions-item label="流程实例" :span="2">{{ detail.handover.procInstId || '—' }}</el-descriptions-item>
      </el-descriptions>
      <el-table :data="detail.lines || []" size="small" border empty-text="无明细">
        <el-table-column prop="invoiceCode" label="发票代码" width="110" show-overflow-tooltip />
        <el-table-column prop="invoiceNo" label="发票号码" width="160" show-overflow-tooltip />
        <el-table-column prop="sellerName" label="销方" min-width="130" show-overflow-tooltip />
        <el-table-column label="价税合计" width="110" align="right">
          <template #default="{ row }">{{ fmt(row.amount) }}</template>
        </el-table-column>
        <el-table-column label="介质" width="70" align="center">
          <template #default="{ row }">{{ row.medium === 'PAPER' ? '纸质' : '数电' }}</template>
        </el-table-column>
        <el-table-column prop="copies" label="份数" width="70" align="center" />
        <el-table-column prop="remark" label="备注" min-width="110" show-overflow-tooltip />
      </el-table>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { onMounted, ref, reactive, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { invoiceApi, invHandoverApi, userApi, store } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
const status = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const fmt = (v) => (v == null ? '—' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }))
const statusText = (s) => ({ DRAFT: '草稿', APPROVING: '审批中', APPROVED: '待接收', RECEIVED: '已接收', REJECTED: '已驳回' }[s] || s || '—')
const statusTag = (s) => ({ DRAFT: 'info', APPROVING: 'warning', APPROVED: 'primary', RECEIVED: 'success', REJECTED: 'danger' }[s] || 'info')

const currentUserId = computed(() => store.user?.userId ?? store.user?.id ?? null)
const currentUserName = computed(() => store.user?.realName || store.user?.nickName || store.user?.username || store.user?.userName || '当前登录人')
const isReceiver = (row) => currentUserId.value != null && String(row.toUserId) === String(currentUserId.value)

async function load() {
  loading.value = true
  try {
    const d = await invHandoverApi.page({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: kw.value, status: status.value })
    rows.value = d.list || []
    total.value = d.total || 0
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

// —— 制单 ——
const createVisible = ref(false)
const saving = ref(false)
const userOptions = ref([])
const invLoading = ref(false)
const invOptions = ref([])
const pickInvoiceId = ref(null)
const createForm = reactive({ toUserId: null, remark: '', lines: [] })

async function openCreate() {
  Object.assign(createForm, { toUserId: null, remark: '', lines: [] })
  pickInvoiceId.value = null
  invOptions.value = []
  createVisible.value = true
  try {
    const d = await userApi.options({ pageNum: 1, pageSize: 200, companyId: store.user?.companyId })
    userOptions.value = (d.list || []).filter(u => String(u.id) !== String(currentUserId.value))
  } catch { userOptions.value = [] }
  searchInvoices('')
}

async function searchInvoices(q) {
  invLoading.value = true
  try {
    const d = await invoiceApi.page({ pageNum: 1, pageSize: 20, keyword: q || '', direction: 'INPUT', medium: 'PAPER' })
    invOptions.value = d.list || []
  } finally { invLoading.value = false }
}

function addLine() {
  if (!pickInvoiceId.value) { ElMessage.warning('请先选择发票'); return }
  if (createForm.lines.some(l => l.invoiceId === pickInvoiceId.value)) { ElMessage.warning('该发票已在清单中'); return }
  const inv = invOptions.value.find(i => i.id === pickInvoiceId.value)
  if (!inv) { ElMessage.warning('发票信息缺失，请重新搜索选择'); return }
  createForm.lines.push({ invoiceId: inv.id, invoiceNo: inv.invoiceNo, sellerName: inv.sellerName, amount: inv.amount, copies: 1, remark: '' })
  pickInvoiceId.value = null
}

async function saveCreate() {
  if (!createForm.toUserId) { ElMessage.warning('请选择接收方'); return }
  if (!createForm.lines.length) { ElMessage.warning('请添加交接发票'); return }
  saving.value = true
  try {
    await invHandoverApi.create({
      toUserId: createForm.toUserId,
      remark: createForm.remark,
      lines: createForm.lines.map(l => ({ invoiceId: l.invoiceId, copies: l.copies, remark: l.remark })),
    })
    ElMessage.success('交接单已保存为草稿，请在列表中提交审批')
    createVisible.value = false
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) } finally { saving.value = false }
}

async function doSubmit(row) {
  try {
    await ElMessageBox.confirm(`确认提交交接单 ${row.handoverNo} 进入审批？`, '提交审批', { type: 'warning' })
  } catch { return }
  try {
    await invHandoverApi.submit(row.id)
    ElMessage.success('已提交审批')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function doWithdraw(row) {
  try {
    await ElMessageBox.confirm(`确认撤回交接单 ${row.handoverNo}？`, '撤回', { type: 'warning' })
  } catch { return }
  try {
    await invHandoverApi.withdraw(row.id)
    ElMessage.success('已撤回')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function doConfirm(row) {
  try {
    await ElMessageBox.confirm(
      `确认接收交接单 ${row.handoverNo}（${row.lineCount} 行 / ${row.copies} 份）？确认后纸质发票保管经手人将更新为您。`,
      '接收确认', { type: 'warning' })
  } catch { return }
  try {
    await invHandoverApi.confirm(row.id)
    ElMessage.success('已确认接收，保管台账已更新')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

// —— 详情 ——
const detailVisible = ref(false)
const detail = ref({})
async function openDetail(row) {
  try {
    detail.value = await invHandoverApi.detail(row.id)
    detailVisible.value = true
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

onMounted(load)
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>