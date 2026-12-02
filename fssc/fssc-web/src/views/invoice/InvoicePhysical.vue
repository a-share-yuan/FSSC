<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>实物发票台账</b>
        <span style="color:#909399; font-size:12px">纸质发票登记介质与认证抵扣到期日；到期前系统按参数提前天数对未勾选票推送预警</span>
      </div>
    </template>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap">
      <el-input v-model="kw" placeholder="发票号码/销方/代码" clearable style="width:220px" @keyup.enter="reload" />
      <el-select v-model="medium" placeholder="发票介质" clearable style="width:140px" @change="reload">
        <el-option label="纸质" value="PAPER" />
        <el-option label="数电" value="DIGITAL" />
      </el-select>
      <el-select v-model="certifyStatus" placeholder="认证状态" clearable style="width:140px" @change="reload">
        <el-option label="未勾选" value="NOT_CERTIFIED" />
        <el-option label="已勾选" value="CERTIFIED" />
        <el-option label="进项转出" value="REVERSED" />
      </el-select>
      <el-button v-permission="'inv:list'" type="primary" @click="reload">查询</el-button>
      <el-button v-permission="'inv:list'" @click="load">刷新</el-button>
    </div>

    <SkeletonList v-if="loading" :rows="8" :cols="6" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无数据">
      <el-table-column prop="invoiceCode" label="发票代码" width="110" show-overflow-tooltip sortable />
      <el-table-column prop="invoiceNo" label="发票号码" width="160" show-overflow-tooltip sortable />
      <el-table-column prop="sellerName" label="销方" min-width="140" show-overflow-tooltip />
      <el-table-column label="价税合计" width="110" align="right">
        <template #default="{ row }">{{ fmt(row.amount) }}</template>
      </el-table-column>
      <el-table-column label="介质" width="80" align="center">
        <template #default="{ row }">
          <el-tag :type="row.medium === 'PAPER' ? 'warning' : 'info'" size="small">{{ mediumText(row.medium) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="invoiceDate" label="开票日期" width="105" align="center" sortable />
      <el-table-column label="抵扣到期日" width="150" align="center" sortable prop="expireDate">
        <template #default="{ row }">
          <template v-if="row.expireDate">
            <div>{{ row.expireDate }}</div>
            <el-tag v-if="row.certifyStatus === 'NOT_CERTIFIED'" :type="expireTag(row.expireDate)" size="small">{{ expireText(row.expireDate) }}</el-tag>
          </template>
          <span v-else style="color:#c0c4cc">未登记</span>
        </template>
      </el-table-column>
      <el-table-column label="认证状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="certifyTag(row.certifyStatus)" size="small">{{ certifyText(row.certifyStatus) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="保管状态备注" min-width="160" show-overflow-tooltip />
      <el-table-column label="操作" width="100" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-permission="'inv:create'" link type="primary" size="small" @click="openRegister(row)">登记</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />

    <!-- 台账登记/维护：介质＋到期日＋保管备注（备注追加留痕，不覆盖作废/红冲原因） -->
    <el-dialog v-model="regVisible" title="实物发票登记" width="480px">
      <el-form label-width="96px" :model="regForm">
        <el-form-item label="发票">
          <span>{{ regForm.invoiceCode ? regForm.invoiceCode + ' / ' : '' }}{{ regForm.invoiceNo }}</span>
        </el-form-item>
        <el-form-item label="销方">
          <span>{{ regForm.sellerName || '—' }}</span>
        </el-form-item>
        <el-form-item label="发票介质" required>
          <el-select v-model="regForm.medium" style="width:100%">
            <el-option label="纸质" value="PAPER" />
            <el-option label="数电" value="DIGITAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="抵扣到期日">
          <el-date-picker v-model="regForm.expireDate" type="date" value-format="YYYY-MM-DD"
                          placeholder="认证/抵扣到期日（可清空）" style="width:100%" clearable />
        </el-form-item>
        <el-form-item label="保管备注">
          <el-input v-model="regForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit
                    placeholder="如：原件存财务档案室A柜（追加留痕）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="regVisible = false">取消</el-button>
        <el-button type="primary" :loading="regSaving" @click="submitRegister">保存</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { onMounted, ref, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { invoiceApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
// 台账默认聚焦纸质票；清空介质过滤可看全部
const medium = ref('PAPER')
const certifyStatus = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const fmt = (v) => (v == null ? '—' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }))
const mediumText = (m) => ({ PAPER: '纸质', DIGITAL: '数电' }[m] || m || '数电')
const certifyText = (s) => ({ NOT_CERTIFIED: '未勾选', CERTIFIED: '已勾选', REVERSED: '进项转出' }[s] || s || '—')
const certifyTag = (s) => ({ NOT_CERTIFIED: 'info', CERTIFIED: 'success', REVERSED: 'danger' }[s] || 'info')

function daysToExpire(dateStr) {
  const d = new Date(dateStr + 'T00:00:00')
  const today = new Date(); today.setHours(0, 0, 0, 0)
  return Math.round((d - today) / 86400000)
}
const expireText = (dateStr) => {
  const n = daysToExpire(dateStr)
  return n < 0 ? `已逾期${-n}天` : (n === 0 ? '今日到期' : `剩${n}天`)
}
const expireTag = (dateStr) => {
  const n = daysToExpire(dateStr)
  return n < 0 ? 'danger' : (n <= 7 ? 'warning' : 'info')
}

async function load() {
  loading.value = true
  try {
    const d = await invoiceApi.page({
      pageNum: pageNum.value, pageSize: pageSize.value,
      keyword: kw.value, medium: medium.value, certifyStatus: certifyStatus.value,
      direction: 'INPUT',
    })
    rows.value = d.list || []
    total.value = d.total || 0
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

const regVisible = ref(false)
const regSaving = ref(false)
const regForm = reactive({ invoiceId: null, invoiceCode: '', invoiceNo: '', sellerName: '', medium: 'PAPER', expireDate: '', remark: '' })

function openRegister(row) {
  regForm.invoiceId = row.id
  regForm.invoiceCode = row.invoiceCode || ''
  regForm.invoiceNo = row.invoiceNo || ''
  regForm.sellerName = row.sellerName || ''
  regForm.medium = row.medium || 'DIGITAL'
  regForm.expireDate = row.expireDate || ''
  regForm.remark = ''
  regVisible.value = true
}

async function submitRegister() {
  if (!regForm.medium) { ElMessage.warning('请选择发票介质'); return }
  regSaving.value = true
  try {
    await invoiceApi.physicalRegister({
      invoiceId: regForm.invoiceId,
      medium: regForm.medium,
      expireDate: regForm.expireDate || '',
      remark: regForm.remark,
    })
    ElMessage.success('台账登记已保存')
    regVisible.value = false
    load()
  } catch (e) {
    ElMessage.error(e.message || String(e))
  } finally { regSaving.value = false }
}

onMounted(load)
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>