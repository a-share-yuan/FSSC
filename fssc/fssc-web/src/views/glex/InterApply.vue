<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>内部往来申请</b>
        <span style="color:#909399; font-size:12px">发起方登记应收对方的往来款，内部审批后由对方确认；期末内部往来抵消只引用双方已确认的对</span>
      </div>
    </template>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap; align-items:center">
      <el-input v-model="period" placeholder="期间 yyyyMM" clearable style="width:120px" @keyup.enter="reload" />
      <el-select v-model="status" placeholder="状态" clearable style="width:140px" @change="reload">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="内部审批中" value="APPROVING" />
        <el-option label="待对方确认" value="CONFIRMING" />
        <el-option label="双方已确认" value="CONFIRMED" />
        <el-option label="已驳回" value="REJECTED" />
        <el-option label="已作废" value="VOID" />
      </el-select>
      <el-input v-model="kw" placeholder="申请单号/事由" clearable style="width:200px" @keyup.enter="reload" />
      <el-button type="primary" @click="reload">查询</el-button>
      <el-button v-permission="'gl:inter:apply'" type="success" @click="openCreate">新建申请</el-button>
      <el-button v-permission="'gl:inter:apply'" type="warning" plain @click="openRecon">对账视图</el-button>
    </div>

    <SkeletonList v-if="loading && !rows.length" :rows="8" :cols="7" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无数据">
      <el-table-column prop="applyNo" label="申请单号" width="165" show-overflow-tooltip sortable />
      <el-table-column prop="period" label="期间" width="90" align="center" />
      <el-table-column label="发起方" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.fromCompanyName || row.fromCompanyId }}</template>
      </el-table-column>
      <el-table-column label="对方" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.toCompanyName || row.toCompanyId }}</template>
      </el-table-column>
      <el-table-column label="金额" width="120" align="right">
        <template #default="{ row }"><b>{{ fmt(row.amount) }}</b></template>
      </el-table-column>
      <el-table-column prop="reason" label="事由" min-width="150" show-overflow-tooltip />
      <el-table-column label="状态" width="105" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="applyTime" label="提交时间" width="150" align="center" sortable />
      <el-table-column label="操作" width="215" align="center" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button v-if="canEdit(row)" v-permission="'gl:inter:apply'" link type="warning" size="small" @click="openEdit(row)">修改</el-button>
          <el-button v-if="canEdit(row)" v-permission="'gl:inter:apply'" link type="success" size="small" @click="doSubmit(row)">提交</el-button>
          <el-button v-if="row.status === 'APPROVING'" v-permission="'gl:inter:apply'" link type="danger" size="small" @click="doWithdraw(row)">撤回</el-button>
          <el-button v-if="row.status === 'CONFIRMING'" v-permission="'gl:inter:confirm'" link type="success" size="small" @click="doConfirm(row)">确认</el-button>
          <el-button v-if="canEdit(row)" v-permission="'gl:inter:apply'" link type="info" size="small" @click="doVoid(row)">作废</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />

    <!-- 新建/修改 -->
    <el-dialog v-model="editVisible" :title="form.id ? '修改内部往来申请' : '新建内部往来申请'" width="560px">
      <el-form label-width="110px" :model="form">
        <el-form-item label="会计期间" required>
          <el-input v-model="form.period" placeholder="yyyyMM" maxlength="7" style="width:160px" />
        </el-form-item>
        <el-form-item label="发起方" required>
          <el-select v-model="form.fromCompanyId" filterable placeholder="本公司（挂账应收）" style="width:100%">
            <el-option v-for="c in companies" :key="c.id" :label="c.label" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="对方公司" required>
          <el-select v-model="form.toCompanyId" filterable placeholder="往来对方（应付）" style="width:100%">
            <el-option v-for="c in companies" :key="c.id" :label="c.label" :value="c.id"
                       :disabled="c.id === form.fromCompanyId" />
          </el-select>
        </el-form-item>
        <el-form-item label="往来金额" required>
          <el-input-number v-model="form.amount" :min="0.01" :precision="2" :controls="false" style="width:100%" />
        </el-form-item>
        <el-form-item label="挂账事由" required>
          <el-input v-model="form.reason" type="textarea" :rows="2" maxlength="500" show-word-limit
                    placeholder="如：代垫运费/共享服务费分摊/内部调拨价款" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情 -->
    <el-dialog v-model="detailVisible" title="内部往来申请详情" width="620px">
      <el-descriptions v-if="detail.id" :column="2" border size="small">
        <el-descriptions-item label="申请单号">{{ detail.applyNo }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(detail.status)" size="small">{{ statusText(detail.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="期间">{{ detail.period }}</el-descriptions-item>
        <el-descriptions-item label="金额">{{ fmt(detail.amount) }}</el-descriptions-item>
        <el-descriptions-item label="发起方">{{ detail.fromCompanyName || detail.fromCompanyId }}</el-descriptions-item>
        <el-descriptions-item label="对方">{{ detail.toCompanyName || detail.toCompanyId }}</el-descriptions-item>
        <el-descriptions-item label="申请人">{{ detail.applyUserName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="提交时间">{{ detail.applyTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="确认人">{{ detail.confirmUserName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="确认时间">{{ detail.confirmTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="事由" :span="2">{{ detail.reason }}</el-descriptions-item>
        <el-descriptions-item label="确认意见" :span="2">{{ detail.confirmRemark || '—' }}</el-descriptions-item>
        <el-descriptions-item label="驳回意见" :span="2">{{ detail.auditRemark || '—' }}</el-descriptions-item>
        <el-descriptions-item label="流程实例" :span="2">{{ detail.procInstId || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>

    <!-- 双方对账视图 -->
    <el-dialog v-model="reconVisible" title="内部往来对账视图" width="760px">
      <div style="display:flex; gap:8px; align-items:center; margin-bottom:10px">
        <el-input v-model="reconPeriod" placeholder="期间 yyyyMM" style="width:130px" />
        <el-button type="primary" @click="loadRecon">查询</el-button>
        <span style="color:#909399;font-size:12px">已确认金额参与期末抵消；待确认金额仅提示，不进抵消</span>
      </div>
      <el-table :data="reconRows" size="small" border empty-text="本期无内部往来申请">
        <el-table-column label="发起方" min-width="150">
          <template #default="{ row }">{{ row.fromCompanyName || row.fromCompanyId }}</template>
        </el-table-column>
        <el-table-column label="对方" min-width="150">
          <template #default="{ row }">{{ row.toCompanyName || row.toCompanyId }}</template>
        </el-table-column>
        <el-table-column label="已确认金额" width="130" align="right">
          <template #default="{ row }">{{ fmt(row.confirmedAmount) }}</template>
        </el-table-column>
        <el-table-column label="待确认金额" width="130" align="right">
          <template #default="{ row }">{{ fmt(row.pendingAmount) }}</template>
        </el-table-column>
        <el-table-column prop="appliedCount" label="单据数" width="80" align="center" />
      </el-table>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { glInterApplyApi, orgApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
const status = ref('')
const period = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const companies = ref([])

const fmt = (v) => (v == null ? '—' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }))
const statusText = (s) => ({ DRAFT: '草稿', APPROVING: '内部审批中', CONFIRMING: '待对方确认', CONFIRMED: '双方已确认', REJECTED: '已驳回', VOID: '已作废' }[s] || s || '—')
const statusTag = (s) => ({ DRAFT: 'info', APPROVING: 'warning', CONFIRMING: 'primary', CONFIRMED: 'success', REJECTED: 'danger', VOID: 'info' }[s] || 'info')
const canEdit = (row) => row.status === 'DRAFT' || row.status === 'REJECTED'

function flatten(nodes, out = []) {
  for (const n of nodes || []) {
    out.push({ id: n.id, label: n.companyName || n.label || n.name })
    if (n.children && n.children.length) flatten(n.children, out)
  }
  return out
}

async function loadCompanies() {
  try {
    const tree = await orgApi.companyTree({ silent: true })
    companies.value = flatten(tree)
  } catch { companies.value = [] }
}

async function load() {
  loading.value = true
  try {
    const d = await glInterApplyApi.page({
      pageNum: pageNum.value, pageSize: pageSize.value,
      period: period.value, status: status.value, keyword: kw.value,
    })
    rows.value = d.list || []
    total.value = d.total || 0
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

const editVisible = ref(false)
const saving = ref(false)
const form = reactive({ id: null, period: '', fromCompanyId: null, toCompanyId: null, amount: null, reason: '' })

function openCreate() {
  Object.assign(form, { id: null, period: period.value || '', fromCompanyId: null, toCompanyId: null, amount: null, reason: '' })
  editVisible.value = true
}
function openEdit(row) {
  Object.assign(form, {
    id: row.id, period: row.period, fromCompanyId: row.fromCompanyId,
    toCompanyId: row.toCompanyId, amount: Number(row.amount || 0), reason: row.reason || '',
  })
  editVisible.value = true
}

async function save() {
  if (!/^\d{6}$/.test(String(form.period || '').trim())) { ElMessage.warning('会计期间须为 yyyyMM'); return }
  if (!form.fromCompanyId || !form.toCompanyId) { ElMessage.warning('发起方与对方公司均必填'); return }
  if (form.fromCompanyId === form.toCompanyId) { ElMessage.warning('公司对不能为同一公司'); return }
  if (!(Number(form.amount) > 0)) { ElMessage.warning('往来金额必须大于 0'); return }
  if (!form.reason || !form.reason.trim()) { ElMessage.warning('请填写挂账事由'); return }
  saving.value = true
  try {
    const body = { ...form, period: String(form.period).trim(), reason: form.reason.trim() }
    if (form.id) await glInterApplyApi.update(body)
    else await glInterApplyApi.create(body)
    ElMessage.success('已保存')
    editVisible.value = false
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) } finally { saving.value = false }
}

async function doSubmit(row) {
  try { await ElMessageBox.confirm(`确认提交申请 ${row.applyNo} 进入内部审批？`, '提交', { type: 'warning' }) } catch { return }
  try { await glInterApplyApi.submit(row.id); ElMessage.success('已提交'); load() } catch (e) { ElMessage.error(e.message || String(e)) }
}
async function doWithdraw(row) {
  try { await ElMessageBox.confirm(`确认撤回申请 ${row.applyNo}？`, '撤回', { type: 'warning' }) } catch { return }
  try { await glInterApplyApi.withdraw(row.id); ElMessage.success('已撤回'); load() } catch (e) { ElMessage.error(e.message || String(e)) }
}
async function doVoid(row) {
  try { await ElMessageBox.confirm(`确认作废申请 ${row.applyNo}？`, '作废', { type: 'warning' }) } catch { return }
  try { await glInterApplyApi.voidApply(row.id); ElMessage.success('已作废'); load() } catch (e) { ElMessage.error(e.message || String(e)) }
}
async function doConfirm(row) {
  let remark = ''
  try {
    const { value } = await ElMessageBox.prompt(
      `确认对方往来 ${row.applyNo}（${fmt(row.amount)}）？确认后该笔进入期末抵消候选。`,
      '对方确认', { inputPlaceholder: '确认意见（可空）', closeOnClickModal: false, distinguishCancelAndClose: true, type: 'warning' })
    remark = String(value || '').trim()
  } catch { return }
  try {
    await glInterApplyApi.confirm(row.id, remark)
    ElMessage.success('已确认')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

const detailVisible = ref(false)
const detail = ref({})
async function openDetail(row) {
  try { detail.value = await glInterApplyApi.detail(row.id); detailVisible.value = true } catch (e) { ElMessage.error(e.message || String(e)) }
}

const reconVisible = ref(false)
const reconPeriod = ref('')
const reconRows = ref([])
function openRecon() {
  reconPeriod.value = period.value || ''
  reconRows.value = []
  reconVisible.value = true
  if (reconPeriod.value) loadRecon()
}
async function loadRecon() {
  if (!/^\d{6}$/.test(String(reconPeriod.value || '').trim())) { ElMessage.warning('期间须为 yyyyMM'); return }
  try { reconRows.value = await glInterApplyApi.recon(String(reconPeriod.value).trim()) } catch (e) { ElMessage.error(e.message || String(e)) }
}

onMounted(() => { load(); loadCompanies() })
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>
