<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-dialog v-model="innerVisible" :title="mode === 'voucher' ? '凭证套打预览' : '单据打印预览'" width="720px" top="3vh"
             destroy-on-close append-to-body class="print-dialog">
    <!-- 业务套打版式选择（仅报销/借款/对公付款有预置版式）：整套＝封面＋明细页按页序连续打印 -->
    <div v-if="mode === 'bill' && printBizType" class="layout-bar">
      <span class="layout-label">套打版式</span>
      <el-select v-model="layout" size="small" style="width: 300px" :loading="layoutLoading">
        <el-option label="通用版式（按下方预览打印）" value="" />
        <el-option v-for="o in layoutOptions" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <span v-if="layout" class="layout-tip">预览仍为通用版式，打印时按所选套打版式输出</span>
    </div>
    <div class="print-area">
      <!-- 单据打印 -->
      <template v-if="mode === 'bill' && bill">
        <h2 class="print-title">{{ billTitle }}</h2>
        <table class="p-head">
          <tr><td>单号：{{ bill.billNo }}</td><td>制单日期：{{ bill.applyDate || '-' }}</td></tr>
          <tr><td>申请人：{{ bill.applyUserName || '-' }}</td><td>部门：{{ bill.deptName || '-' }}</td></tr>
          <tr><td>公司：{{ bill.companyName || '-' }}</td><td>状态：{{ statusLabel(bill.status) }}</td></tr>
        </table>
        <table class="p-detail" border="1" cellspacing="0">
          <colgroup><col style="width:22%"><col style="width:58%"><col style="width:20%"></colgroup>
          <thead><tr><th>费用项</th><th>摘要</th><th>金额</th></tr></thead>
          <tbody>
            <tr v-for="(l, i) in billLines" :key="i">
              <td>{{ l.expenseItemName || l.expenseItemId }}</td>
              <td>{{ l.summary }}</td>
              <td class="num">{{ fmt(l.amount) }}</td>
            </tr>
          </tbody>
          <tfoot><tr><td colspan="2" class="num">合计</td><td class="num">{{ fmt(bill.totalAmount) }}</td></tr></tfoot>
        </table>
        <p class="p-foot">审批：{{ statusLabel(bill.status) }}　　制单人：{{ makerName }}　　打印日期：{{ today }}</p>
      </template>

      <!-- 凭证套打 -->
      <template v-else-if="mode === 'voucher' && voucher">
        <h2 class="print-title">记 账 凭 证</h2>
        <table class="p-head">
          <tr><td>凭证号：{{ voucher.voucherNo }}</td><td>日期：{{ voucher.voucherDate || '' }}</td><td>附单据：{{ attachCount }} 张</td></tr>
        </table>
        <table class="p-detail" border="1" cellspacing="0">
          <thead><tr><th style="width:50px">行</th><th>摘要</th><th>科目</th><th style="width:90px">借方金额</th><th style="width:90px">贷方金额</th></tr></thead>
          <tbody>
            <tr v-for="(l, i) in voucherLines" :key="i">
              <td>{{ l.lineNo || i + 1 }}</td>
              <td>{{ l.summary }}</td>
              <td>{{ l.subjectName || l.subjectCode }}</td>
              <td class="num">{{ l.direction === 'DEBIT' ? fmt(l.amount) : '' }}</td>
              <td class="num">{{ l.direction === 'CREDIT' ? fmt(l.amount) : '' }}</td>
            </tr>
          </tbody>
          <tfoot>
            <tr><td colspan="3" class="num">合计</td><td class="num">{{ fmt(voucher.debitTotal) }}</td><td class="num">{{ fmt(voucher.creditTotal) }}</td></tr>
          </tfoot>
        </table>
        <p class="p-foot">制单：　　　　审核：　　　　记账：　　　　出纳：　　　　打印日期：{{ today }}</p>
      </template>
    </div>
    <template #footer>
      <el-button @click="innerVisible = false">关闭</el-button>
      <el-button type="primary" :loading="isPrinting" @click="doPrint">打印</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { statusLabel } from '@/constants/billStatus.js'
import { billTypeLabel } from '@/constants/enums.js'
import { http } from '@/api'
import { usePrintTemplate } from '@/composables/usePrintTemplate'

const props = defineProps({
  visible: { type: Boolean, default: false },
  mode: { type: String, default: 'bill' }, // bill 单据 / voucher 凭证
  bill: { type: Object, default: null },
  billLines: { type: Array, default: () => [] },
  voucher: { type: Object, default: null },
  voucherLines: { type: Array, default: () => [] },
  attachCount: { type: Number, default: 0 },
})
const emit = defineEmits(['update:visible'])

const innerVisible = computed({
  get: () => props.visible,
  set: (v) => emit('update:visible', v),
})

const today = new Date().toLocaleDateString('zh-CN')

const billTitle = computed(() => {
  const t = billTypeLabel(props.bill?.billType)
  return t ? `${t}单` : '单据'
})

const makerName = computed(() => {
  const b = props.bill || {}
  if (b.createByName) return b.createByName
  return b.createBy != null && b.createBy === b.applyUserId ? (b.applyUserName || '-') : '-'
})

function fmt(v) {
  return Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2 })
}

