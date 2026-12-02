<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <el-card>
    <template #header>
      <div style="display:flex; gap:16px; align-items:center; flex-wrap:wrap">
        <b>组织人员同步</b>
        <span style="color:#909399; font-size:12px">外部 HR/OA 按外部编码推送公司/部门/岗位/用户；同一编码重复推送只更新不新建。通道默认关闭，须先在外部接口配置中启用</span>
      </div>
    </template>

    <el-alert v-if="statusLoaded && !status.enabled" type="warning" :closable="false" show-icon
              title="同步通道未启用" style="margin-bottom:12px">
      <template #default>
        <span>当前租户未配置启用的「组织人员同步」通道，外部推送会被拒绝、定时拉取不会执行。</span>
        <el-button link type="primary" @click="$router.push('/system/ext-interface')">去外部接口配置</el-button>
      </template>
    </el-alert>
    <el-descriptions v-else-if="status.enabled" :column="3" border size="small" style="margin-bottom:12px">
      <el-descriptions-item label="通道状态"><el-tag type="success" size="small">已启用</el-tag></el-descriptions-item>
      <el-descriptions-item label="拉取地址">{{ status.apiUrl || '未填写（仅推送模式）' }}</el-descriptions-item>
      <el-descriptions-item label="推送令牌">
        <el-tag :type="status.tokenConfigured ? 'success' : 'info'" size="small">
          {{ status.tokenConfigured ? '已配置' : '未配置（推送不可用）' }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="映射条数">{{ status.mappingCount ?? 0 }}</el-descriptions-item>
      <el-descriptions-item label="备注" :span="2">{{ status.remark || '—' }}</el-descriptions-item>
    </el-descriptions>

    <div style="display:flex; gap:8px; margin-bottom:10px; flex-wrap:wrap; align-items:center">
      <el-select v-model="extType" placeholder="对象类型" clearable style="width:130px" @change="reload">
        <el-option label="公司" value="ORG" />
        <el-option label="部门" value="DEPT" />
        <el-option label="岗位" value="POST" />
        <el-option label="用户" value="USER" />
      </el-select>
      <el-input v-model="kw" placeholder="外部编码/名称" clearable style="width:220px" @keyup.enter="reload" />
      <el-button type="primary" @click="reload">查询</el-button>
      <el-button v-if="status.enabled && status.apiUrl" v-permission="'system:extsync:pull'"
                 type="success" :loading="pulling" @click="doPull">立即拉取</el-button>
      <el-button link type="primary" @click="$router.push('/system/ext-interface')">通道配置</el-button>
      <el-button link type="info" @click="$router.push('/system/integration-logs')">同步日志</el-button>
    </div>

    <SkeletonList v-if="loading && !rows.length" :rows="8" :cols="6" />
    <el-table :data="rows" size="small" border stripe v-else v-loading="loading" empty-text="暂无同步记录">
      <el-table-column label="类型" width="90" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="typeTag(row.extType)">{{ typeText(row.extType) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="extCode" label="外部编码" width="180" show-overflow-tooltip />
      <el-table-column prop="extName" label="外部名称" min-width="160" show-overflow-tooltip />
      <el-table-column prop="internalId" label="内部ID" width="100" align="right" />
      <el-table-column prop="source" label="来源" width="90" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === 'DISABLED' ? 'info' : 'success'" size="small">
            {{ row.status === 'DISABLED' ? '已停用' : '正常' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="syncTime" label="最后同步" width="160" align="center" />
    </el-table>
    <el-pagination class="pager" background layout="total, prev, pager, next" :total="total"
                   :page-size="pageSize" :current-page="pageNum" @current-change="p => { pageNum = p; load() }" />

    <!-- 拉取结果 -->
    <el-dialog v-model="pullVisible" title="拉取结果" width="680px">
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="总数">{{ pullResult.total ?? 0 }}</el-descriptions-item>
        <el-descriptions-item label="成功">{{ pullResult.success ?? 0 }}</el-descriptions-item>
        <el-descriptions-item label="失败">{{ pullResult.fail ?? 0 }}</el-descriptions-item>
      </el-descriptions>
      <el-table :data="pullResult.results || []" size="small" border style="margin-top:10px" max-height="360">
        <el-table-column label="类型" width="80"><template #default="{ row }">{{ typeText(row.type) }}</template></el-table-column>
        <el-table-column prop="code" label="外部编码" width="170" />
        <el-table-column label="动作" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.action === 'CREATED'" type="success" size="small">新建</el-tag>
            <el-tag v-else-if="row.action === 'UPDATED'" size="small">更新</el-tag>
            <el-tag v-else type="danger" size="small">失败</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="200" show-overflow-tooltip />
      </el-table>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { extSyncApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'

const rows = ref([])
const loading = ref(false)
const kw = ref('')
const extType = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const status = ref({})
const statusLoaded = ref(false)
const pulling = ref(false)
const pullVisible = ref(false)
const pullResult = ref({})

const typeText = (t) => ({ ORG: '公司', DEPT: '部门', POST: '岗位', USER: '用户' }[t] || t || '—')
const typeTag = (t) => ({ ORG: 'primary', DEPT: 'success', POST: 'warning', USER: 'info' }[t] || '')

async function loadStatus() {
  try {
    status.value = await extSyncApi.status()
  } catch { status.value = {} } finally { statusLoaded.value = true }
}

async function load() {
  loading.value = true
  try {
    const d = await extSyncApi.mappings({
      pageNum: pageNum.value, pageSize: pageSize.value, extType: extType.value, keyword: kw.value,
    })
    rows.value = d.list || []
    total.value = d.total || 0
  } finally { loading.value = false }
}
const reload = () => { pageNum.value = 1; load() }

async function doPull() {
  pulling.value = true
  try {
    pullResult.value = await extSyncApi.pull()
    pullVisible.value = true
    ElMessage.success(`拉取完成：成功 ${pullResult.value.success ?? 0} 条，失败 ${pullResult.value.fail ?? 0} 条`)
    load(); loadStatus()
  } catch (e) { ElMessage.error(e.message || String(e)) } finally { pulling.value = false }
}

onMounted(() => { loadStatus(); load() })
</script>

<style scoped>
.pager { margin-top: 12px; justify-content: flex-end; }
</style>
