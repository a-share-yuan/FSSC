<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <div class="actual-import-page">
    <el-card v-if="canImport" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="header-title">预算实际数导入</span>
          <div style="display:flex;gap:8px;align-items:center">
            <el-input v-model="bizNo" size="small" placeholder="批次号（可选，留空自动生成）" clearable style="width:220px" />
            <el-upload :show-file-list="false" :before-upload="handleFile" accept=".csv">
              <el-button type="primary" size="small">上传 CSV</el-button>
            </el-upload>
            <el-button size="small" @click="downloadTemplate">下载模板</el-button>
          </div>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon style="margin-bottom:12px"
        title="实际数命中预算行后即扣减「已用」并写核销流水留痕。两种定位方式任选其一：① 填「预算明细ID」（见预算科目页）精确命中；② 留空明细ID，按「费用项＋公司＋部门＋年度」定位。金额必填且为正数。" />
      <el-alert v-if="lookupError" type="warning" :closable="false" show-icon style="margin-bottom:12px" :title="lookupError" />

      <!-- 解析后的预览与逐行校验 -->
      <template v-if="previewRows.length">
        <div class="preview-bar">
          <span>共 <b>{{ previewRows.length }}</b> 行</span>
          <span class="ok">通过 {{ okCount }} 行</span>
          <span class="err">错误 {{ errCount }} 行</span>
          <span>有效行金额合计 <b>{{ fmt(okAmount) }}</b></span>
          <div style="flex:1" />
          <el-button size="small" @click="exportPreview">导出校验结果</el-button>
          <el-button size="small" @click="clearAll">清空</el-button>
          <el-button type="primary" size="small" :loading="importing" :disabled="!okCount" @click="doImport">
            开始导入（{{ okCount }} 行）
          </el-button>
        </div>

        <el-table :data="previewRows" size="small" stripe border max-height="420" :row-class-name="rowClass" empty-text="暂无数据">
          <el-table-column label="行号" width="60" align="center">
            <template #default="{ row }">{{ row.lineNo }}</template>
          </el-table-column>
          <el-table-column label="预算明细ID" width="100" align="center">
            <template #default="{ row }">{{ row.raw.budgetItemId || '—' }}</template>
          </el-table-column>
          <el-table-column label="费用项" min-width="120" show-overflow-tooltip>
            <template #default="{ row }">{{ row.raw.item || '—' }}</template>
          </el-table-column>
          <el-table-column label="公司" min-width="120" show-overflow-tooltip>
            <template #default="{ row }">{{ row.raw.company || '—' }}</template>
          </el-table-column>
          <el-table-column label="部门" min-width="110" show-overflow-tooltip>
            <template #default="{ row }">{{ row.raw.dept || '—' }}</template>
          </el-table-column>
          <el-table-column label="年度" width="70" align="center">
            <template #default="{ row }">{{ row.raw.year || '—' }}</template>
          </el-table-column>
          <el-table-column label="金额" width="110" align="right">
            <template #default="{ row }">{{ row.raw.amount || '—' }}</template>
          </el-table-column>
          <el-table-column label="校验" width="100" align="center">
            <template #default="{ row }">
              <el-tooltip :disabled="!stateOf(row).msg" :content="stateOf(row).msg" placement="top">
                <el-tag :type="stateOf(row).type" size="small">{{ stateOf(row).label }}</el-tag>
              </el-tooltip>
            </template>
          </el-table-column>
          <el-table-column label="说明" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">
              <span :class="stateOf(row).type === 'danger' ? 'err' : 'muted'">{{ stateOf(row).msg || '—' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <el-empty v-else description="请上传按模板填写的 CSV 文件，解析后在此预览并逐行校验" :image-size="80" />

      <!-- 导入结果：批次号 + 成功/失败统计 + 后端逐行错误回报 -->
      <template v-if="importResult">
        <el-divider content-position="left">导入结果</el-divider>
        <el-alert :type="importResult.failedCount ? 'warning' : 'success'" :closable="false" show-icon style="margin-bottom:8px"
          :title="`批次 ${importResult.batchNo}：成功 ${importResult.successCount} 行 / ${fmt(importResult.successAmount)} 元，失败 ${importResult.failedCount} 行`" />
        <div v-if="importResult.failures?.length" class="failure-list">
          <div v-for="(msg, i) in importResult.failures" :key="i" class="failure-item">{{ msg }}</div>
        </div>
        <el-alert v-else type="success" :closable="false" title="全部行导入成功，无失败记录。" />
      </template>
    </el-card>

    <el-card v-else shadow="never">
      <el-result icon="warning" title="暂无访问权限"
        sub-title="当前账号缺少「预算明细」导入权限（budget:item:create），如需导入请向管理员申请授权。" />
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { budgetApi, mdApi, orgApi } from '../../api'
import { exportCsv } from '../../utils/csv'
import { formatMoney } from '@/utils/format'
import { hasPerm } from '@/utils/perm'

// 与后端 @RequiresPerm("budget:item:create") 同一把钥匙：无权不渲染导入区
const canImport = hasPerm('budget:item:create')
const fmt = (v) => formatMoney(v, '—')

const bizNo = ref('')
const importing = ref(false)
const previewRows = ref([])
const importResult = ref(null)
const lookupError = ref('')

// 名称→ID 解析所需主数据（费用项树放开给所有登录用户；组织/项目缺权时降级，仅明细ID直填可用）
const expenseItems = ref([])
const companies = ref([])
const depts = ref([])
const projects = ref([])

function flatten(nodes, out = []) {
  if (!Array.isArray(nodes)) return out
  for (const n of nodes) {
    if (!n) continue
    out.push(n)
    if (Array.isArray(n.children) && n.children.length) flatten(n.children, out)
  }
  return out
}
const norm = (s) => String(s == null ? '' : s).trim().toLowerCase().replace(/\s+/g, '')

const expenseByCode = computed(() => { const m = new Map(); for (const it of expenseItems.value) if (it.itemCode) m.set(norm(it.itemCode), it); return m })
const expenseByName = computed(() => { const m = new Map(); for (const it of expenseItems.value) if (it.itemName) m.set(norm(it.itemName), it); return m })
const expenseById = computed(() => { const m = new Map(); for (const it of expenseItems.value) m.set(Number(it.id), it); return m })
const companyByName = computed(() => { const m = new Map(); for (const c of companies.value) if (c.companyName) m.set(norm(c.companyName), c.id); return m })
const companyById = computed(() => { const m = new Map(); for (const c of companies.value) m.set(Number(c.id), c.id); return m })
const deptByName = computed(() => { const m = new Map(); for (const d of depts.value) if (d.deptName) m.set(norm(d.deptName), d.id); return m })
const deptById = computed(() => { const m = new Map(); for (const d of depts.value) m.set(Number(d.id), d.id); return m })
const projectByName = computed(() => { const m = new Map(); for (const p of projects.value) if (p.projectName) m.set(norm(p.projectName), p.id); return m })
const projectById = computed(() => { const m = new Map(); for (const p of projects.value) m.set(Number(p.id), p.id); return m })

function resolveExpenseItem(text) {
  const k = norm(text)
  return expenseByCode.value.get(k) || expenseByName.value.get(k) || (/^\d+$/.test(text.trim()) ? expenseById.value.get(Number(text.trim())) : null) || null
}
function resolveId(text, byName, byId) {
  const k = norm(text)
  if (byName.value.has(k)) return byName.value.get(k)
  if (/^\d+$/.test(text.trim()) && byId.value.has(Number(text.trim()))) return Number(text.trim())
  return null
}

async function loadLookups() {
  let failed = 0
  await Promise.all([
    mdApi.expenseItems().then((r) => { expenseItems.value = flatten(r || []) }).catch(() => { failed++ }),
    orgApi.companyTree().then((r) => { companies.value = flatten(r || []) }).catch(() => { failed++ }),
    orgApi.deptTree().then((r) => { depts.value = flatten(r || []) }).catch(() => { failed++ }),
    mdApi.projects({ pageNum: 1, pageSize: 500 }).then((r) => { projects.value = r?.list || r?.records || [] }).catch(() => { failed++ }),
  ])
  if (failed) lookupError.value = '部分主数据加载失败，按名称定位可能不可用；可改用「预算明细ID」直填，或刷新重试。'
}

// ---- CSV 解析（支持引号转义、CRLF、BOM、# 注释行）----
function parseCsv(text) {
  const s = String(text).replace(/^\ufeff/, '')
  const rows = []
  let row = [], field = '', inQuotes = false
  for (let i = 0; i < s.length; i++) {
    const ch = s[i]
    if (inQuotes) {
      if (ch === '"') { if (s[i + 1] === '"') { field += '"'; i++ } else inQuotes = false }
      else field += ch
    } else if (ch === '"') inQuotes = true
    else if (ch === ',') { row.push(field); field = '' }
    else if (ch === '\n') { row.push(field); rows.push(row); row = []; field = '' }
    else if (ch !== '\r') field += ch
  }
  if (field.length > 0 || row.length > 0) { row.push(field); rows.push(row) }
  return rows
}

const HEADER_ALIASES = {
  budgetItemId: ['预算明细id', '预算明细', '明细id', 'budgetitemid', 'budget_item_id'],
  item: ['费用项', '费用项名称', '费用项编码', '费用类型', 'item', 'itemname', 'itemcode', 'itemid'],
  company: ['公司', '公司名称', 'company', 'companyname', 'companyid'],
  dept: ['部门', '部门名称', 'dept', 'deptname', 'deptid'],
  year: ['年度', '预算年度', 'year', 'budgetyear'],
  project: ['项目', '项目名称', 'project', 'projectname', 'projectid'],
  amount: ['金额', '实际金额', '实际数', 'amount'],
}
function buildColIndex(headerCells) {
  const idx = {}
  headerCells.forEach((cell, i) => {
    const k = norm(cell)
    for (const key in HEADER_ALIASES) {
      if (idx[key] == null && HEADER_ALIASES[key].includes(k)) idx[key] = i
    }
  })
  return idx
}
const parseId = (v) => { const t = String(v == null ? '' : v).trim(); return /^\d+$/.test(t) && Number(t) > 0 ? Number(t) : null }
function parseAmount(v) {
  const t = String(v == null ? '' : v).replace(/[,\s￥¥]/g, '')
  if (!t) return null
  const n = Number(t)
  return Number.isFinite(n) ? n : null
}

async function handleFile(file) {
  try {
    const text = await file.text()
    const all = parseCsv(text).filter((r) => {
      const first = String(r[0] || '').trim()
      if (first.startsWith('#')) return false
      return r.some((c) => String(c || '').trim() !== '')
    })
    if (all.length < 2) { ElMessage.warning('文件为空或缺少数据行（首行须为列标题）'); return false }
    const colIdx = buildColIndex(all[0])
    if (colIdx.amount == null) { ElMessage.error('模板缺少「金额」列，请下载标准模板填写'); return false }
    if (colIdx.budgetItemId == null && colIdx.item == null) { ElMessage.error('模板须含「预算明细ID」或「费用项」列以定位预算行'); return false }
    const dataRows = all.slice(1)
    if (dataRows.length > 5000) { ElMessage.error('单次最多导入 5000 行，请拆分文件'); return false }
    const cell = (r, key) => colIdx[key] == null ? '' : String(r[colIdx[key]] == null ? '' : r[colIdx[key]]).trim()
    previewRows.value = dataRows.map((r, i) => validateRow({
      lineNo: i + 1,
      raw: {
        budgetItemId: cell(r, 'budgetItemId'), item: cell(r, 'item'), company: cell(r, 'company'),
        dept: cell(r, 'dept'), year: cell(r, 'year'), project: cell(r, 'project'), amount: cell(r, 'amount'),
      },
    }))
    importResult.value = null
    ElMessage.success(`已解析 ${previewRows.value.length} 行，通过 ${okCount.value} 行`)
  } catch (e) {
    ElMessage.error('文件解析失败：' + (e.message || e))
  }
  return false
}

// 逐行校验＋名称→ID 解析，产出可直接提交后端的 payload
function validateRow(row) {
  const errors = []
  const payload = {}
  const raw = row.raw
  const amt = parseAmount(raw.amount)
  if (amt == null || amt <= 0) errors.push('金额为空或非正数')
  else payload.amount = Math.round(amt * 100) / 100

  const bid = parseId(raw.budgetItemId)
  if (raw.budgetItemId && bid == null) errors.push('预算明细ID须为正整数')
  if (bid != null) {
    // 直填明细ID：精确命中，不再叠加维度，避免后端跨主体重定位带来意外
    payload.budgetItemId = bid
  } else {
    if (!raw.item) errors.push('未填预算明细ID时，费用项必填')
    else {
      const it = resolveExpenseItem(raw.item)
      if (!it) errors.push(`费用项「${raw.item}」未匹配到主数据`)
      else payload.itemId = it.id
    }
    if (raw.company) { const cid = resolveId(raw.company, companyByName, companyById); if (cid == null) errors.push(`公司「${raw.company}」未匹配到组织`); else payload.companyId = cid }
    if (raw.dept) { const did = resolveId(raw.dept, deptByName, deptById); if (did == null) errors.push(`部门「${raw.dept}」未匹配到组织`); else payload.deptId = did }
    if (raw.project) { const pid = resolveId(raw.project, projectByName, projectById); if (pid == null) errors.push(`项目「${raw.project}」未匹配到主数据`); else payload.projectId = pid }
    if (raw.year) { const y = parseId(raw.year); if (y == null || y < 2000 || y > 2100) errors.push('年度须为 2000-2100 的整数'); else payload.budgetYear = y }
  }
  return { ...row, payload: errors.length ? null : payload, errors, status: errors.length ? 'error' : 'ok', submittedIndex: null, backendStatus: null, backendMsg: null }
}

const okCount = computed(() => previewRows.value.filter((r) => r.status === 'ok').length)
const errCount = computed(() => previewRows.value.filter((r) => r.status === 'error').length)
const okAmount = computed(() => previewRows.value.reduce((s, r) => s + (r.status === 'ok' ? Number(r.payload?.amount || 0) : 0), 0))

// 行状态：导入前显校验态，导入后叠加后端逐行结果（后端「第 N 行」按提交的有效行序计数）
function stateOf(row) {
  if (row.backendStatus === 'success') return { label: '已导入', type: 'success', msg: '后端核销成功' }
  if (row.backendStatus === 'fail') return { label: '导入失败', type: 'danger', msg: row.backendMsg || '后端拒绝该行' }
  if (row.status === 'error') return { label: '错误', type: 'danger', msg: row.errors.join('；') }
  return { label: '通过', type: 'success', msg: '' }
}
function rowClass({ row }) {
  const s = stateOf(row)
  return s.type === 'danger' ? 'row-red' : (row.backendStatus === 'success' ? 'row-green' : '')
}

async function doImport() {
  const valid = previewRows.value.filter((r) => r.status === 'ok')
  if (!valid.length) { ElMessage.warning('没有可导入的有效行'); return }
  importing.value = true
  try {
    const res = await budgetApi.actualImport({ bizNo: bizNo.value.trim() || undefined, rows: valid.map((r) => r.payload) })
    importResult.value = res || { batchNo: '—', successCount: 0, failedCount: 0, successAmount: 0, failures: ['返回为空'] }
    const failByIdx = new Map()
    for (const msg of (importResult.value.failures || [])) {
      const m = /^第\s*(\d+)\s*行/.exec(msg)
      if (m) failByIdx.set(Number(m[1]), msg)
    }
    valid.forEach((r, i) => {
      r.submittedIndex = i + 1
      const fm = failByIdx.get(i + 1)
      r.backendStatus = fm ? 'fail' : 'success'
      r.backendMsg = fm || null
    })
    ElMessage.success(`导入完成：成功 ${importResult.value.successCount} 行，失败 ${importResult.value.failedCount} 行`)
  } catch (e) {
    ElMessage.error(e.message || '导入失败')
  } finally {
    importing.value = false
  }
}

function clearAll() {
  previewRows.value = []
  importResult.value = null
}

function exportPreview() {
  exportCsv(previewRows.value, [
    { label: '行号', value: (r) => r.lineNo },
    { label: '预算明细ID', value: (r) => r.raw.budgetItemId },
    { label: '费用项', value: (r) => r.raw.item },
    { label: '公司', value: (r) => r.raw.company },
    { label: '部门', value: (r) => r.raw.dept },
    { label: '年度', value: (r) => r.raw.year },
    { label: '项目', value: (r) => r.raw.project },
    { label: '金额', value: (r) => r.raw.amount },
    { label: '校验状态', value: (r) => stateOf(r).label },
    { label: '说明', value: (r) => stateOf(r).msg },
  ], '预算实际数导入校验')
}

function downloadTemplate() {
  const year = new Date().getFullYear()
  const tpl = [
    '# 预算实际数导入模板',
    '# 命中预算行即扣减「已用」并写核销流水。两种定位方式任选其一：',
    '#   方式一（精确）：填「预算明细ID」（见预算科目页），其余维度列可留空。',
    '#   方式二：留空「预算明细ID」，填「费用项」（名称或编码），可选填公司/部门/年度/项目缩小匹配。',
    '# 「金额」必填且为正数；公司/部门/项目按名称匹配主数据；年度填四位数字。',
    '# 以 # 开头的行为注释，导入时自动忽略；首行列标题请勿改动。',
    '预算明细ID,费用项,公司,部门,年度,项目,金额',
    `,差旅费,,,${year},,1000.00`,
  ].join('\r\n')
  const blob = new Blob(['\ufeff' + tpl], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = '预算实际数导入模板.csv'
  a.click()
  URL.revokeObjectURL(a.href)
}

onMounted(() => { if (canImport) loadLookups() })
</script>

<style scoped>
.actual-import-page { min-height: 100%; }
.card-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.header-title { font-size: 15px; font-weight: 600; color: var(--app-text, #303133); }
.preview-bar { display: flex; gap: 16px; align-items: center; margin-bottom: 10px; font-size: 13px; flex-wrap: wrap; }
.preview-bar .ok { color: #67c23a; }
.preview-bar .err { color: #f56c6c; }
.err { color: #f56c6c; }
.muted { color: #909399; }
.failure-list { max-height: 220px; overflow: auto; font-size: 12px; line-height: 1.9; color: #e6a23c; border: 1px solid var(--el-border-color-lighter); border-radius: 4px; padding: 8px 12px; }
.failure-item { white-space: pre-wrap; word-break: break-all; }
:deep(.row-red) { background-color: rgba(245, 108, 108, 0.12) !important; }
:deep(.row-green) { background-color: rgba(103, 194, 58, 0.12) !important; }
</style>