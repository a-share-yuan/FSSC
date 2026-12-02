<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>发票变更申请</b>
        <span style="color:#909399; font-size:12px">进项补录票金额更正须走审批：选发票带出原值，填新值与事由提交，审批通过后自动生效并留痕</span>
      </div>
    </template>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap">
      <el-input v-model="kw" placeholder="变更单号/事由" clearable style="width:200px" @keyup.enter="reload" />
      <el-input v-model="invoiceNo" placeholder="发票号码" clearable style="width:180px" @keyup.enter="reload" />
      <el-select v-model="status" placeholder="状态" clearable style="width:130px" @change="reload">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="审批中" value="APPROVING" />
        <el-option label="已生效" value="APPROVED" />
        <el-option label="已驳回" value="REJECTED" />
      </el-select>
      <el-button v-permission="'inv:change'" type="primary" @click="reload">查询</el-button>
      <el-button v-permission="'inv:change'" @click="load">刷新</el-button>
      <el-button v-permission="'inv:change'" type="success" @click="openCreate">新建变更申请</el-button>
    </div>

    <SkeletonList v-if="loading && !rows.length" :rows="8" :cols="7" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无数据">
      <el-table-column prop="changeNo" label="变更单号" width="160" show-overflow-tooltip sortable />
      <el-table-column prop="invoiceNo" label="发票号码" width="160" show-overflow-tooltip />
      <el-table-column prop="sellerName" label="销方" min-width="140" show-overflow-tooltip />
      <el-table-column label="原价税合计" width="115" align="right">
        <template #default="{ row }">{{ fmt(row.origAmount) }}</template>
      </el-table-column>
      <el-table-column label="新价税合计" width="115" align="right">
        <template #default="{ row }"><b>{{ fmt(row.newAmount) }}</b></template>
      </el-table-column>
      <el-table-column prop="reason" label="事由" min-width="140" show-overflow-tooltip />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="applyTime" label="提交时间" width="150" align="center" sortable />
      <el-table-column label="操作" width="190" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-permission="'inv:change'" link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 'DRAFT' || row.status === 'REJECTED'" v-permission="'inv:change'"
                     link type="warning" size="small" @click="openEdit(row)">修改</el-button>
          <el-button v-if="row.status === 'DRAFT' || row.status === 'REJECTED'" v-permission="'inv:change'"
                     link type="success" size="small" @click="doSubmit(row)">提交</el-button>
          <el-button v-if="row.status === 'APPROVING'" v-permission="'inv:change'"
                     link type="danger" size="small" @click="doWithdraw(row)">撤回</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />

    <!-- 新建/修改变更申请：选发票→带出原值→填新值与事由 -->
    <el-dialog v-model="editVisible" :title="editForm.id ? '修改变更申请' : '新建变更申请'" width="560px">
      <el-form label-width="110px" :model="editForm">
        <el-form-item label="发票" required>
          <el-select v-model="editForm.invoiceId" filterable remote clearable :remote-method="searchInvoices"
                     :loading="invLoading" placeholder="输入发票号码/销方搜索（进项票）" style="width:100%"
                     :disabled="!!editForm.id" @change="onPickInvoice">
            <el-option v-for="i in invOptions" :key="i.id"
                       :label="(i.invoiceCode ? i.invoiceCode + ' / ' : '') + i.invoiceNo + '（' + (i.sellerName || '—') + '，' + fmt(i.amount) + '）'"
                       :value="i.id" />
          </el-select>
        </el-form-item>
        <template v-if="pickedInvoice">
          <el-form-item label="原不含税金额"><span>{{ fmt(pickedInvoice.netAmount) }}</span></el-form-item>
          <el-form-item label="原税额"><span>{{ fmt(pickedInvoice.taxAmount) }}</span></el-form-item>
          <el-form-item label="原价税合计"><span>{{ fmt(pickedInvoice.amount) }}</span></el-form-item>
        </template>
        <el-form-item label="新不含税金额" required>
          <el-input-number v-model="editForm.newNetAmount" :min="0" :precision="2" :controls="false" style="width:100%" />
        </el-form-item>
        <el-form-item label="新税额" required>
          <el-input-number v-model="editForm.newTaxAmount" :min="0" :precision="2" :controls="false" style="width:100%" />
        </el-form-item>
        <el-form-item label="新价税合计" required>
          <el-input-number v-model="editForm.newAmount" :min="0.01" :precision="2" :controls="false" style="width:100%" />
        </el-form-item>
        <el-form-item label="变更事由" required>
          <el-input v-model="editForm.reason" type="textarea" :rows="2" maxlength="500" show-word-limit
                    placeholder="如：补录时税额误填为 0，按票面税额更正" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button v-if="!editForm.id" type="primary" :loading="saving" @click="submitApply">提交申请</el-button>
        <el-button v-else type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情：原值快照/新值/事由/流程信息＋发票台账现值 -->
    <el-dialog v-model="detailVisible" title="变更申请详情" width="640px">
      <el-descriptions v-if="detail.change" :column="2" border size="small">
        <el-descriptions-item label="变更单号">{{ detail.change.changeNo }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(detail.change.status)" size="small">{{ statusText(detail.change.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="发票号码">{{ detail.invoice?.invoiceNo || '—' }}</el-descriptions-item>
        <el-descriptions-item label="销方">{{ detail.invoice?.sellerName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="原不含税">{{ fmt(detail.change.origNetAmount) }}</el-descriptions-item>
        <el-descriptions-item label="新不含税">{{ fmt(detail.change.newNetAmount) }}</el-descriptions-item>
        <el-descriptions-item label="原税额">{{ fmt(detail.change.origTaxAmount) }}</el-descriptions-item>
        <el-descriptions-item label="新税额">{{ fmt(detail.change.newTaxAmount) }}</el-descriptions-item>
        <el-descriptions-item label="原价税合计">{{ fmt(detail.change.origAmount) }}</el-descriptions-item>
        <el-descriptions-item label="新价税合计">{{ fmt(detail.change.newAmount) }}</el-descriptions-item>
        <el-descriptions-item label="台账现值（价税）">{{ fmt(detail.invoice?.amount) }}</el-descriptions-item>
        <el-descriptions-item label="生效时间">{{ detail.change.effectTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="事由" :span="2">{{ detail.change.reason }}</el-descriptions-item>
        <el-descriptions-item label="流程实例" :span="2">{{ detail.change.procInstId || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { onMounted, ref, reactive } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { invoiceApi, invChangeApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
const invoiceNo = ref('')
const status = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const fmt = (v) => (v == null ? '—' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }))
const statusText = (s) => ({ DRAFT: '草稿', APPROVING: '审批中', APPROVED: '已生效', REJECTED: '已驳回' }[s] || s || '—')
const statusTag = (s) => ({ DRAFT: 'info', APPROVING: 'warning', APPROVED: 'success', REJECTED: 'danger' }[s] || 'info')

async function load() {
  loading.value = true
  try {
    const d = await invChangeApi.page({
      pageNum: pageNum.value, pageSize: pageSize.value,
      keyword: kw.value, invoiceNo: invoiceNo.value, status: status.value,
    })
    rows.value = d.list || []
    total.value = d.total || 0
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

// —— 新建/修改 ——
const editVisible = ref(false)
const saving = ref(false)
const invLoading = ref(false)
const invOptions = ref([])
const pickedInvoice = ref(null)
const editForm = reactive({ id: null, invoiceId: null, newNetAmount: null, newTaxAmount: null, newAmount: null, reason: '' })

async function searchInvoices(q) {
  invLoading.value = true
  try {
    const d = await invoiceApi.page({ pageNum: 1, pageSize: 20, keyword: q || '', direction: 'INPUT' })
    invOptions.value = d.list || []
  } finally { invLoading.value = false }
}

function onPickInvoice(id) {
  pickedInvoice.value = invOptions.value.find(i => i.id === id) || null
  if (pickedInvoice.value && !editForm.id) {
    // 带出原值作为新值初值，申请人只改需要更正的项
    editForm.newNetAmount = Number(pickedInvoice.value.netAmount || 0)
    editForm.newTaxAmount = Number(pickedInvoice.value.taxAmount || 0)
    editForm.newAmount = Number(pickedInvoice.value.amount || 0)
  }
}

function openCreate() {
  Object.assign(editForm, { id: null, invoiceId: null, newNetAmount: null, newTaxAmount: null, newAmount: null, reason: '' })
  pickedInvoice.value = null
  invOptions.value = []
  searchInvoices('')
  editVisible.value = true
}

function openEdit(row) {
  Object.assign(editForm, {
    id: row.id, invoiceId: row.invoiceId,
    newNetAmount: Number(row.newNetAmount || 0), newTaxAmount: Number(row.newTaxAmount || 0),
    newAmount: Number(row.newAmount || 0), reason: row.reason || '',
  })
  pickedInvoice.value = { netAmount: row.origNetAmount, taxAmount: row.origTaxAmount, amount: row.origAmount }
  invOptions.value = [{ id: row.invoiceId, invoiceNo: row.invoiceNo, sellerName: row.sellerName, amount: row.origAmount }]
  editVisible.value = true
}

function validateForm() {
  if (!editForm.invoiceId) { ElMessage.warning('请选择发票'); return false }
  if (editForm.newNetAmount == null || editForm.newTaxAmount == null || editForm.newAmount == null) {
    ElMessage.warning('请填写新不含税金额、新税额、新价税合计'); return false
  }
  if (Math.abs(editForm.newNetAmount + editForm.newTaxAmount - editForm.newAmount) > 0.01) {
    ElMessage.warning('价税不符：新价税合计应等于新不含税金额＋新税额'); return false
  }
  if (!editForm.reason || !editForm.reason.trim()) { ElMessage.warning('请填写变更事由'); return false }
  return true
}

async function submitApply() {
  if (!validateForm()) return
  saving.value = true
  try {
    await invChangeApi.apply({
      invoiceId: editForm.invoiceId,
      newNetAmount: editForm.newNetAmount, newTaxAmount: editForm.newTaxAmount, newAmount: editForm.newAmount,
      reason: editForm.reason.trim(),
    })
    ElMessage.success('变更申请已提交审批')
    editVisible.value = false
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) } finally { saving.value = false }
}

async function saveEdit() {
  if (!validateForm()) return
  saving.value = true
  try {
    await invChangeApi.update({
      id: editForm.id,
      newNetAmount: editForm.newNetAmount, newTaxAmount: editForm.newTaxAmount, newAmount: editForm.newAmount,
      reason: editForm.reason.trim(),
    })
    ElMessage.success('已保存')
    editVisible.value = false
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) } finally { saving.value = false }
}

async function doSubmit(row) {
  try {
    await ElMessageBox.confirm(`确认提交变更单 ${row.changeNo} 进入审批？`, '提交审批', { type: 'warning' })
  } catch { return }
  try {
    await invChangeApi.submit(row.id)
    ElMessage.success('已提交审批')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function doWithdraw(row) {
  try {
    await ElMessageBox.confirm(`确认撤回变更单 ${row.changeNo}？撤回后回到草稿可修改重提。`, '撤回', { type: 'warning' })
  } catch { return }
  try {
    await invChangeApi.withdraw(row.id)
    ElMessage.success('已撤回')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

// —— 详情 ——
const detailVisible = ref(false)
const detail = ref({})
async function openDetail(row) {
  try {
    detail.value = await invChangeApi.detail(row.id)
    detailVisible.value = true
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

onMounted(load)
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>