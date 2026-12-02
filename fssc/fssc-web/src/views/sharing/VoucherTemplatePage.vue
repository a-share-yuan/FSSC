<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <div>
    <el-card>
      <template #header>
        <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
          <b>凭证模板</b>
          <span style="color:#909399; font-size:12px">按来源类型与金额区间匹配模板自动制证；配置行定义后按行生成多借多贷分录</span>
          <el-button size="small" style="margin-left:auto" @click="load">刷新</el-button>
        </div>
      </template>

      <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap; align-items:center">
        <el-input v-model="keyword" placeholder="模板编码/名称" clearable style="width:220px" @keyup.enter="search" />
        <el-select v-model="sourceType" placeholder="来源类型" clearable style="width:160px">
          <el-option v-for="o in SOURCE_TYPES" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetSearch">重置</el-button>
        <el-button v-if="canWrite" type="success" @click="openCreate">新增模板</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" size="small" border stripe
        :empty-text="denied ? '无权限查看：当前账号缺少读权限，请联系管理员开通' : '暂无数据'">
        <el-table-column prop="templateCode" label="模板编码" width="140" show-overflow-tooltip />
        <el-table-column prop="templateName" label="模板名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="来源类型" width="110" align="center">
          <template #default="{ row }">{{ labelOf(SOURCE_TYPES, row.sourceType) }}</template>
        </el-table-column>
        <el-table-column label="借方科目" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.debitSubjectCode ? `${row.debitSubjectCode} ${row.debitSubjectName || ''}` : '—' }}</template>
        </el-table-column>
        <el-table-column label="贷方科目" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.creditSubjectCode ? `${row.creditSubjectCode} ${row.creditSubjectName || ''}` : '—' }}</template>
        </el-table-column>
        <el-table-column label="金额区间" width="150" align="center">
          <template #default="{ row }">{{ fmt(row.amountMin) }} ~ {{ row.amountMax == null ? '不限' : fmt(row.amountMax) }}</template>
        </el-table-column>
        <el-table-column prop="priority" label="优先级" width="80" align="center" />
        <el-table-column label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'NORMAL' ? 'success' : 'info'" size="small">{{ row.status === 'NORMAL' ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canWrite" link size="small" type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link size="small" type="warning" @click="openLines(row)">行定义</el-button>
            <el-button v-if="canWrite" link size="small" type="danger" @click="del(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-if="total > pageSize" class="pager" background layout="total, prev, pager, next"
        :total="total" :page-size="pageSize" :current-page="pageNum" @current-change="(p) => { pageNum = p; load() }" />
    </el-card>

    <!-- 模板编辑弹窗（单借贷科目对＝无行定义时的兜底路径） -->
    <el-dialog v-model="dlg" :title="editing.id ? '编辑凭证模板' : '新增凭证模板'" width="640px">
      <el-form ref="formRef" :model="editing" :rules="formRules" label-width="120px" size="small">
        <el-form-item label="模板编码" prop="templateCode"><el-input v-model="editing.templateCode" placeholder="租户内唯一，如 VT_EXP_NORMAL" maxlength="64" /></el-form-item>
        <el-form-item label="模板名称" prop="templateName"><el-input v-model="editing.templateName" maxlength="128" /></el-form-item>
        <el-form-item label="来源类型" prop="sourceType">
          <el-select v-model="editing.sourceType" style="width:100%">
            <el-option v-for="o in SOURCE_TYPES" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="凭证字">
          <el-select v-model="editing.voucherWord" style="width:100%">
            <el-option v-for="o in VOUCHER_WORDS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="摘要模板"><el-input v-model="editing.summaryTemplate" placeholder="支持 {billTitle} 变量" maxlength="255" /></el-form-item>
        <el-form-item label="借方科目">
          <el-select v-model="editing.debitSubjectCode" filterable clearable allow-create default-first-option placeholder="选科目或手输编码" style="width:100%" @change="(v) => fillSubjectName(v, 'debitSubjectName')">
            <el-option v-for="s in subjectOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="借方科目名称"><el-input v-model="editing.debitSubjectName" placeholder="选科目自动带出" /></el-form-item>
        <el-form-item label="贷方科目">
          <el-select v-model="editing.creditSubjectCode" filterable clearable allow-create default-first-option placeholder="选科目或手输编码" style="width:100%" @change="(v) => fillSubjectName(v, 'creditSubjectName')">
            <el-option v-for="s in subjectOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="贷方科目名称"><el-input v-model="editing.creditSubjectName" placeholder="选科目自动带出" /></el-form-item>
        <el-form-item label="辅助核算">
          <el-checkbox v-model="editing.auxDept" :true-value="1" :false-value="0">部门</el-checkbox>
          <el-checkbox v-model="editing.auxProject" :true-value="1" :false-value="0">项目</el-checkbox>
          <el-checkbox v-model="editing.auxSupplier" :true-value="1" :false-value="0">供应商</el-checkbox>
        </el-form-item>
        <el-form-item label="金额下限"><el-input-number v-model="editing.amountMin" :min="0" :precision="2" style="width:100%" /></el-form-item>
        <el-form-item label="金额上限"><el-input-number v-model="editing.amountMax" :min="0" :precision="2" style="width:100%" placeholder="留空＝不限" /></el-form-item>
        <el-form-item label="优先级"><el-input-number v-model="editing.priority" :min="0" :precision="0" style="width:100%" /></el-form-item>
        <el-form-item label="状态">
          <el-select v-model="editing.status" style="width:100%">
            <el-option label="启用" value="NORMAL" /><el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="editing.remark" type="textarea" :rows="2" /></el-form-item>
        <div style="color:#909399; font-size:12px; padding-left:2px">未配置行定义的模板按上方单借贷科目对生成两笔分录（存量口径不变）；多借多贷请用「行定义」。</div>
      </el-form>
      <template #footer>
        <el-button @click="dlg = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- OPT-20 行定义弹窗：整表重存；空列表＝回到单借贷科目对兜底 -->
    <el-dialog v-model="dlgLines" :title="'行定义 - ' + (lineTpl.templateName || lineTpl.templateCode || '')" width="1080px">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom:8px"
        title="配置行定义后按行生成凭证（金额＝固定比例×单据总额 或 单据金额字段）；借贷合计必须相等，否则制证时报错回滚。清空全部行并保存则沿用模板单借贷科目对。" />
      <el-table :data="lineRows" v-loading="linesLoading" size="small" border empty-text="暂无行定义（当前走单借贷科目对），可点下方「添加行」">
        <el-table-column label="#" width="46" align="center"><template #default="{ $index }">{{ $index + 1 }}</template></el-table-column>
        <el-table-column label="方向" width="80">
          <template #default="{ row }">
            <el-select v-model="row.direction" size="small" style="width:100%">
              <el-option label="借" value="D" /><el-option label="贷" value="C" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="科目来源" width="120">
          <template #default="{ row }">
            <el-select v-model="row.subjectSource" size="small" style="width:100%" @change="row.subjectValue = ''">
              <el-option label="固定编码" value="FIXED" /><el-option label="单据字段" value="FIELD" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="科目编码/字段" min-width="190">
          <template #default="{ row }">
            <el-select v-if="row.subjectSource === 'FIXED'" v-model="row.subjectValue" size="small" filterable allow-create default-first-option placeholder="选科目或手输编码" style="width:100%">
              <el-option v-for="s in subjectOptions" :key="s.value" :label="s.label" :value="s.value" />
            </el-select>
            <el-select v-else v-model="row.subjectValue" size="small" placeholder="选择字段" style="width:100%">
              <el-option v-for="f in SUBJECT_FIELDS" :key="f.value" :label="f.label" :value="f.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="金额来源" width="120">
          <template #default="{ row }">
            <el-select v-model="row.amountSource" size="small" style="width:100%" @change="row.amountExpr = row.amountSource === 'FIXED_RATIO' ? 1 : ''">
              <el-option label="固定比例" value="FIXED_RATIO" /><el-option label="单据金额字段" value="FIELD" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="比例/金额字段" min-width="170">
          <template #default="{ row }">
            <el-input-number v-if="row.amountSource === 'FIXED_RATIO'" v-model="row.amountExpr" :min="0" :precision="4" :step="0.1" :controls="false" size="small" style="width:100%" />
            <el-select v-else v-model="row.amountExpr" size="small" placeholder="选择金额字段" style="width:100%">
              <el-option v-for="f in AMOUNT_FIELDS" :key="f.value" :label="f.label" :value="f.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="辅助核算" width="190" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.auxDept" :true-value="1" :false-value="0" size="small">部门</el-checkbox>
            <el-checkbox v-model="row.auxProject" :true-value="1" :false-value="0" size="small">项目</el-checkbox>
            <el-checkbox v-model="row.auxSupplier" :true-value="1" :false-value="0" size="small">供应商</el-checkbox>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="64" align="center">
          <template #default="{ $index }"><el-button link size="small" type="danger" @click="lineRows.splice($index, 1)">删除</el-button></template>
        </el-table-column>
      </el-table>
      <div style="display:flex; align-items:center; margin-top:8px">
        <el-button size="small" @click="addLine">添加行</el-button>
        <span style="margin-left:auto; color:#909399; font-size:12px">固定比例按单据总额×比例（2 位四舍五入）；比例行借贷配平请自行核对（如 借 1 / 贷 0.94＋0.06）</span>
      </div>
      <template #footer>
        <el-button @click="dlgLines = false">取消</el-button>
        <el-button type="primary" :loading="linesSaving" @click="saveLines">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { voucherTemplateApi, masterApi } from '../../api'
