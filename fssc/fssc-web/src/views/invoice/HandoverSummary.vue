<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>发票交接汇总</b>
        <span style="color:#909399; font-size:12px">按期间×移交部门统计审批通过及已接收的交接单：单数／清单行数／份数</span>
      </div>
    </template>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap">
      <el-date-picker v-model="from" type="date" placeholder="起始日期" value-format="YYYY-MM-DD" style="width:160px" />
      <el-date-picker v-model="to" type="date" placeholder="截止日期" value-format="YYYY-MM-DD" style="width:160px" />
      <el-button v-permission="'inv:handover'" type="primary" @click="load">查询</el-button>
    </div>

    <el-table :data="rows" size="small" border stripe v-loading="loading" empty-text="暂无数据"
              show-summary :summary-method="summaryMethod">
      <el-table-column prop="period" label="期间" width="110" align="center" sortable />
      <el-table-column prop="deptName" label="移交部门" min-width="180" show-overflow-tooltip />
      <el-table-column prop="handoverCount" label="交接单数" width="110" align="center" sortable />
      <el-table-column prop="lineCount" label="清单行数" width="110" align="center" sortable />
      <el-table-column prop="copies" label="份数合计" width="110" align="center" sortable />
    </el-table>
  </el-card>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { invHandoverApi } from '../../api'

const from = ref('')
const to = ref('')
const rows = ref([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const d = await invHandoverApi.summary({ from: from.value || undefined, to: to.value || undefined })
    rows.value = Array.isArray(d) ? d : []
  } finally { loading.value = false }
}

function summaryMethod({ columns, data }) {
  return columns.map((col, i) => {
    if (i === 0) return '合计'
    if (['handoverCount', 'lineCount', 'copies'].includes(col.property)) {
      return data.reduce((s, r) => s + (Number(r[col.property]) || 0), 0)
    }
    return ''
  })
}

onMounted(load)
</script>