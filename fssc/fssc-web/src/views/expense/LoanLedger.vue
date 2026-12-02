<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <div class="ledger-page">
    <!-- 汇总卡：在贷总览 + 账龄四段（点段卡即筛选该段，再点取消） -->
    <div class="stat-row">
      <div class="stat-card total">
        <div class="stat-label">在贷总余额</div>
        <div class="stat-value">{{ fmtMoney(summary.totalBalance) }}</div>
        <div class="stat-sub">共 {{ summary.totalCount || 0 }} 笔未结清</div>
      </div>
      <div class="stat-card overdue" :class="{ active: onlyOverdue }" role="button" tabindex="0"
           @click="toggleOverdue" @keyup.enter="toggleOverdue">
        <div class="stat-label">逾期未还</div>
        <div class="stat-value danger">{{ fmtMoney(summary.overdueBalance) }}</div>
        <div class="stat-sub">{{ summary.overdueCount || 0 }} 笔已过应还日期 · 点击{{ onlyOverdue ? '取消' : '只看' }}逾期</div>
      </div>
      <div class="stat-card initial">
        <div class="stat-label">期初导入未还</div>
        <div class="stat-value">{{ fmtMoney(summary.initialBalance) }}</div>
        <div class="stat-sub">上线前存量借款，还款时优先冲抵</div>
      </div>
      <div v-for="b in BUCKETS" :key="b.key" class="stat-card bucket" :class="[b.key.toLowerCase(), { active: q.bucket === b.key }]"
           role="button" tabindex="0" @click="toggleBucket(b.key)" @keyup.enter="toggleBucket(b.key)">
        <div class="stat-label">{{ b.label }}</div>
        <div class="stat-value">{{ fmtMoney(bucketBalance(b.key)) }}</div>
        <div class="stat-sub">{{ bucketCount(b.key) }} 笔 · 点击筛选</div>
        <div class="bucket-bar"><i :style="{ width: bucketPct(b.key) }" /></div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="toolbar">
          <span class="title">借款台账明细</span>
          <div class="ops">
            <el-switch v-model="onlyOverdue" size="small" active-text="仅逾期" @change="load" />
            <el-select v-model="q.source" size="small" style="width: 120px" placeholder="来源" clearable>
              <el-option label="全部来源" value="" />
              <el-option label="借款单" value="BILL" />
              <el-option label="期初导入" value="INITIAL" />
            </el-select>
            <el-input v-model="q.keyword" size="small" style="width: 190px" placeholder="单号 / 借款人 / 事由" clearable @keyup.enter="pageNum = 1" />
            <el-button size="small" type="primary" :loading="loading" @click="load">刷新</el-button>
            <el-button size="small" @click="resetFilters">重置</el-button>
            <el-button size="small" @click="doExport">导出</el-button>
          </div>
        </div>
      </template>

      <SkeletonList v-if="loading" :rows="8" :cols="10" />
      <template v-else>
        <el-table :data="pagedRows" size="small" border stripe :row-class-name="rowClass">
          <el-table-column label="来源" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.source === 'INITIAL' ? 'info' : 'primary'" effect="plain">
                {{ row.source === 'INITIAL' ? '期初导入' : '借款单' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="billNo" label="单号" width="150" show-overflow-tooltip />
          <el-table-column prop="title" label="事由" min-width="160" show-overflow-tooltip />
          <el-table-column prop="applyUserName" label="借款人" width="100" show-overflow-tooltip />
          <el-table-column label="借款日期" width="105" align="center">
            <template #default="{ row }">{{ fmtDate(row.loanDate) || '—' }}</template>
          </el-table-column>
          <el-table-column label="借款金额" width="115" align="right">
            <template #default="{ row }">{{ fmtMoney(row.loanAmount) }}</template>
          </el-table-column>
          <el-table-column label="已还金额" width="115" align="right">
            <template #default="{ row }"><span class="repaid">{{ fmtMoney(row.repaidAmount) }}</span></template>
          </el-table-column>
          <el-table-column label="在贷余额" width="120" align="right">
            <template #default="{ row }"><b class="balance">{{ fmtMoney(row.balance) }}</b></template>
          </el-table-column>
          <el-table-column label="账龄" width="130" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="bucketTag(row.agingBucket)" effect="light">{{ bucketLabel(row.agingBucket) }}</el-tag>
              <span class="aging-days">{{ row.agingDays }}天</span>
            </template>
          </el-table-column>
          <el-table-column label="应还日期" width="105" align="center">
            <template #default="{ row }">{{ fmtDate(row.expectRepayDate) || '—' }}</template>
          </el-table-column>
          <el-table-column label="逾期" width="100" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.overdue" size="small" type="danger" effect="dark">逾期{{ row.overdueDays }}天</el-tag>
              <span v-else class="muted">未逾期</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center" fixed="right">
            <template #default="{ row }">
              <el-button size="small" link type="primary" @click="openFlows(row)">
                还款记录<span v-if="row.offsetFlows && row.offsetFlows.length">({{ row.offsetFlows.length }})</span>
              </el-button>
              <el-button v-if="row.source === 'BILL'" size="small" link type="primary" @click="openTrace(row.billId, 'EXP_LOAN')">联查</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty :description="onlyOverdue ? '当前没有逾期未还的借款' : '当前没有未结清的借款'" :image-size="80" />
          </template>
        </el-table>
        <div class="pager">
          <el-pagination v-model:current-page="pageNum" v-model:page-size="pageSize" background
                         layout="total, sizes, prev, pager, next, jumper" :total="filteredRows.length"
                         :page-sizes="[10, 20, 50, 100]" small />
        </div>
      </template>
    </el-card>

    <!-- 还款/冲抵记录：逐笔流水可联查到来源还款单/报销单 -->
    <el-dialog v-model="flowsVisible" :title="`还款 / 冲抵记录 — ${flowRow?.billNo || ''}`" width="760px" destroy-on-close>
      <div v-if="flowRow" class="flow-head">
        <span>借款人：<b>{{ flowRow.applyUserName }}</b></span>
        <span>借款金额：{{ fmtMoney(flowRow.loanAmount) }} 元</span>
        <span>已还：{{ fmtMoney(flowRow.repaidAmount) }} 元</span>
        <span>在贷余额：<b class="balance">{{ fmtMoney(flowRow.balance) }}</b> 元</span>
      </div>
      <el-table :data="flowRow?.offsetFlows || []" size="small" border stripe max-height="380">
        <el-table-column label="冲抵日期" width="105" align="center">
          <template #default="{ row }">{{ fmtDate(row.offsetDate) }}</template>
        </el-table-column>
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.offsetType === 'REPAY' ? 'success' : 'warning'" effect="plain">
              {{ row.offsetType === 'REPAY' ? '还款核销' : '报销冲抵' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源单号" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.billNo || '—' }}</template>
        </el-table-column>
        <el-table-column label="单据状态" width="100" align="center">
          <template #default="{ row }">{{ STATUS_TEXT[row.billStatus] || row.billStatus || '—' }}</template>
        </el-table-column>
        <el-table-column label="冲抵金额" width="115" align="right">
          <template #default="{ row }">{{ fmtMoney(row.offsetAmount) }}</template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="70" align="center">
          <template #default="{ row }">
            <el-button v-if="row.billId" size="small" link type="primary" @click="openTrace(row.billId, flowBizType(row.billType))">联查</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="该笔借款尚无还款或冲抵记录" :image-size="70" />
        </template>
      </el-table>
      <template #footer>
        <el-button size="small" @click="flowsVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <BillTraceDrawer v-model="traceVisible" :bill-id="traceBillId" :biz-type="traceBizType" />
  </div>
</template>

<script setup>
/**
 * 借款台账 / 账龄专页：资金岗催收视角。
 * 数据＝逐笔在贷借款单＋期初导入行（后端同一道数据范围闸），账龄四段汇总卡可点选筛选；
 * 每行挂冲抵流水（还款/报销），流水与借款单本身都可联查单据追溯链。
 * 汇总口径由后端全量计算（不受本地筛选/分页影响），本地只做展示层筛选。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { billApi } from '../../api'
import { exportCsv } from '../../utils/csv'
import SkeletonList from '../../components/SkeletonList.vue'
import BillTraceDrawer from '../../components/BillTraceDrawer.vue'

const BUCKETS = [
  { key: 'LE30', label: '账龄 ≤30天' },
  { key: 'D31_60', label: '账龄 31-60天' },
  { key: 'D61_90', label: '账龄 61-90天' },
  { key: 'GT90', label: '账龄 >90天' },
]
const BUCKET_LABEL = { LE30: '≤30天', D31_60: '31-60天', D61_90: '61-90天', GT90: '>90天' }
const BUCKET_TAG = { LE30: 'success', D31_60: 'primary', D61_90: 'warning', GT90: 'danger' }
const STATUS_TEXT = {
  APPROVED: '审批通过', PARTIAL_REPAID: '部分还款', REPAID: '已结清',
  SUBMITTED: '已提交', APPROVING: '审批中', PAID: '已付款', INITIAL: '期初导入',
}
const BIZ_TYPE = { REPAY: 'EXP_REPAY', CLAIM: 'EXP_CLAIM', LOAN: 'EXP_LOAN', PAY: 'EXP_PAY', APPLY: 'EXP_APPLY' }

const loading = ref(false)
const rows = ref([])
const summary = ref({})
const onlyOverdue = ref(false)
const q = reactive({ source: '', keyword: '', bucket: '' })
const pageNum = ref(1)
const pageSize = ref(20)

const flowsVisible = ref(false)
const flowRow = ref(null)
const traceVisible = ref(false)
const traceBillId = ref(null)
const traceBizType = ref('EXP_LOAN')

async function load() {
  loading.value = true
  try {
    const data = await billApi.loanLedgerDetail({ onlyOverdue: onlyOverdue.value || undefined })
    rows.value = data?.list || []
    summary.value = data?.summary || {}
    pageNum.value = 1
  } finally {
    loading.value = false
  }
}

const filteredRows = computed(() => {
  const kw = q.keyword.trim().toLowerCase()
  return rows.value.filter((r) => {
    if (q.source && r.source !== q.source) return false
    if (q.bucket && r.agingBucket !== q.bucket) return false
    if (kw && !(`${r.billNo || ''} ${r.applyUserName || ''} ${r.title || ''}`.toLowerCase().includes(kw))) return false
    return true
  })
})
const pagedRows = computed(() => {
  const from = (pageNum.value - 1) * pageSize.value
  return filteredRows.value.slice(from, from + pageSize.value)
})

function bucketBalance(key) { return summary.value.bucketBalance?.[key] ?? 0 }
function bucketCount(key) { return summary.value.bucketCount?.[key] ?? 0 }
function bucketPct(key) {
  const total = Number(summary.value.totalBalance || 0)
  if (!total) return '0%'
  return `${Math.min(100, (Number(bucketBalance(key)) / total) * 100).toFixed(1)}%`
}
function bucketLabel(key) { return BUCKET_LABEL[key] || key }
function bucketTag(key) { return BUCKET_TAG[key] || 'info' }
function toggleBucket(key) {
  q.bucket = q.bucket === key ? '' : key
  pageNum.value = 1
}
function toggleOverdue() {
  onlyOverdue.value = !onlyOverdue.value
  load()
}
function resetFilters() {
  q.source = ''
  q.keyword = ''
  q.bucket = ''
  onlyOverdue.value = false
  load()
}
function rowClass({ row }) { return row.overdue ? 'overdue-row' : '' }
function fmtDate(v) { return v ? String(v).slice(0, 10) : '' }
function fmtMoney(v) {
  const n = Number(v || 0)
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
function flowBizType(billType) { return BIZ_TYPE[billType] || 'EXP_CLAIM' }
function openFlows(row) {
  flowRow.value = row
  flowsVisible.value = true
}
function openTrace(billId, bizType) {
  traceBillId.value = billId
  traceBizType.value = bizType
  traceVisible.value = true
}
function doExport() {
  exportCsv(filteredRows.value, [
    { label: '来源', value: (r) => (r.source === 'INITIAL' ? '期初导入' : '借款单') },
    { prop: 'billNo', label: '单号' },
    { prop: 'title', label: '事由' },
    { prop: 'applyUserName', label: '借款人' },
    { label: '借款日期', value: (r) => fmtDate(r.loanDate) },
    { prop: 'loanAmount', label: '借款金额' },
    { prop: 'repaidAmount', label: '已还金额' },
    { prop: 'balance', label: '在贷余额' },
    { prop: 'agingDays', label: '账龄(天)' },
    { label: '账龄段', value: (r) => bucketLabel(r.agingBucket) },
    { label: '应还日期', value: (r) => fmtDate(r.expectRepayDate) },
    { label: '逾期', value: (r) => (r.overdue ? `逾期${r.overdueDays}天` : '未逾期') },
  ], '借款台账')
}

onMounted(load)
</script>

<style scoped>
.ledger-page { padding: 12px; }
.stat-row {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 12px;
}
.stat-card {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px 14px;
  position: relative;
  overflow: hidden;
}
.stat-card.bucket, .stat-card.overdue { cursor: pointer; transition: border-color .15s, box-shadow .15s; }
.stat-card.bucket:hover, .stat-card.overdue:hover { border-color: var(--el-color-primary-light-5); }
.stat-card.active { border-color: var(--el-color-primary); box-shadow: 0 0 0 1px var(--el-color-primary) inset; }
.stat-label { font-size: 12px; color: var(--el-text-color-secondary); }
.stat-value { font-size: 20px; font-weight: 700; margin: 4px 0 2px; font-variant-numeric: tabular-nums; }
.stat-value.danger { color: var(--el-color-danger); }
.stat-sub { font-size: 11px; color: var(--el-text-color-secondary); }
.stat-card.total { border-top: 3px solid var(--el-color-primary); }
.stat-card.overdue { border-top: 3px solid var(--el-color-danger); }
.stat-card.initial { border-top: 3px solid var(--el-color-info); }
.stat-card.le30 { border-top: 3px solid var(--el-color-success); }
.stat-card.d31_60 { border-top: 3px solid var(--el-color-primary); }
.stat-card.d61_90 { border-top: 3px solid var(--el-color-warning); }
.stat-card.gt90 { border-top: 3px solid var(--el-color-danger); }
.bucket-bar { height: 4px; border-radius: 2px; background: var(--el-fill-color); margin-top: 8px; }
.bucket-bar i { display: block; height: 100%; border-radius: 2px; background: var(--el-color-primary); }
.stat-card.le30 .bucket-bar i { background: var(--el-color-success); }
.stat-card.d61_90 .bucket-bar i { background: var(--el-color-warning); }
.stat-card.gt90 .bucket-bar i { background: var(--el-color-danger); }
.toolbar { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.toolbar .title { font-weight: 600; }
.toolbar .ops { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.pager { display: flex; justify-content: flex-end; margin-top: 10px; }
.balance { color: var(--el-color-danger); font-variant-numeric: tabular-nums; }
.repaid { color: var(--el-color-success); font-variant-numeric: tabular-nums; }
.aging-days { margin-left: 4px; font-size: 11px; color: var(--el-text-color-secondary); }
.muted { color: var(--el-text-color-placeholder); font-size: 12px; }
.flow-head { display: flex; gap: 18px; flex-wrap: wrap; margin-bottom: 10px; font-size: 13px; color: var(--el-text-color-regular); }
:deep(.overdue-row) { --el-table-tr-bg-color: var(--el-color-danger-light-9); }
@media (max-width: 1280px) {
  .stat-row { grid-template-columns: repeat(4, minmax(0, 1fr)); }
}
@media (max-width: 768px) {
  .stat-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>