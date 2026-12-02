<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>扫描工作台</b>
        <span style="color:#909399; font-size:12px">扫描确认节点的待办按单据汇总在此；扫描完成即放行下游。扫码/输入单号可直接定位并审批在途单据</span>
      </div>
    </template>

    <!-- 扫码入口：扫码枪/H5 扫单据二维码得到单号 -->
    <div style="display:flex; gap:8px; align-items:center; margin-bottom:12px; flex-wrap:wrap">
      <el-input v-model="scanNo" placeholder="扫单据码或输入单号" clearable style="width:280px"
                @keyup.enter="locate" />
      <el-button type="primary" @click="locate">定位单据</el-button>
      <el-button v-permission="'scan:confirm'" type="success" :disabled="!located.found" @click="approveByNo">扫码审批</el-button>
      <span v-if="located.bizNo && !located.found" style="color:#e6a23c;font-size:12px">单号 {{ located.bizNo }} 没有在途待办</span>
      <span v-if="located.found" style="color:#67c23a;font-size:12px">
        已定位：{{ located.tasks?.[0]?.title || located.bizNo }} · 当前节点 {{ located.tasks?.[0]?.nodeName || '—' }}
      </span>
    </div>

    <div v-if="summaryRows.length" style="margin-bottom:12px">
      <el-tag v-for="s in summaryRows" :key="(s.bizType||'') + ':' + s.bizId" type="warning" effect="plain"
              style="margin:0 8px 8px 0">
        {{ s.bizNo || s.bizId }} · {{ s.pendingCount }} 个扫描节点待办
      </el-tag>
    </div>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap">
      <el-input v-model="kw" placeholder="单号/标题/节点" clearable style="width:220px" @keyup.enter="reload" />
      <el-button type="primary" @click="reload">查询</el-button>
      <el-button @click="load">刷新</el-button>
    </div>

    <SkeletonList v-if="loading && !rows.length" :rows="8" :cols="6" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无待扫描任务">
      <el-table-column prop="bizNo" label="单据号" width="170" show-overflow-tooltip />
      <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
      <el-table-column label="金额" width="120" align="right">
        <template #default="{ row }">{{ fmt(row.amount) }}</template>
      </el-table-column>
      <el-table-column prop="nodeName" label="扫描节点" width="140" show-overflow-tooltip />
      <el-table-column prop="createTime" label="进入待办" width="160" align="center" />
      <el-table-column label="操作" width="120" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-permission="'scan:confirm'" link type="success" size="small" @click="doScan(row)">扫描确认</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />
  </el-card>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { scanApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const scanNo = ref('')
const located = ref({})
const summaryRows = ref([])

const fmt = (v) => (v == null ? '—' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }))

async function load() {
  loading.value = true
  try {
    const d = await scanApi.page({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: kw.value })
    rows.value = d.list || []
    total.value = d.total || 0
    summaryRows.value = (await scanApi.summary()) || []
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

async function locate() {
  if (!scanNo.value.trim()) { ElMessage.warning('请扫码或输入单号'); return }
  try {
    located.value = await scanApi.locate(scanNo.value.trim())
    if (!located.value.found) ElMessage.warning('该单号没有在途待办任务')
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function approveByNo() {
  const t = located.value.tasks?.[0]
  try {
    await ElMessageBox.confirm(
      `扫码审批 ${located.value.bizNo}（${t?.nodeName || '当前节点'}）？审批通过后流程继续流转。`,
      '扫码审批', { type: 'warning' })
  } catch { return }
  try {
    const r = await scanApi.approve(located.value.bizNo, '扫码审批')
    ElMessage.success(`已审批 ${r.bizNo}（${r.nodeName || ''}）`)
    located.value = {}
    scanNo.value = ''
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

async function doScan(row) {
  let remark = ''
  try {
    const { value } = await ElMessageBox.prompt(
      `确认单据 ${row.bizNo} 的扫描节点「${row.nodeName}」已完成扫描？确认后流程放行下游。`,
      '扫描确认', { inputPlaceholder: '备注（可空）', closeOnClickModal: false, distinguishCancelAndClose: true, type: 'warning' })
    remark = String(value || '').trim()
  } catch { return }
  try {
    await scanApi.confirm(row.taskId, remark)
    ElMessage.success('扫描确认完成，流程已放行')
    load()
  } catch (e) { ElMessage.error(e.message || String(e)) }
}

onMounted(load)
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>