// 单据类型 → 套打引擎业务类型：仅报销/借款/对公付款三域预置了业务版式，其余单据保持原直印路径
const PRINT_BIZ = { CLAIM: 'EXPENSE_CLAIM', LOAN: 'LOAN', PAY: 'CORP_PAY' }
const printBizType = computed(() => PRINT_BIZ[props.bill?.billType] || null)

const { isPrinting, printByBiz } = usePrintTemplate()
const layout = ref('')
const layoutLoading = ref(false)
const layoutOptions = ref([])

// 打开弹窗时拉取该业务的版式清单（整套在前、单模板在后）；silent：拉不到不弹错，退回通用版式
watch(() => [props.visible, printBizType.value], async ([vis, biz]) => {
  if (!vis || !biz) return
  layout.value = ''
  layoutOptions.value = []
  layoutLoading.value = true
  try {
    const [tpls, sets] = await Promise.all([
      http.get(`/tenant/masterdata/print/template/biz/${biz}`, { silent: true }),
      http.get('/tenant/masterdata/print/set/list', { silent: true }),
    ])
    const opts = []
    for (const s of sets || []) {
      if (s.bizType === biz && s.status === 'ENABLED') opts.push({ value: 'set:' + s.setCode, label: `${s.setName}（整套）` })
    }
    for (const t of tpls || []) opts.push({ value: 'tpl:' + t.templateCode, label: t.templateName })
    layoutOptions.value = opts
  } catch { layoutOptions.value = [] } finally { layoutLoading.value = false }
})

/** 单据数据 → 套打引擎 {head, lines}：extJson 承载开户行/收款账号等扩展字段，兼容字符串与对象两种形态 */
function buildPrintData() {
  const b = props.bill || {}
  let ext = b.extJson
  if (typeof ext === 'string') { try { ext = JSON.parse(ext) } catch { ext = {} } }
  ext = ext || {}
  const head = {
    billNo: b.billNo,
    applyDate: b.applyDate,
    applyUserName: b.applyUserName,
    deptName: b.deptName,
    companyName: b.companyName,
    currencyCode: b.currencyCode,
    totalAmount: b.totalAmount,
    amount: b.totalAmount,
    amountCn: b.amountCn,
    loanAmount: b.totalAmount,
    repayDate: b.expectRepayDate || ext.repayDate,
    payeeName: b.payeeName || ext.payeeName,
    payeeBank: ext.payeeBankName || ext.bankName || b.payeeBank,
    payeeAccount: b.payeeAccountNo || ext.payeeAccountNo,
    reason: b.remark || b.title,
  }
  const lines = (props.billLines || []).map((l) => ({
    expenseDate: l.expenseDate || '',
    expenseItemName: l.expenseItemName || l.itemName || '',
    summary: l.summary || l.remark || '',
    amount: l.amount,
  }))
  return { head, lines }
}

async function doPrint() {
  // 选了业务版式 → 走后端套打引擎（毫米坐标渲染＋必录拦截）；通用版式沿用本页预览直印
  if (layout.value && printBizType.value) {
    const opts = {
      title: billTitle.value,
      onBlocked: (missing) => ElMessage.warning('以下必录字段未填写，无法打印：' + missing.map((m) => m.label || m.itemKey).join('、')),
    }
    if (layout.value.startsWith('set:')) opts.setCode = layout.value.slice(4)
    else opts.templateCode = layout.value.slice(4)
    try {
      await printByBiz(printBizType.value, buildPrintData(), opts)
    } catch (e) { ElMessage.error(e.message || '套打渲染失败') }
    return
  }
  const html = document.querySelector('.print-dialog .print-area')?.innerHTML || ''
  if (!html) return
  const w = window.open('', '_blank', 'width=820,height=600')
  if (!w) return
  w.document.write(`<html><head><title>${billTitle.value || '打印'}</title><style>
    @page { size: A4; margin: 12mm; }
    body { font-family: SimSun, serif; font-size: 13px; color: #000; margin: 24px; }
    .print-title { text-align: center; font-size: 18px; font-weight: bold; letter-spacing: 4px; margin-bottom: 12px; }
    table { width: 100%; border-collapse: collapse; }
    .p-head td { padding: 3px 6px; }
    .p-detail th, .p-detail td { border: 1px solid #000; padding: 4px 6px; text-align: left; }
    .p-detail .num { text-align: right; }
    .p-foot { margin-top: 12px; }
  </style></head><body>${html}</body></html>`)
  w.document.close()
  w.focus()
  w.print()
  setTimeout(() => w.close(), 500)
}
</script>

<style scoped>
.layout-bar { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
.layout-bar .layout-label { font-size: 13px; color: #606266; }
.layout-bar .layout-tip { font-size: 12px; color: #909399; }
.print-area .print-title { text-align: center; font-size: 18px; font-weight: bold; letter-spacing: 4px; margin: 6px 0 12px; }
.print-area .p-head,
.print-area .p-detail { width: 100%; border-collapse: collapse; }
.print-area .p-head td { padding: 3px 6px; }
.print-area .p-detail th,
.print-area .p-detail td { border: 1px solid #000; padding: 4px 6px; text-align: left; }
.print-area .p-detail .num { text-align: right; }
.print-area .p-foot { margin-top: 12px; }
</style>