import { commonRules } from '@/composables/useFormRules'
import { validateForms } from '@/composables/useSubmitGuard'
import { hasPerm } from '@/utils/perm'

const SOURCE_TYPES = [
  // [注意] 取值必须与后端 VoucherTemplateService.resolveTemplate 的匹配键**逐字一致**（精确等值，无别名容错）。
  // 制证侧只有三个真实入口：审批回调 generateByTemplate(EXP_LOAN/EXP_REPAY) 与
  // generateByContract(CONTRACT)。旧值写「借款=LOAN、还款=REPAY」，与后端从不相同的
  // EXP_LOAN/EXP_REPAY 永远匹配不上 ⇒ 界面建出来的借款模板是死配置，
  // 借款单审批通过后制证静默失败（2026-11-20 人工测试 G1.15a 的同类根因）。
  { label: '费用报销', value: 'EXPENSE' }, { label: '借款', value: 'EXP_LOAN' }, { label: '付款', value: 'PAY' },
  { label: '还款', value: 'EXP_REPAY' }, { label: '合同', value: 'CONTRACT' }, { label: '预付款', value: 'ADVANCE' },
]
const VOUCHER_WORDS = [
  { label: '记', value: 'JOURNAL' }, { label: '收', value: 'RECEIPT' }, { label: '付', value: 'PAYMENT' }, { label: '转', value: 'TRANSFER' },
]
// 与后端 resolveTemplateSubjectCode / resolveTemplateLineAmount 白名单逐字同源
const SUBJECT_FIELDS = [
  { label: '单据标题（title）', value: 'title' }, { label: '单据号（billNo）', value: 'billNo' }, { label: '收款人（payeeName）', value: 'payeeName' },
]
const AMOUNT_FIELDS = [
  { label: '单据总额（totalAmount）', value: 'totalAmount' }, { label: '税额（taxAmount）', value: 'taxAmount' },
  { label: '不含税金额（netAmount）', value: 'netAmount' }, { label: '审批金额（approvedAmount）', value: 'approvedAmount' },
  { label: '审批应付（approvedPayAmount）', value: 'approvedPayAmount' }, { label: '审批应退（approvedRefundAmount）', value: 'approvedRefundAmount' },
  { label: '冲销金额（offsetAmount）', value: 'offsetAmount' }, { label: '应付金额（payableAmount）', value: 'payableAmount' },
  { label: '已付金额（paidAmount）', value: 'paidAmount' }, { label: '借款余额（loanBalance）', value: 'loanBalance' },
]
const labelOf = (opts, v) => opts.find((o) => o.value === v)?.label || v || '—'
const fmt = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

