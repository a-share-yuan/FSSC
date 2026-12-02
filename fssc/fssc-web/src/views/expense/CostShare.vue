<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>独立费用分摊</b>
        <span style="color:#909399; font-size:12px">把一笔费用的承担额分摊到其它组织：填承担组织与比例/金额，审批通过后按行生成目标组织的报销草稿</span>
      </div>
    </template>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap">
      <el-input v-model="kw" placeholder="分摊单号/事由" clearable style="width:200px" @keyup.enter="reload" />
      <el-select v-model="status" placeholder="状态" clearable style="width:130px" @change="reload">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="审批中" value="APPROVING" />
        <el-option label="已生效" value="EFFECTIVE" />
        <el-option label="已驳回" value="REJECTED" />
        <el-option label="已作废" value="VOID" />
      </el-select>
      <el-button v-permission="'exp:share:list'" type="primary" @click="reload">查询</el-button>
      <el-button v-permission="'exp:share:create'" type="success" @click="openCreate">新建分摊单</el-button>
    </div>

    <SkeletonList v-if="loading && !rows.length" :rows="8" :cols="7" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无数据">
      <el-table-column prop="shareNo" label="分摊单号" width="165" show-overflow-tooltip sortable />
      <el-table-column prop="sourceBillNo" label="源费用单" width="155" show-overflow-tooltip>
        <template #default="{ row }">{{ row.sourceBillNo || '—' }}</template>
      </el-table-column>
      <el-table-column label="分摊总额" width="120" align="right">
        <template #default="{ row }"><b>{{ fmt(row.totalAmount) }}</b></template>
      </el-table-column>
      <el-table-column label="分摊方式" width="95" align="center">
        <template #default="{ row }">{{ row.shareMode === 'AMOUNT' ? '按金额' : '按比例' }}</template>
      </el-table-column>
      <el-table-column prop="reason" label="事由" min-width="160" show-overflow-tooltip />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="applyTime" label="提交时间" width="150" align="center" sortable />
      <el-table-column label="操作" width="215" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-permission="'exp:share:list'" link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          <el-button v-if="canEdit(row)" v-permission="'exp:share:update'" link type="warning" size="small" @click="openEdit(row)">修改</el-button>
          <el-button v-if="canEdit(row)" v-permission="'exp:share:create'" link type="success" size="small" @click="doSubmit(row)">提交</el-button>
          <el-button v-if="row.status === 'APPROVING'" v-permission="'exp:share:update'" link type="danger" size="small" @click="doWithdraw(row)">撤回</el-button>
          <el-button v-if="canEdit(row)" v-permission="'exp:share:delete'" link type="info" size="small" @click="doVoid(row)">作废</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />

    <!-- 新建/修改：源单可选，承担行按比例或金额 -->
    <el-dialog v-model="editVisible" :title="form.id ? '修改分摊单' : '新建分摊单'" width="880px" top="6vh">
      <el-form label-width="110px" :model="form">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="源费用单">
              <el-select v-model="form.sourceBillId" filterable remote clearable :remote-method="searchBills"
                         :loading="billLoading" placeholder="搜索已审批报销单（可空＝无源单分摊）" style="width:100%"
                         @change="onPickBill">
                <el-option v-for="b in billOptions" :key="b.id"
                           :label="b.billNo + '（' + (b.title || '—') + '，' + fmt(b.totalAmount) + '）'"
                           :value="b.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="源费用项">
              <el-select v-model="form.sourceItemId" filterable clearable placeholder="源单有明细可留空自动取" style="width:100%">
                <el-option v-for="i in itemFlat" :key="i.id" :label="i.label" :value="i.id" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="分摊总额" required>
              <el-input-number v-model="form.totalAmount" :min="0.01" :precision="2" :controls="false" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="分摊方式" required>
              <el-radio-group v-model="form.shareMode" @change="recalc">
                <el-radio-button label="RATIO">按比例</el-radio-button>
                <el-radio-button label="AMOUNT">按金额</el-radio-button>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="承担行合计">
              <span :style="{ color: lineSumOk ? '#67c23a' : '#f56c6c', fontWeight: 600 }">{{ lineSumText }}</span>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="分摊事由" required>
          <el-input v-model="form.reason" type="textarea" :rows="2" maxlength="500" show-word-limit
                    placeholder="如：XX 项目费用由总部与华东分公司按 6:4 共同承担" />
        </el-form-item>
        <el-form-item label="承担组织">
          <el-table :data="form.lines" size="small" border>
            <el-table-column label="目标组织" min-width="180">
              <template #default="{ row }">
                <el-select v-model="row.companyId" filterable placeholder="选择组织" style="width:100%" @change="onLineCompanyChange(row)">
                  <el-option v-for="c in companies" :key="c.id" :label="c.label" :value="c.id" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="承担部门" min-width="150">
              <template #default="{ row }">
                <el-select v-model="row.deptId" filterable clearable placeholder="可空" style="width:100%">
                  <el-option v-for="d in deptOptions[row.companyId] || []" :key="d.id" :label="d.label" :value="d.id" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column v-if="form.shareMode === 'RATIO'" label="比例(%)" width="120" align="center">
              <template #default="{ row }">
                <el-input-number v-model="row.shareRatio" :min="0" :max="100" :precision="2" :controls="false"
                                 style="width:100%" @change="recalc" />
              </template>
            </el-table-column>
            <el-table-column v-else label="金额" width="140" align="center">
              <template #default="{ row }">
                <el-input-number v-model="row.shareAmount" :min="0" :precision="2" :controls="false"
                                 style="width:100%" @change="recalc" />
              </template>
            </el-table-column>
            <el-table-column label="折算金额" width="120" align="right">
              <template #default="{ row }">{{ fmt(previewAmount(row)) }}</template>
            </el-table-column>
            <el-table-column label="备注" min-width="120">
              <template #default="{ row }"><el-input v-model="row.remark" maxlength="200" /></template>
            </el-table-column>
            <el-table-column label="操作" width="60" align="center">
              <template #default="{ $index }">
                <el-button link type="danger" size="small" @click="removeLine($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div style="margin-top:6px">
            <el-button size="small" @click="addLine">+ 添加承担组织</el-button>
            <span v-if="form.shareMode === 'RATIO'" style="margin-left:8px; color:#909399; font-size:12px">比例合计须为 100%，末行金额由系统吸收分位尾差</span>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情：头＋承担行（含生成的报销单号） -->
    <el-dialog v-model="detailVisible" title="分摊单详情" width="760px">
      <el-descriptions v-if="detail.share" :column="2" border size="small">
        <el-descriptions-item label="分摊单号">{{ detail.share.shareNo }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(detail.share.status)" size="small">{{ statusText(detail.share.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="源费用单">{{ detail.share.sourceBillNo || '—' }}</el-descriptions-item>
        <el-descriptions-item label="分摊总额">{{ fmt(detail.share.totalAmount) }}</el-descriptions-item>
        <el-descriptions-item label="分摊方式">{{ detail.share.shareMode === 'AMOUNT' ? '按金额' : '按比例' }}</el-descriptions-item>
        <el-descriptions-item label="申请人">{{ detail.share.applyUserName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="生效时间">{{ detail.share.effectTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="驳回意见">{{ detail.share.auditRemark || '—' }}</el-descriptions-item>
        <el-descriptions-item label="事由" :span="2">{{ detail.share.reason }}</el-descriptions-item>
      </el-descriptions>
      <el-table :data="detail.lines || []" size="small" border style="margin-top:10px">
        <el-table-column label="承担组织" min-width="160">
          <template #default="{ row }">{{ row.companyName || row.companyId }}</template>
        </el-table-column>
        <el-table-column label="比例(%)" width="90" align="right">
          <template #default="{ row }">{{ row.shareRatio == null ? '—' : Number(row.shareRatio).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="分摊金额" width="120" align="right">
          <template #default="{ row }">{{ fmt(row.shareAmount) }}</template>
        </el-table-column>
        <el-table-column label="生成报销单" width="160">
          <template #default="{ row }">{{ row.claimBillNo || '—' }}</template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="120" />
      </el-table>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { billApi, costShareApi, mdApi, orgApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
const status = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const fmt = (v) => (v == null ? '—' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }))
const statusText = (s) => ({ DRAFT: '草稿', APPROVING: '审批中', EFFECTIVE: '已生效', REJECTED: '已驳回', VOID: '已作废' }[s] || s || '—')
const statusTag = (s) => ({ DRAFT: 'info', APPROVING: 'warning', EFFECTIVE: 'success', REJECTED: 'danger', VOID: 'info' }[s] || 'info')
const canEdit = (row) => row.status === 'DRAFT' || row.status === 'REJECTED'

async function load() {
  loading.value = true
  try {
    const d = await costShareApi.page({
      pageNum: pageNum.value, pageSize: pageSize.value, keyword: kw.value, status: status.value,
    })
    rows.value = d.list || []
    total.value = d.total || 0
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

// —— 组织/费用项/源单 ——
const companies = ref([])
const deptOptions = reactive({})
const itemFlat = ref([])

function flatten(nodes, out = []) {
  for (const n of nodes || []) {
    out.push({ id: n.id, label: n.companyName || n.deptName || n.label || n.name })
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

async function loadItems() {
  try {
    const tree = await mdApi.expenseItems()
    const out = []
    const walk = (nodes) => {
      for (const n of nodes || []) {
        if (n.children && n.children.length) walk(n.children)
        else out.push({ id: n.id, label: n.itemName || n.label || n.name })
      }
    }
    walk(tree)
    itemFlat.value = out
  } catch { itemFlat.value = [] }
}

async function loadDepts(companyId) {
  if (!companyId || deptOptions[companyId]) return
  try {
    const tree = await orgApi.deptTree(companyId, { silent: true })
    deptOptions[companyId] = flatten(tree)
  } catch { deptOptions[companyId] = [] }
}

function onLineCompanyChange(row) {
  row.deptId = null
  loadDepts(row.companyId)
}

const billOptions = ref([])
const billLoading = ref(false)
async function searchBills(q) {
  billLoading.value = true
  try {
    const d = await billApi.myPage({ pageNum: 1, pageSize: 20, keyword: q || '', billType: 'CLAIM', status: 'APPROVED' })
    billOptions.value = d.list || []
  } catch { billOptions.value = [] } finally { billLoading.value = false }
}

async function onPickBill(id) {
  if (!id) return
  try {
    const d = await billApi.detail(id)
    const bill = d.bill || {}
    if (!form.totalAmount) form.totalAmount = Number(bill.totalAmount || 0)
    if (form.sourceBillId === id && !form.reason) form.reason = '源单 ' + (bill.billNo || '') + ' 费用跨组织分摊'
    const firstLine = (d.lines || []).find(l => l.itemId)
    if (firstLine && !form.sourceItemId) form.sourceItemId = firstLine.itemId
  } catch { /* 源单仅作参考，取不到不阻塞制单 */ }
}

// —— 新建/修改 ——
const editVisible = ref(false)
const saving = ref(false)
const form = reactive({
  id: null, sourceBillId: null, sourceItemId: null, totalAmount: null,
  reason: '', shareMode: 'RATIO', lines: [],
})

function blankLine() {
  return { companyId: null, deptId: null, shareRatio: null, shareAmount: null, remark: '' }
}

function addLine() { form.lines.push(blankLine()) }
function removeLine(i) {
  if (form.lines.length <= 1) { ElMessage.warning('至少保留一行承担组织'); return }
  form.lines.splice(i, 1)
  recalc()
}

function previewAmount(row) {
  if (form.shareMode === 'AMOUNT') return row.shareAmount
  const total = Number(form.totalAmount || 0)
  const ratio = Number(row.shareRatio || 0)
  return total > 0 ? +(total * ratio / 100).toFixed(2) : 0
}

function recalc() {
  // 仅用于界面提示；服务端在保存/提交/生效三处各校验一次
}

const lineSum = computed(() => {
  if (form.shareMode === 'RATIO') {
    return form.lines.reduce((s, l) => s + Number(l.shareRatio || 0), 0)
  }
  return form.lines.reduce((s, l) => s + Number(l.shareAmount || 0), 0)
})
const lineSumOk = computed(() => {
  if (form.shareMode === 'RATIO') return Math.abs(lineSum.value - 100) <= 0.01
  return Math.abs(lineSum.value - Number(form.totalAmount || 0)) <= 0.01
})
const lineSumText = computed(() => form.shareMode === 'RATIO'
  ? lineSum.value.toFixed(2) + ' %'
  : fmt(lineSum.value) + ' / ' + fmt(form.totalAmount))

function resetForm() {
  Object.assign(form, {
    id: null, sourceBillId: null, sourceItemId: null, totalAmount: null,
    reason: '', shareMode: 'RATIO', lines: [blankLine()],
  })
}

function openCreate() {
  resetForm()
  billOptions.value = []
  searchBills('')
  editVisible.value = true
}

async function openEdit(row) {
  try {
    const d = await costShareApi.detail(row.id)
    const s = d.share || {}
    Object.assign(form, {
      id: s.id, sourceBillId: s.sourceBillId, sourceItemId: s.sourceItemId,
      totalAmount: s.totalAmount == null ? null : Number(s.totalAmount),
      reason: s.reason || '', shareMode: s.shareMode || 'RATIO',
      lines: (d.lines || []).map(l => ({
        companyId: l.companyId, deptId: l.deptId,
        shareRatio: l.shareRatio == null ? null : Number(l.shareRatio),
        shareAmount: l.shareAmount == null ? null : Number(l.shareAmount),
        remark: l.remark || '',
      })),
    })
    if (!form.lines.length) form.lines = [blankLine()]
    form.lines.forEach(l => loadDepts(l.companyId))
    billOptions.value = s.sourceBillId ? [{ id: s.sourceBillId, billNo: s.sourceBillNo || String(s.sourceBillId), totalAmount: s.totalAmount }] : []
    editVisible.value = true
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

function validate() {
  if (!form.reason || !form.reason.trim()) { ElMessage.warning('请填写分摊事由'); return false }
  if (!form.totalAmount || Number(form.totalAmount) <= 0) { ElMessage.warning('请填写分摊总额'); return false }
  if (!form.lines.length) { ElMessage.warning('请至少添加一行承担组织'); return false }
  const ids = new Set()
  for (const l of form.lines) {
    if (!l.companyId) { ElMessage.warning('每行承担组织必选'); return false }
    if (ids.has(l.companyId)) { ElMessage.warning('同一目标组织只能出现一行'); return false }
    ids.add(l.companyId)
    if (form.shareMode === 'RATIO' && !(Number(l.shareRatio) > 0)) { ElMessage.warning('按比例分摊时每行比例必须大于 0'); return false }
    if (form.shareMode === 'AMOUNT' && !(Number(l.shareAmount) > 0)) { ElMessage.warning('按金额分摊时每行金额必须大于 0'); return false }
  }
  if (!lineSumOk.value) {
    ElMessage.warning(form.shareMode === 'RATIO' ? '分摊比例合计必须为 100%' : '分摊金额合计必须等于分摊总额')
    return false
  }
  if (!form.sourceBillId && !form.sourceItemId) {
    ElMessage.warning('无源单的独立分摊必须指定源费用项')
    return false
  }
  return true
}

async function save() {
  if (!validate()) return
  saving.value = true
  try {
    const body = {
      id: form.id, sourceBillId: form.sourceBillId, sourceItemId: form.sourceItemId,
      totalAmount: form.totalAmount, reason: form.reason.trim(), shareMode: form.shareMode,
      lines: form.lines.map(l => ({
        companyId: l.companyId, deptId: l.deptId, remark: l.remark || null,
        shareRatio: form.shareMode === 'RATIO' ? l.shareRatio : null,
        shareAmount: form.shareMode === 'AMOUNT' ? l.shareAmount : null,
      })),
    }
    if (form.id) await costShareApi.update(body)
    else await costShareApi.create(body)
    ElMessage.success('已保存')
    editVisible.value = false
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) } finally { saving.value = false }
}

async function doSubmit(row) {
  try {
    await ElMessageBox.confirm(`确认提交分摊单 ${row.shareNo} 进入审批？`, '提交审批', { type: 'warning' })
  } catch { return }
  try {
    await costShareApi.submit(row.id)
    ElMessage.success('已提交审批')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function doWithdraw(row) {
  try {
    await ElMessageBox.confirm(`确认撤回分摊单 ${row.shareNo}？撤回后回到草稿可修改重提。`, '撤回', { type: 'warning' })
  } catch { return }
  try {
    await costShareApi.withdraw(row.id)
    ElMessage.success('已撤回')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function doVoid(row) {
  try {
    await ElMessageBox.confirm(`确认作废分摊单 ${row.shareNo}？作废后不可再提交。`, '作废', { type: 'warning' })
  } catch { return }
  try {
    await costShareApi.voidShare(row.id)
    ElMessage.success('已作废')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

const detailVisible = ref(false)
const detail = ref({})
async function openDetail(row) {
  try {
    detail.value = await costShareApi.detail(row.id)
    detailVisible.value = true
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

onMounted(() => {
  load()
  loadCompanies()
  loadItems()
})
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>