const canWrite = computed(() => hasPerm('sharing:config'))
const rows = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(20)
const keyword = ref('')
const sourceType = ref('')
const loading = ref(false)
const denied = ref(false)

async function load() {
  loading.value = true
  try {
    const d = await voucherTemplateApi.page({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value || undefined, sourceType: sourceType.value || undefined })
    rows.value = d?.list || d?.records || []
    total.value = Number(d?.total || 0)
    denied.value = false
  } catch (e) {
    if (e?.code === 4030) { denied.value = true; rows.value = []; total.value = 0 }
    else ElMessage.error(e.message)
  } finally { loading.value = false }
}
function search() { pageNum.value = 1; load() }
function resetSearch() { keyword.value = ''; sourceType.value = ''; search() }

// 科目下拉（value＝编码，模板与行定义都存编码；名称由主数据带出）
const subjectOptions = ref([])
async function loadSubjects() {
  try {
    const d = await masterApi.subject.options({})
    subjectOptions.value = (d || []).map((x) => ({ label: `${x.subjectCode} ${x.subjectName}`, value: x.subjectCode, name: x.subjectName }))
  } catch { subjectOptions.value = [] }
}
function fillSubjectName(code, prop) {
  const hit = subjectOptions.value.find((s) => s.value === code)
  if (hit) editing.value[prop] = hit.name
}

const dlg = ref(false)
const saving = ref(false)
const formRef = ref(null)
const emptyTpl = () => ({ templateCode: '', templateName: '', sourceType: 'EXPENSE', voucherWord: 'JOURNAL', summaryTemplate: '', debitSubjectCode: '', debitSubjectName: '', creditSubjectCode: '', creditSubjectName: '', auxDept: 0, auxProject: 0, auxSupplier: 0, amountMin: 0, amountMax: null, priority: 5, status: 'NORMAL', remark: '' })
const editing = ref(emptyTpl())
const formRules = {
  templateCode: commonRules.required('请输入模板编码'),
  templateName: commonRules.required('请输入模板名称'),
  sourceType: commonRules.required('请选择来源类型'),
}
function openCreate() { editing.value = emptyTpl(); dlg.value = true; formRef.value?.clearValidate?.() }
function openEdit(row) { editing.value = { ...row }; dlg.value = true; formRef.value?.clearValidate?.() }
async function save() {
  if (saving.value) return
  if (!(await validateForms([formRef]))) return
  saving.value = true
  try {
    if (editing.value.id) await voucherTemplateApi.update(editing.value)
    else await voucherTemplateApi.create(editing.value)
    ElMessage.success('已保存'); dlg.value = false; load()
  } catch (e) { ElMessage.error(e.message) } finally { saving.value = false }
}
async function del(row) {
  try { await ElMessageBox.confirm('删除后该模板不再参与制证匹配（行定义一并删除），确认删除？', '提示', { type: 'warning' }) } catch { return }
  try { await voucherTemplateApi.delete(row.id); ElMessage.success('已删除'); load() } catch (e) { ElMessage.error(e.message) }
}

// 行定义（整表重存；写门与后端同码 sharing:config，无码只读查看）
const dlgLines = ref(false)
const lineTpl = ref({})
const lineRows = ref([])
const linesLoading = ref(false)
const linesSaving = ref(false)
async function openLines(row) {
  lineTpl.value = { ...row }
  lineRows.value = []
  dlgLines.value = true
  linesLoading.value = true
  try { lineRows.value = (await voucherTemplateApi.lines(row.id)) || [] }
  catch (e) { ElMessage.error(e.message) }
  finally { linesLoading.value = false }
}
function addLine() {
  lineRows.value.push({ direction: 'D', subjectSource: 'FIXED', subjectValue: '', amountSource: 'FIXED_RATIO', amountExpr: 1, auxDept: 0, auxProject: 0, auxSupplier: 0 })
}
async function saveLines() {
  if (linesSaving.value) return
  if (!canWrite.value) { ElMessage.warning('无凭证模板配置权限（sharing:config）'); return }
  // 前置闸镜像后端 validateLine：方向/来源二值、科目与金额表达式非空、比例非负
  for (let i = 0; i < lineRows.value.length; i++) {
    const l = lineRows.value[i]
    if (l.direction !== 'D' && l.direction !== 'C') { ElMessage.warning(`第 ${i + 1} 行：请选择借贷方向`); return }
    if (!String(l.subjectValue || '').trim()) { ElMessage.warning(`第 ${i + 1} 行：请填写科目编码/字段`); return }
    if (l.amountSource === 'FIXED_RATIO') {
      if (l.amountExpr == null || l.amountExpr === '' || Number(l.amountExpr) < 0) { ElMessage.warning(`第 ${i + 1} 行：固定比例必须为非负数值`); return }
    } else if (!String(l.amountExpr || '').trim()) { ElMessage.warning(`第 ${i + 1} 行：请选择金额字段`); return }
  }
  linesSaving.value = true
  try {
    // 比例以字符串落库（amount_expr 是 varchar），与后端 BigDecimal 解析同口径
    const payload = lineRows.value.map((l) => ({ ...l, amountExpr: String(l.amountExpr) }))
    await voucherTemplateApi.saveLines(lineTpl.value.id, payload)
    ElMessage.success('行定义已保存')
    dlgLines.value = false
  } catch (e) { ElMessage.error(e.message) } finally { linesSaving.value = false }
}

onMounted(() => { loadSubjects(); load() })
</script>

<style scoped>
.pager { margin-top: 10px; justify-content: flex-end; }
</style>