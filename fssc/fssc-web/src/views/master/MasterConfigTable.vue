<!-- SPDX-License-Identifier: AGPL-3.0-or-later -->
<!-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE) -->

<template>
  <div>
    <!-- Toolbar -->
    <div style="display: flex; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; align-items: center">
      <el-select
        v-if="!cfg.readOnly"
        v-model="currentVariantId"
        class="variant-select"
        size="small"
        :placeholder="$t('master.masterConfig.Query')"
        clearable
        :loading="variantLoading"
        @change="selectVariant"
      >
        <el-option v-for="v in variantList" :key="v.id" :label="(v.isDefault === 1 ? '★ ' : '') + v.variantName" :value="v.id" />
      </el-select>
      <el-dropdown v-if="!cfg.readOnly" trigger="click" @command="onVariantCommand">
        <el-button size="small">{{ $t('master.masterConfig.Plan') }}</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="save">另存为方案</el-dropdown-item>
            <el-dropdown-item command="update" :disabled="!currentVariantId">用当前条件覆盖方案</el-dropdown-item>
            <el-dropdown-item command="default" :disabled="!currentVariantId">设为默认方案</el-dropdown-item>
            <el-dropdown-item command="delete" :disabled="!currentVariantId" divided>删除当前方案</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-input v-if="!cfg.readOnly" v-model="searchForm.keyword" placeholder="搜索" clearable style="width: 240px" @keyup.enter="load" />
      <el-button v-if="!cfg.readOnly" type="primary" @click="load">查询</el-button>
      <el-button v-if="!cfg.readOnly" @click="resetSearch">重置</el-button>
      <el-button v-if="canWrite('create')" type="success" @click="openCreate">新增</el-button>
      <el-button type="primary" plain @click="load">刷新</el-button>
      <span v-if="cfg.hint" style="color: #909399; font-size: 12px; margin-left: auto">{{ cfg.hint }}</span>
    </div>
    <el-alert v-if="props.configKey === 'sys-config'" type="info" :closable="false" show-icon style="margin-bottom: 8px"
              title="带「平台下发·只读」徽标的 wf.*／approve.* 是工作流语义开关，只能由平台管理员设置（工作流参数与组织无关，普通管理员改了不生效）；需要变更请联系平台运维。" />

    <!-- Table -->
    <SkeletonList v-if="loading" :rows="8" :cols="5" />
    <el-table :data="rows" size="small" border stripe v-else @selection-change="onSelChange"
      :empty-text="denied ? '无权限查看：当前账号缺少该数据的读权限，请联系管理员开通' : '暂无数据'">
      <el-table-column v-if="canWrite('update') || canWrite('delete')" type="selection" width="45" />
      <el-table-column v-for="col in cfg.columns" :key="col.prop" :prop="col.prop" :label="col.label" :width="col.width" :min-width="col.minWidth || 120" :align="col.align || 'left'" :sortable="col.sortable" show-overflow-tooltip>
        <!-- formatter / optionLabel 的判断须在 #default 插槽作用域内求值，不得并列第二个 v-else-if 模板 -->
        <template #default="{ row }">
          <template v-if="col.formatter">
            <span v-if="col.formatter === 'money'" style="font-family: monospace">{{ fmt(row[col.prop]) }}</span>
            <el-tag v-else-if="col.formatter === 'status'" :type="row[col.prop] ? 'success' : 'info'" size="small">{{ row[col.prop] ? '启用' : '停用' }}</el-tag>
            <el-tag v-else-if="col.formatter === 'enable'" :type="(row.enabled ?? ['NORMAL', 'ACTIVE', 'ENABLED'].includes(row.status)) ? 'success' : 'danger'" size="small">{{ (row.enabled ?? ['NORMAL', 'ACTIVE', 'ENABLED'].includes(row.status)) ? '启用' : '停用' }}</el-tag>
            <span v-else :title="col.tooltip ? col.formatter(row[col.prop], row) : null">{{ col.formatter(row[col.prop], row) }}</span>
          </template>
          <template v-else-if="optionLabel(col, row) != null">{{ optionLabel(col, row) }}</template>
          <!-- 链尾这一支是「有行有值」的唯一保证——无 formatter 且无 select 名称表的普通文本列必须落原值，缺它就是整表空白 -->
          <span v-else>{{ row[col.prop] }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="canWrite('update') || canWrite('delete')" label="操作" :width="props.configKey === 'sys-number' ? 240 : 180" fixed="right">
        <template #default="{ row }">
          <!-- 平台属主参数（wf./approve.）只有平台 administrator 可写：后端 ConfigService.assertPlatformOwned
               会 403，前端必须先说破，不能让用户点了才吃错。 -->
          <el-tooltip v-if="isPlatformOwnedRow(row)" :content="PLATFORM_OWNED_TIP" placement="top">
            <el-tag type="info" size="small" effect="plain" style="margin-right: 6px">平台下发·只读</el-tag>
          </el-tooltip>
          <el-button v-if="canWrite('update')" link size="small" type="primary"
                     :disabled="isPlatformOwnedRow(row)" :title="isPlatformOwnedRow(row) ? PLATFORM_OWNED_TIP : null"
                     @click="openEdit(row)">编辑</el-button>
          <el-button v-if="cfg.versions && canWrite('update')" link size="small" type="warning" @click="openVersions(row)">历史版本</el-button>
          <el-button v-if="props.configKey === 'sys-number' && canWrite('update')" link size="small" type="primary" @click="openSegEditor(row)">段定义</el-button>
          <el-button v-if="cfg.api.enable && canWrite('enable')" link size="small" :type="(row.enabled ?? ['NORMAL', 'ACTIVE', 'ENABLED'].includes(row.status)) ? 'warning' : 'success'" @click="toggleEnable(row)">{{ (row.enabled ?? ['NORMAL', 'ACTIVE', 'ENABLED'].includes(row.status)) ? '停用' : '启用' }}</el-button>
          <el-button v-if="canWrite('delete')" link size="small" type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination v-if="total > pageSize" class="pager" background layout="total, prev, pager, next" :total="total" :page-size="pageSize" :current-page="pageNum" @current-change="(p) => { pageNum = p; load() }" />

    <!-- Create/Edit Dialog -->
    <el-dialog v-model="dlg" :title="editing.id ? '编辑' + cfg.title : '新增' + cfg.title" width="560px">
      <el-form ref="cfgFormRef" :model="editing" :rules="configRules" label-width="120px" size="small">
        <el-form-item v-for="f in cfg.formFields" :key="f.prop" :label="f.label" :prop="f.prop">
          <el-input v-if="f.type === 'text' || !f.type" v-model="editing[f.prop]" :placeholder="f.placeholder || ''" />
          <el-input-number v-else-if="f.type === 'number'" v-model="editing[f.prop]" :min="0" :precision="f.precision ?? 2" style="width: 100%" />
          <el-input v-else-if="f.type === 'textarea'" v-model="editing[f.prop]" type="textarea" :rows="f.rows || 2" />
          <el-date-picker v-else-if="f.type === 'date'" v-model="editing[f.prop]" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          <el-select v-else-if="f.type === 'select'" v-model="editing[f.prop]" filterable clearable :allow-create="!!f.allowCreate" :default-first-option="!!f.allowCreate" style="width: 100%">
            <el-option v-for="o in (f.options || dynOptions[f.optionsSource] || [])" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <el-switch v-else-if="f.type === 'switch'" v-model="editing[f.prop]" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 表单配置历史版本：每次保存即发布并留存快照；回滚＝以旧版内容重新发布（生成新版本），不另设生效机制 -->
    <el-dialog v-model="verDlg" :title="'历史版本 - ' + (verRow?.formName || '')" width="760px" append-to-body>
      <el-table :data="verRows" v-loading="verLoading" size="small" border stripe empty-text="暂无发布历史">
        <el-table-column label="版本" width="70" align="center">
          <template #default="{ row }">V{{ row.version }}</template>
        </el-table-column>
        <el-table-column prop="publishTime" label="发布时间" width="160" />
        <el-table-column prop="operator" label="发布人" width="120" />
        <el-table-column label="操作" min-width="140" align="center">
          <template #default="{ row }">
            <el-button link size="small" type="primary" @click="viewVersion(row)">查看</el-button>
            <el-button link size="small" type="warning" @click="rollbackVersion(row)">回滚</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="variant-tip" style="margin: 8px 0 0">回滚＝以该版本内容重新发布（生成新版本），当前生效内容将被覆盖。</div>
      <template #footer>
        <el-button @click="verDlg = false">关闭</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="verViewDlg" title="版本配置内容" width="640px" append-to-body>
      <pre class="ver-json">{{ verViewText }}</pre>
      <template #footer>
        <el-button @click="verViewDlg = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 编号规则段定义（多段引擎，仅 sys-number 页）：有段按段拼装取号，清空全部段回退单段逻辑 -->
    <el-dialog v-model="segDlg" :title="'段定义 - ' + (segRule.ruleName || segRule.ruleCode || '')" width="760px">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 8px"
        title="配置段定义后按段顺序拼装编号（固定值/公司码/日期/序号）；公司码自动取当前登录公司的主数据编码；流水重置周期以序号段为准。清空全部段则回退「前缀+日期+流水」单段逻辑，存量取号不受影响。" />
      <el-table :data="segRows" size="small" border empty-text="暂无段定义（当前走单段逻辑），可点下方「添加段」">
        <el-table-column label="顺序" width="60" align="center">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column label="段类型" width="130">
          <template #default="{ row }">
            <el-select v-model="row.segType" size="small" style="width: 100%">
              <el-option label="固定值" value="FIXED" />
              <el-option label="公司码" value="COMPANY" />
              <el-option label="日期" value="DATE" />
              <el-option label="序号" value="SEQ" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="段值 / 日期格式" min-width="180">
          <template #default="{ row }">
            <el-input v-if="row.segType === 'FIXED'" v-model="row.segValue" size="small" placeholder="固定字面值，如 BX" />
            <el-input v-else-if="row.segType === 'DATE'" v-model="row.segValue" size="small" placeholder="日期格式，如 yyyyMM（空＝yyyyMMdd）" />
            <span v-else style="color: #909399; font-size: 12px">{{ row.segType === 'COMPANY' ? '自动取当前公司编码' : '自动递增流水号' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="序号位数" width="110" align="center">
          <template #default="{ row }">
            <el-input-number v-if="row.segType === 'SEQ'" v-model="row.seqLength" :min="1" :max="10" :precision="0" size="small" style="width: 90px" />
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="重置周期" width="110">
          <template #default="{ row }">
            <el-select v-if="row.segType === 'SEQ'" v-model="row.resetCycle" size="small" style="width: 100%">
              <el-option label="不重置" value="NONE" />
              <el-option label="按日" value="DAY" />
              <el-option label="按月" value="MONTH" />
              <el-option label="按年" value="YEAR" />
            </el-select>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" align="center">
          <template #default="{ $index }">
            <el-button link size="small" :disabled="$index === 0" @click="moveSeg($index, -1)">上移</el-button>
            <el-button link size="small" :disabled="$index === segRows.length - 1" @click="moveSeg($index, 1)">下移</el-button>
            <el-button link size="small" type="danger" @click="segRows.splice($index, 1)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-button size="small" style="margin-top: 8px" @click="addSeg">添加段</el-button>
      <template #footer>
        <el-button @click="segDlg = false">取消</el-button>
        <el-button type="primary" :loading="segSaving" @click="saveSegEditor">保存</el-button>
      </template>
    </el-dialog>

    <!-- 另存/覆盖 查询方案 -->
    <el-dialog v-model="saveDialogVisible" :title="saveDialogUpdate ? '更新查询方案' : '另存为查询方案'" width="420px">
      <el-form ref="variantFormRef" :model="saveDialogForm" :rules="variantRules" label-width="90px" size="small">
        <el-form-item label="方案名称" prop="variantName">
          <el-input v-model="saveDialogForm.variantName" maxlength="50" show-word-limit placeholder="如：只看冻结中的供应商" @keyup.enter="submitVariant" />
        </el-form-item>
      </el-form>
      <div class="variant-tip">保存的是当前页面的搜索条件，仅自己可见；设默认后每次进入本页自动套用。</div>
      <template #footer>
        <el-button @click="saveDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitVariant">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, nextTick, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { masterApi, masterCfgApi, dictApi, configApi, notifyTemplateApi, complianceApi, expensePolicyApi, numberApi, noticeApi, messageApi, fileApi, supplierApi, jobApi, flowApi, auditApi, orgApi } from '../../api'
import SkeletonList from '../../components/SkeletonList.vue'
import { BillStatus, STATUS_LABEL, STATUS_TYPE, statusLabel, statusType } from '@/constants/billStatus.js'
import { auditActionLabel, docTypeLabel, billTypeLabel, msgTypeLabel, payeeTypeLabel, ruleCategoryLabel, taxTypeLabel, serviceCategoryLabel, fileStorageZoneLabel, finInstTypeLabel, expenseTypeLabel } from '@/constants/enums.js'
import { commonRules } from '../../composables/useFormRules'
import { validateForms } from '../../composables/useSubmitGuard'
import { useQueryVariant } from '../../composables/useQueryVariant'
import { maskAccount } from '@/utils/mask'
import { hasPerm } from '@/utils/perm'
import { useI18n } from 'vue-i18n'
const { t } = useI18n()

const props = defineProps({
  configKey: { type: String, required: true },
})

// CONFIG REGISTRY
// 列声明的 formatter 在 REGISTRY 构造时就要取到值，所以这几枚格式化器必须写在注册表之前。
/** op_job_heartbeat.last_result 只有 SUCCESS/FAIL/RUNNING 三枚码（实体注释＋写入侧 markRunning/markSuccess/markFail），名称表外的大写原码兜底，不猜标签 */
const JOB_RESULT_LABEL = { SUCCESS: '成功', FAIL: '失败', RUNNING: '执行中' }
const jobResultLabel = (v) => (v == null || v === '' ? '' : JOB_RESULT_LABEL[String(v)] || String(v).toUpperCase())
/** md_city.city_level 取值域：A 一类 / B 二类 / C 三类 / SPECIAL 特殊城市（列注释与 ExpenseBillService.toStdCityLevel 同源） */
const CITY_LEVEL_LABEL = { A: '一类（A）', B: '二类（B）', C: '三类（C）', SPECIAL: '特殊城市' }
/** last_error 屏上只留摘要——先剥 SQL 语句主体（库里存的是 JDBC/MyBatis 原始报错，整段 SQL 正文不落 UI），再截首 200 字；全文不内联展开、不做「查看全文」 */
const MAX_CELL_ERR_LEN = 200
/** 剥 SQL 语句正文：SQL [ ... ]（含被库侧 1000 字上限截断而未闭合的尾巴）与 ### SQL: 行整行替换为占位文案 */
const stripSqlBodies = (s) => s
  .replace(/SQL\s*\[[\s\S]*?\]/g, '（技术详情已省略）')
  .replace(/SQL\s*\[[\s\S]*$/g, '（技术详情已省略）')
  .replace(/###\s*SQL:[^\n]*/g, '（技术详情已省略）')
const errSummary = (v) => {
  const t = stripSqlBodies(v == null ? '' : String(v))
  return t.length > MAX_CELL_ERR_LEN ? t.slice(0, MAX_CELL_ERR_LEN) + '…' : t
}
/** 只有上次运行 FAIL 才把错误摘要落「最近错误」列；SUCCESS/RUNNING 行的历史残值不外显（写入侧 markSuccess 已清 last_error，此处兜住历史旧行） */
const lastErrCell = (v, row) => (row != null && String(row.lastResult || '').toUpperCase() === 'FAIL' ? errSummary(v) : '')
// 记账配置行只存 item_id + item_name（md_gl_config 无编码列）；费用项在主数据里被停用或清空名称时，
// 列表按 item_id 反查编码兜底，避免费用类型列整格空白。只做展示，不回写 md_gl_config。
const itemMeta = {}
let itemMetaPromise = null
function loadItemMeta() {
  if (!itemMetaPromise) {
    itemMetaPromise = masterApi.item.page({ pageNum: 1, pageSize: 500 })
      .then((d) => {
        for (const x of d?.list || []) itemMeta[x.id] = { code: x.itemCode, status: x.status }
        return itemMeta
      })
      .catch(() => { itemMetaPromise = null; return itemMeta })
  }
  return itemMetaPromise
}
const glItemLabel = (v, row) => {
  const meta = row ? itemMeta[row.itemId] : null
  const base = String(v ?? '').trim() || String(meta?.code ?? '').trim()
  if (!base) return '—'
  return meta?.status === 'DISABLED' ? `${base}（已停用）` : base
}
const REGISTRY = {
  // masterApi CRUD pages
  currency: { title: '币种', api: masterApi.currency, columns: [{ prop: 'currencyCode', label: '币种编码', width: 120 }, { prop: 'currencyName', label: '币种名称', minWidth: 140 }, { prop: 'symbol', label: '符号', width: 80 }, { prop: 'decimalDigit', label: '精度', width: 80, align: 'center' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'currencyCode', label: '币种编码', required: true }, { prop: 'currencyName', label: '币种名称', required: true }, { prop: 'symbol', label: t('master.masterConfig.Symbol') }, { prop: 'decimalDigit', label: '精度', type: 'number', precision: 0 }] },
  project: { title: '项目', api: masterApi.project, columns: [{ prop: 'projectCode', label: '项目编码', width: 120 }, { prop: 'projectName', label: '项目名称', minWidth: 160 }, { prop: 'projectType', label: '类型', width: 100 }, { prop: 'beginDate', label: '开始日期', width: 120 }, { prop: 'endDate', label: '结束日期', width: 120 }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'projectCode', label: '项目编码', required: true }, { prop: 'projectName', label: '项目名称', required: true }, { prop: 'projectType', label: t('finance.fxReval.Type') }, { prop: 'beginDate', label: '开始日期', type: 'date' }, { prop: 'endDate', label: '结束日期', type: 'date' }] },
  // 账号/卡号列一律 maskAccount（首尾各留 4 位），接口原值不动。
  bank: { title: '银行账户', api: masterApi.bank, columns: [{ prop: 'accountCode', label: '账号', width: 180, formatter: maskAccount }, { prop: 'accountName', label: '账户名称', minWidth: 140 }, { prop: 'bankName', label: '开户行', minWidth: 140 }, { prop: 'currencyCode', label: '币种', width: 80 }, { prop: 'balance', label: '余额', width: 120, align: 'right', formatter: 'money' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'accountCode', label: '账号', required: true }, { prop: 'accountName', label: '账户名称', required: true }, { prop: 'bankName', label: t('master.bankAccount.Bank2') }, { prop: 'bankBranch', label: t('master.bankAccount.Branch') }, { prop: 'currencyCode', label: t('bill.billDetailPanel.Currency') }, { prop: 'balance', label: '余额', type: 'number' }] },
  'expense-item': { title: '费用类型', api: masterApi.item, columns: [{ prop: 'itemCode', label: '编码', width: 120 }, { prop: 'itemName', label: '名称', minWidth: 160 }, { prop: 'billType', label: '分类', width: 100, formatter: (v) => docTypeLabel(v) }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'itemCode', label: '编码', required: true }, { prop: 'itemName', label: '名称', required: true }, { prop: 'billType', label: t('master.masterConfig.Category') }, { prop: 'subjectId', label: '对应会计科目', type: 'select', optionsSource: 'subject-leaf', placeholder: '制证借方科目，仅列启用末级科目' }] },
  // 城市等级列的取值域是字母档（md_city.city_level 注释 A一类/B二类/C三类/SPECIAL特殊城市，默认 C），
  // 不是 1/2/3：写数字会让 ExpenseBillService.toStdCityLevel 落 default→null，差旅标准匹配直接失效。
  city: { title: '城市等级', api: masterApi.city, columns: [{ prop: 'cityCode', label: '城市编码', width: 120 }, { prop: 'cityName', label: '城市名称', minWidth: 140 }, { prop: 'cityLevel', label: '等级', width: 100, align: 'center', formatter: (v) => CITY_LEVEL_LABEL[v] || v || '-' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'cityCode', label: '城市编码', required: true }, { prop: 'cityName', label: '城市名称', required: true }, { prop: 'cityLevel', label: '等级', type: 'select', options: [{ label: '一类（A）', value: 'A' }, { label: '二类（B）', value: 'B' }, { label: '三类（C）', value: 'C' }, { label: '特殊城市', value: 'SPECIAL' }] }] },
  // 后端真实码：查询/新增/改 md:taxrate:*，删除 md:tax:delete（TaxRateController）；菜单载体上 md:tax:list 已软删，不得再用
  'tax-rate': { title: '税码税率', perms: { create: 'md:taxrate:create', update: 'md:taxrate:update', delete: 'md:tax:delete', enable: 'md:taxrate:update' }, api: masterApi.tax, columns: [{ prop: 'rateCode', label: '税码', width: 100 }, { prop: 'rateName', label: '税名', minWidth: 140 }, { prop: 'rateValue', label: '税率', width: 100, align: 'right', formatter: (v) => (Number(v) * 100).toFixed(2) + '%' }, { prop: 'taxType', label: '类型', width: 100, formatter: (v) => taxTypeLabel(v) }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'rateCode', label: '税码', required: true }, { prop: 'rateName', label: '税名', required: true }, { prop: 'rateValue', label: '税率', type: 'number', precision: 4 }, { prop: 'taxType', label: t('finance.fxReval.Type') }] },
  'expense-standard': { title: '报销标准', api: masterApi.std, columns: [{ prop: 'stdName', label: '标准名称', minWidth: 140 }, { prop: 'stdType', label: '类型', width: 100 }, { prop: 'amount', label: '标准金额', width: 120, align: 'right', formatter: 'money' }, { prop: 'cityLevel', label: '城市等级', width: 100 }], formFields: [{ prop: 'stdCode', label: '标准编码', required: true }, { prop: 'stdName', label: '标准名称', required: true }, { prop: 'stdType', label: t('finance.fxReval.Type') }, { prop: 'amount', label: '标准金额', type: 'number' }, { prop: 'cityLevel', label: '城市等级', type: 'number', precision: 0 }] },
  payee: { title: '收款方', api: masterApi.payee, columns: [{ prop: 'payeeType', label: '类型', width: 120, formatter: (v) => payeeTypeLabel(v) }, { prop: 'payeeName', label: '名称', minWidth: 160 }, { prop: 'bankName', label: '开户行', minWidth: 140 }, { prop: 'bankAccount', label: '账号', width: 180, formatter: maskAccount }, { prop: 'bankCode', label: '联行号', width: 130 }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'payeeType', label: '类型', required: true }, { prop: 'payeeName', label: '名称', required: true }, { prop: 'bankName', label: t('master.bankAccount.Bank2'), type: 'select', optionsSource: 'bank-inst', allowCreate: true, placeholder: '选金融机构自动带出联行号，也可手输' }, { prop: 'bankAccount', label: t('login.main.Account') }, { prop: 'bankCode', label: '联行号', placeholder: '选填，12 位数字；选银行自动带出', rules: commonRules.bankCode() }] },
  'exchange-rate': { title: '汇率', api: masterApi.rate, columns: [{ prop: 'fromCurrency', label: '源币种', width: 100 }, { prop: 'toCurrency', label: '目标币种', width: 100 }, { prop: 'rate', label: '汇率', width: 120, align: 'right', formatter: 'money' }, { prop: 'effectDate', label: '日期', width: 120 }], formFields: [{ prop: 'fromCurrency', label: '源币种', required: true }, { prop: 'toCurrency', label: '目标币种', required: true }, { prop: 'rate', label: '汇率', type: 'number', precision: 6, required: true }, { prop: 'effectDate', label: '日期', type: 'date' }] },
  // masterCfgApi pages
  form: { title: '表单配置', api: masterCfgApi.form, versions: true, columns: [{ prop: 'formCode', label: '表单编码', width: 120 }, { prop: 'formName', label: '表单名称', minWidth: 160 }, { prop: 'billType', label: '单据类型', width: 100, formatter: (v) => billTypeLabel(v) }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'formCode', label: '表单编码', required: true }, { prop: 'formName', label: '表单名称', required: true }, { prop: 'billType', label: t('audit.main.Document2') }, { prop: 'configJson', label: '配置JSON', type: 'textarea', rows: 6, placeholder: '字段/布局/规则配置；保存即发布并留存版本快照' }] },
  loanLimit: { title: '借款额度', api: masterCfgApi.loanLimit, columns: [{ prop: 'userName', label: '员工', width: 120 }, { prop: 'loanType', label: '借款类型', width: 100 }, { prop: 'limitAmount', label: '额度', width: 120, align: 'right', formatter: 'money' }, { prop: 'exceptionFlag', label: '例外人员', width: 90, align: 'center', formatter: (v) => (v === 1 ? '例外' : '—') }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'userName', label: '员工', required: true }, { prop: 'loanType', label: t('master.masterConfig.Loan') }, { prop: 'limitAmount', label: '额度', type: 'number', required: true }, { prop: 'exceptionFlag', label: '例外人员', type: 'select', options: [{ label: '否（受额度拦截）', value: 0 }, { label: '是（超限放行留痕）', value: 1 }] }] },
  loanInitial: { title: '初始借款余额', api: masterCfgApi.loanInitial, columns: [{ prop: 'userName', label: '员工', minWidth: 120 }, { prop: 'balance', label: '初始余额', width: 120, align: 'right', formatter: 'money' }, { prop: 'importDate', label: '日期', width: 120 }], formFields: [{ prop: 'userName', label: '员工', required: true }, { prop: 'balance', label: '初始余额', type: 'number', required: true }, { prop: 'importDate', label: '日期', type: 'date' }] },
  orgType: { title: '组织类型', api: masterCfgApi.orgType, columns: [{ prop: 'typeCode', label: '编码', width: 120 }, { prop: 'typeName', label: '名称', minWidth: 160 }, { prop: 'remark', label: '说明', minWidth: 200 }], formFields: [{ prop: 'typeCode', label: '编码', required: true }, { prop: 'typeName', label: '名称', required: true }, { prop: 'remark', label: '说明', type: 'textarea' }] },
  cashFlow: { title: '现金流量码', api: masterCfgApi.cashFlow, columns: [{ prop: 'cashCode', label: '编码', width: 120 }, { prop: 'cashName', label: '名称', minWidth: 160 }, { prop: 'direction', label: '方向', width: 80, align: 'center' }], formFields: [{ prop: 'cashCode', label: '编码', required: true }, { prop: 'cashName', label: '名称', required: true }, { prop: 'direction', label: '方向', type: 'select', options: [{ label: '流入', value: 'IN' }, { label: '流出', value: 'OUT' }] }] },
  itemCashMap: { title: '费用类型-现金流量码映射', api: masterCfgApi.itemCashMap, columns: [{ prop: 'itemId', label: '费用ID', width: 120 }, { prop: 'itemName', label: '费用名称', minWidth: 140 }, { prop: 'cashCode', label: '现金流编码', width: 120 }, { prop: 'cashName', label: '现金流名称', minWidth: 140 }], formFields: [{ prop: 'itemId', label: '费用ID', required: true, type: 'select', optionsSource: 'expense-item' }, { prop: 'itemName', label: t('master.masterConfig.Expense') }, { prop: 'cashCode', label: '现金流编码', required: true }, { prop: 'cashName', label: t('master.masterConfig.Cash') }] },
  costCenterMap: { title: '成本中心-预算组织映射', api: masterCfgApi.costCenterMap, columns: [{ prop: 'costCenterId', label: '成本中心ID', width: 120 }, { prop: 'costCenterName', label: '成本中心名称', minWidth: 140 }, { prop: 'budgetOrgId', label: '预算组织ID', width: 120 }, { prop: 'budgetOrgName', label: '预算组织名称', minWidth: 140 }], formFields: [{ prop: 'costCenterId', label: '成本中心ID', required: true }, { prop: 'costCenterName', label: t('master.masterConfig.Cost') }, { prop: 'budgetOrgId', label: '预算组织ID', required: true }, { prop: 'budgetOrgName', label: t('master.masterConfig.Budget') }] },
  vehicle: { title: '交通工具', api: masterCfgApi.vehicle, columns: [{ prop: 'vehicleCode', label: '编码', width: 120 }, { prop: 'vehicleName', label: '名称', minWidth: 140 }, { prop: 'seatClass', label: '舱位', width: 100 }, { prop: 'levelRange', label: '等级范围', width: 100 }], formFields: [{ prop: 'vehicleCode', label: '编码', required: true }, { prop: 'vehicleName', label: '名称', required: true }, { prop: 'seatClass', label: t('master.masterConfig.Position') }, { prop: 'levelRange', label: t('master.masterConfig.Level') }] },
  'bank-inst': { title: '金融机构', api: masterCfgApi.bank, columns: [{ prop: 'bankCode', label: '编码', width: 120 }, { prop: 'bankName', label: '名称', minWidth: 160 }, { prop: 'bankType', label: '类型', width: 100, formatter: (v) => finInstTypeLabel(v) }, { prop: 'cnapsCode', label: '联行号', width: 130 }, { prop: 'financeInstCode', label: '金融机构编码', width: 140 }, { prop: 'province', label: '省份', width: 90 }, { prop: 'city', label: '城市', width: 90 }, { prop: 'bankCategory', label: '类别', width: 130 }], formFields: [{ prop: 'bankCode', label: '编码', required: true }, { prop: 'bankName', label: '名称', required: true }, { prop: 'bankType', label: t('finance.fxReval.Type') }, { prop: 'cnapsCode', label: '联行号', placeholder: '选填，12 位数字', rules: commonRules.bankCode() }, { prop: 'financeInstCode', label: '金融机构编码' }, { prop: 'province', label: '省份' }, { prop: 'city', label: '城市' }, { prop: 'bankCategory', label: '类别', placeholder: '如 国有商业银行/股份制商业银行/城商行/农商行' }] },
  employeeLevel: { title: '员工等级', api: masterCfgApi.employeeLevel, columns: [{ prop: 'levelCode', label: '编码', width: 120 }, { prop: 'levelName', label: '名称', minWidth: 140 }, { prop: 'sort', label: '排序', width: 80, align: 'center' }], formFields: [{ prop: 'levelCode', label: '编码', required: true }, { prop: 'levelName', label: '名称', required: true }, { prop: 'sort', label: '排序', type: 'number', precision: 0 }] },
  // 本页原先把「借方科目/贷方科目」绑在 debit/credit_subject_code 上，而这两列全空
  // 本域根本没有写入位置，故主列恒空。真值在 subject_code/subject_name + direction——md_gl_config 是
  // 「一行一侧」的模型（DEBIT／CREDIT 各占一行，subject_code 零空），查询侧 VoucherService:330-356 也正好
  // 按 direction 从规则池挑行后读 getSubjectCode()/getSubjectName()。列表与表单一律改绑承载列；
  // debit/credit_subject_id 两列是引擎取科目 ID 的入口（279/425 非空），原样保留可编辑。
  // subject_name 存的是接口侧规则原文，与 aux_rule（辅助核算规则）同源重复，列表只留 auxRule 这一枚承载规则的列，subject_name 退到表单里可编辑。
  glConfig: { title: '记账配置', api: masterCfgApi.glConfig, columns: [{ prop: 'itemName', label: '费用类型', width: 140, formatter: glItemLabel }, { prop: 'direction', label: '方向', width: 76, align: 'center', formatter: (v) => (v === 'DEBIT' ? '借' : v === 'CREDIT' ? '贷' : (v || '')) }, { prop: 'subjectCode', label: '科目编码', width: 130 }, { prop: 'auxRule', label: '辅助核算规则', minWidth: 140 }], formFields: [{ prop: 'itemId', label: '费用类型ID', required: true }, { prop: 'itemName', label: t('master.masterConfig.Expense2') }, { prop: 'direction', label: '借贷方向', type: 'select', options: [{ label: '借', value: 'DEBIT' }, { label: '贷', value: 'CREDIT' }] }, { prop: 'subjectCode', label: t('master.masterConfig.Account') }, { prop: 'subjectName', label: t('master.masterConfig.Account2') }, { prop: 'debitSubjectId', label: t('master.masterConfig.Debit') }, { prop: 'creditSubjectId', label: t('master.masterConfig.Credit') }, { prop: 'auxRule', label: t('master.masterConfig.Auxiliary') }] },
  incomeExpense: { title: '收支设置', api: masterCfgApi.incomeExpense, columns: [{ prop: 'ieCode', label: '编码', width: 120 }, { prop: 'ieName', label: '名称', minWidth: 140 }, { prop: 'ieType', label: '收支类型', width: 100 }], formFields: [{ prop: 'ieCode', label: '编码', required: true }, { prop: 'ieName', label: '名称', required: true }, { prop: 'ieType', label: '收支类型', type: 'select', options: [{ label: '收入', value: 'IN' }, { label: '支出', value: 'OUT' }] }] },
  loanPayType: { title: '借款付款类型', api: masterCfgApi.loanPayType, columns: [{ prop: 'typeCode', label: '编码', width: 120 }, { prop: 'typeName', label: '名称', minWidth: 140 }, { prop: 'remark', label: '说明', minWidth: 200 }], formFields: [{ prop: 'typeCode', label: '编码', required: true }, { prop: 'typeName', label: '名称', required: true }, { prop: 'remark', label: '说明', type: 'textarea' }] },
  contractType: { title: '合同类型', api: masterCfgApi.contractType, columns: [{ prop: 'typeCode', label: '编码', width: 120 }, { prop: 'typeName', label: '名称', minWidth: 160 }, { prop: 'remark', label: '说明', minWidth: 200 }], formFields: [{ prop: 'typeCode', label: '编码', required: true }, { prop: 'typeName', label: '名称', required: true }, { prop: 'remark', label: '说明', type: 'textarea' }] },
  cip: { title: '在建工程', api: masterCfgApi.cip, columns: [{ prop: 'cipCode', label: '在建工程编码', width: 140 }, { prop: 'cipName', label: '在建工程名称', minWidth: 220 }, { prop: 'companyName', label: '公司', width: 140, align: 'center' }, { prop: 'remark', label: '备注', minWidth: 200 }, { prop: 'status', label: '状态', width: 100, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'cipCode', label: '在建工程编码', required: true }, { prop: 'cipName', label: '在建工程名称', required: true }, { prop: 'companyName', label: t('master.masterConfig.Owning') }, { prop: 'remark', label: '备注', type: 'textarea' }, { prop: 'status', label: '启用', type: 'switch' }] },
  budgetType: { title: '预算类型', api: masterCfgApi.budgetType, columns: [{ prop: 'typeName', label: '名称', minWidth: 200 }, { prop: 'hasProject', label: '包含项目', width: 110, align: 'center', formatter: (v) => v === 'Y' ? '是' : '否' }, { prop: 'remark', label: '备注', minWidth: 200 }, { prop: 'status', label: '状态', width: 100, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'typeName', label: '名称', required: true }, { prop: 'hasProject', label: '包含项目', type: 'select', options: [{ label: '是', value: 'Y' }, { label: '否', value: 'N' }] }, { prop: 'remark', label: '备注', type: 'textarea' }, { prop: 'status', label: '启用', type: 'switch' }] },
  // OPT-19 资金计划项目：服务资金计划明细行的收付归类（区别于报表口径的现金流量码）；status 是字符串码，用 select 不用 switch
  fundProject: { title: '资金计划项目', perms: { create: 'md:fundproject:create', update: 'md:fundproject:update', delete: 'md:fundproject:delete' }, api: masterCfgApi.fundProject, columns: [{ prop: 'projectCode', label: '项目编码', width: 120 }, { prop: 'projectName', label: '项目名称', minWidth: 160 }, { prop: 'direction', label: '收付方向', width: 90, align: 'center' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }, { prop: 'remark', label: '备注', minWidth: 160 }], formFields: [{ prop: 'projectCode', label: '项目编码', required: true }, { prop: 'projectName', label: '项目名称', required: true }, { prop: 'direction', label: '收付方向', required: true, type: 'select', options: [{ label: '收（流入）', value: 'IN' }, { label: '付（流出）', value: 'OUT' }] }, { prop: 'status', label: '状态', type: 'select', options: [{ label: '启用', value: 'NORMAL' }, { label: '停用', value: 'DISABLED' }] }, { prop: 'remark', label: '备注', type: 'textarea' }] },
  fundProjectMap: { title: '公司业务类型-资金项目映射', perms: { create: 'md:fundprojectmap:create', update: 'md:fundprojectmap:update', delete: 'md:fundprojectmap:delete' }, api: masterCfgApi.fundProjectMap, columns: [{ prop: 'companyName', label: '公司', minWidth: 150 }, { prop: 'bizType', label: '业务类型', width: 110 }, { prop: 'fundProjectName', label: '资金计划项目', minWidth: 150 }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }, { prop: 'remark', label: '备注', minWidth: 140 }], formFields: [{ prop: 'companyId', label: '公司', required: true, type: 'select', optionsSource: 'company' }, { prop: 'companyName', label: '公司名称' }, { prop: 'bizType', label: '业务类型', required: true, type: 'select', options: [{ label: '费用报销', value: 'EXPENSE' }, { label: '采购付款', value: 'PURCHASE' }, { label: '借款', value: 'LOAN' }, { label: '还款', value: 'REPAY' }, { label: '合同付款', value: 'CONTRACT' }, { label: '其他', value: 'OTHER' }] }, { prop: 'fundProjectId', label: '资金计划项目', required: true, type: 'select', optionsSource: 'fund-project' }, { prop: 'fundProjectName', label: '项目名称' }, { prop: 'status', label: '状态', type: 'select', options: [{ label: '启用', value: 'NORMAL' }, { label: '停用', value: 'DISABLED' }] }, { prop: 'remark', label: '备注', type: 'textarea' }] },
  // system pages
  dict: { title: '字典管理', perms: { create: 'system:dict:create', update: 'system:dict:update', delete: 'system:dict:delete' }, api: { page: (p) => dictApi.typePage(p), create: (b) => dictApi.typeCreate(b), update: (b) => dictApi.typeUpdate(b), delete: (id) => dictApi.typeDelete(id) }, columns: [{ prop: 'dictType', label: '字典类型', width: 140 }, { prop: 'dictName', label: '字典名称', minWidth: 160 }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'dictType', label: '字典类型', required: true }, { prop: 'dictName', label: '字典名称', required: true }] },
  'sys-config': { title: '全局参数', perms: { create: 'system:config:create', update: 'system:config:update' }, api: configApi, columns: [{ prop: 'configKey', label: '参数键', width: 180 }, { prop: 'configValue', label: '参数值', minWidth: 200 }, { prop: 'configName', label: '参数名称', minWidth: 200 }], formFields: [{ prop: 'configKey', label: '参数键', required: true }, { prop: 'configValue', label: '参数值', required: false }, { prop: 'configName', label: '参数名称', type: 'textarea' }] },
  // 消息模板：触发点由代码常量（NotifyTriggers）定义，编码建后不可改，故不提供删除，关闭走行内「停用」。
  // 表单刻意不放「启用」项：开关由行内按钮负责，避免 el-switch 把布尔回传给 Integer 列。
  'notify-template': { title: '消息模板', hint: '触发点编码与代码常量一一对应，建后不可改；关闭请用「停用」', perms: { create: 'system:config:update', update: 'system:config:update', enable: 'system:config:update' }, api: notifyTemplateApi, columns: [{ prop: 'triggerCode', label: '触发点编码', width: 200 }, { prop: 'triggerName', label: '触发点名称', minWidth: 170 }, { prop: 'msgType', label: '消息类型', width: 110 }, { prop: 'titleTpl', label: '标题模板', minWidth: 260, tooltip: true }, { prop: 'enabled', label: '状态', width: 90, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'triggerCode', label: '触发点编码', required: true, placeholder: '大写字母/数字/下划线，如 EXP_BILL_REJECTED' }, { prop: 'triggerName', label: '触发点名称', required: true }, { prop: 'msgType', label: '消息类型', type: 'select', options: [{ label: '通知', value: 'NOTICE' }, { label: '审批', value: 'APPROVAL' }, { label: '预警', value: 'ALERT' }] }, { prop: 'titleTpl', label: '标题模板', required: true, placeholder: '支持 ${billNo} 等占位符' }, { prop: 'contentTpl', label: '正文模板', required: true, type: 'textarea', rows: 4 }, { prop: 'linkTpl', label: '跳转链接', placeholder: '站内路径，如 /expense/my?billNo=${billNo}' }, { prop: 'remark', label: '变量说明', type: 'textarea', rows: 2 }] },
  'sys-notice': { title: '公告管理', perms: { create: 'system:notice:create', update: 'system:notice:update', delete: 'system:notice:delete' }, api: { page: (p) => noticeApi.page(p), create: (b) => noticeApi.create(b), update: (b) => noticeApi.update(b), delete: (id) => noticeApi.delete(id) }, columns: [{ prop: 'noticeTitle', label: '标题', minWidth: 200 }, { prop: 'status', label: '状态', width: 100, align: 'center', formatter: (v) => v === 'PUBLISHED' ? '已发布' : (v === 'CLOSED' ? '已关闭' : (v === 'DRAFT' || !v ? '草稿' : v)) }, { prop: 'publishTime', label: '发布时间', width: 160 }], formFields: [{ prop: 'noticeTitle', label: '标题', required: true }, { prop: 'noticeContent', label: '内容', type: 'textarea', rows: 4 }] },
  'sys-message': { title: '消息中心', api: { page: (p) => messageApi.page(p), delete: (id) => messageApi.delete(id) }, readOnly: true, columns: [{ prop: 'title', label: '标题', minWidth: 200 }, { prop: 'content', label: '内容', minWidth: 300 }, { prop: 'msgType', label: '类型', width: 100, formatter: (v) => msgTypeLabel(v) }, { prop: 'createTime', label: '时间', width: 160 }, { prop: 'isRead', label: '状态', width: 80, align: 'center', formatter: (v) => v ? '已读' : '未读' }] },
  'sys-file': { title: '文件管理', api: { page: (p) => fileApi.page(p), delete: (id) => fileApi.delete(id) }, readOnly: true, columns: [{ prop: 'fileName', label: '文件名', minWidth: 200 }, { prop: 'fileSize', label: '大小', width: 100, align: 'right', formatter: (v) => (v / 1024).toFixed(1) + ' KB' }, { prop: 'storageZone', label: '存储区域', width: 100, align: 'center', formatter: (v) => fileStorageZoneLabel(v) }, { prop: 'bizType', label: '业务类型', width: 100, formatter: (v) => docTypeLabel(v) }, { prop: 'createTime', label: '上传时间', width: 160 }] },
  'sys-policy': { title: '费用政策', hint: '标准明细与版本请用「费用标准」专用页维护', api: { page: (p) => expensePolicyApi.page(p), create: (b) => expensePolicyApi.create(b), update: (b) => expensePolicyApi.update(b), delete: (id) => expensePolicyApi.remove(id) }, columns: [{ prop: 'policyCode', label: '政策编码', width: 120 }, { prop: 'policyName', label: '政策名称', minWidth: 160 }, { prop: 'expenseType', label: '费用类型', width: 100, formatter: (v) => expenseTypeLabel(v) }, { prop: 'maxAmount', label: '金额上限', width: 120, align: 'right', formatter: 'money' }, { prop: 'submitDays', label: '提交时限(天)', width: 110, align: 'center' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: (v) => (v === 1 ? '启用' : '停用') }], formFields: [{ prop: 'policyCode', label: '政策编码', required: true }, { prop: 'policyName', label: '政策名称', required: true }, { prop: 'expenseType', label: '费用类型', type: 'select', options: [{ label: '差旅费', value: 'TRAVEL' }, { label: '办公用品', value: 'OFFICE' }, { label: '业务招待', value: 'ENTERTAIN' }, { label: '培训费', value: 'TRAIN' }, { label: '会议费', value: 'MEETING' }, { label: '日常费用', value: 'DAILY' }] }, { prop: 'expenseItemName', label: t('master.masterConfig.Expense3') }, { prop: 'maxAmount', label: '金额上限', type: 'number', required: true }, { prop: 'approveAboveAmount', label: '超额审批阈值', type: 'number' }, { prop: 'submitDays', label: '提交时限(天)', type: 'number', precision: 0 }, { prop: 'priority', label: '优先级', type: 'number', precision: 0 }, { prop: 'needInvoice', label: '需要发票', type: 'select', options: [{ label: '是', value: 1 }, { label: '否', value: 0 }] }, { prop: 'effectiveStart', label: '生效起', type: 'date' }, { prop: 'effectiveEnd', label: '生效止', type: 'date' }, { prop: 'remark', label: '备注', type: 'textarea', rows: 2 }] },
  'sys-number': { title: '编号规则', hint: '改动后对新单据生效；已生成的单据号不变', perms: { create: 'system:number:create', update: 'system:number:update', delete: 'system:number:delete', enable: 'system:number:update' }, api: { page: (p) => numberApi.rulePage(p), create: (b) => numberApi.ruleCreate(b), update: (b) => numberApi.ruleUpdate(b), delete: (id) => numberApi.ruleDelete(id), enable: (id, on) => numberApi.ruleEnable(id, on) }, columns: [{ prop: 'ruleCode', label: '规则编码', width: 130 }, { prop: 'ruleName', label: '规则名称', minWidth: 150 }, { prop: 'prefix', label: '前缀', width: 90 }, { prop: 'dateFormat', label: '日期格式', width: 100, formatter: (v) => v || '不含日期' }, { prop: 'seqLength', label: '序号长度', width: 90, align: 'center' }, { prop: 'resetCycle', label: '重置周期', width: 90, align: 'center', formatter: (v) => ({ NONE: '不重置', DAY: '按日', MONTH: '按月', YEAR: t('master.masterConfig.Year') }[v] || v || '-') }, { prop: 'step', label: '步长', width: 70, align: 'center' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }, { prop: 'remark', label: '备注', minWidth: 140 }], formFields: [{ prop: 'ruleCode', label: '规则编码', required: true }, { prop: 'ruleName', label: '规则名称', required: true }, { prop: 'prefix', label: t('master.masterConfig.Prefix') }, { prop: 'dateFormat', label: '日期格式', placeholder: t('master.masterConfig.E') }, { prop: 'seqLength', label: '序号长度', type: 'number', precision: 0 }, { prop: 'resetCycle', label: '重置周期', type: 'select', options: [{ label: '不重置', value: 'NONE' }, { label: '按日', value: 'DAY' }, { label: '按月', value: 'MONTH' }, { label: '按年', value: 'YEAR' }] }, { prop: 'step', label: '步长', type: 'number', precision: 0 }, { prop: 'status', label: '状态', type: 'select', options: [{ label: '启用', value: 'NORMAL' }, { label: '停用', value: 'DISABLED' }] }, { prop: 'remark', label: '备注', type: 'textarea', rows: 2 }] },
  // supplier
  // 扫描结论：本页列表没有账号列（bankAccount 只出现在表单项，编辑框要回写全号不能打码），所以此处无打码落点；带账号列的是 bank / payee 两行。
  supplier: { title: '供应商', perms: { create: 'md:supplier:create', update: 'md:supplier:update', delete: 'md:supplier:delete' }, api: supplierApi, columns: [{ prop: 'supplierCode', label: '编码', width: 120 }, { prop: 'supplierName', label: '名称', minWidth: 160 }, { prop: 'contactName', label: '联系人', width: 100 }, { prop: 'contactPhone', label: '电话', width: 120 }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'supplierCode', label: '编码', required: true }, { prop: 'supplierName', label: '名称', required: true }, { prop: 'contactName', label: t('login.main.Contact') }, { prop: 'contactPhone', label: t('master.customer.Phone') }, { prop: 'bankName', label: t('master.bankAccount.Bank2') }, { prop: 'bankAccount', label: t('master.bankAccount.Bank3') }] },
  // review rules (CRUD with enable/disable)
  // 按钮按后端真实码裁剪：99031 只持 list/update ⇒ 只剩【编辑】【停用】；99011 只持 list ⇒ 全不渲染。
  // 未声明 perms 时 canWrite 恒真，会把后端必拦的新增/删除也画出来（观察项）。
  'review-rules': { title: '智能审单规则', perms: { create: 'compliance:review:add', update: 'compliance:review:update', delete: 'compliance:review:delete', enable: 'compliance:review:update' }, api: { page: (p) => complianceApi.reviewRules(p), create: (b) => complianceApi.reviewRuleCreate(b), update: (b) => complianceApi.reviewRuleUpdate(b), delete: (id) => complianceApi.reviewRuleDelete(id), enable: (id, on) => (on ? complianceApi.reviewRuleEnable(id) : complianceApi.reviewRuleDisable(id)) }, columns: [{ prop: 'ruleCode', label: '规则编码', width: 150 }, { prop: 'ruleName', label: '规则名称', minWidth: 180 }, { prop: 'ruleCategory', label: '分类', width: 110, formatter: (v) => ruleCategoryLabel(v) }, { prop: 'action', label: '动作', width: 110, align: 'center', formatter: (v) => ({ AUTO_PASS: '自动通过', AUTO_REJECT: '自动驳回', MANUAL_REVIEW: '转人工', REJECT: '驳回' }[v] || v || '—') }, { prop: 'priority', label: '优先级', width: 80, align: 'center' }, { prop: 'riskLevel', label: '风险等级', width: 100, align: 'center' }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'ruleCode', label: '规则编码', required: true, placeholder: '租户内唯一，如 RR_AMOUNT_HIGH' }, { prop: 'ruleName', label: '规则名称', required: true }, { prop: 'ruleCategory', label: t('master.masterConfig.Rule'), type: 'select', options: [{ label: '金额规则', value: 'AMOUNT' }, { label: '发票规则', value: 'INVOICE' }, { label: '业务规则', value: 'BUSINESS' }, { label: '默认规则', value: 'DEFAULT' }] }, { prop: 'action', label: '命中动作', required: true, type: 'select', options: [{ label: '自动通过（跳过人工复核）', value: 'AUTO_PASS' }, { label: '自动驳回（撤销单据，慎用）', value: 'AUTO_REJECT' }, { label: '转人工（继续匹配下一条）', value: 'MANUAL_REVIEW' }, { label: '驳回（历史口径）', value: 'REJECT' }] }, { prop: 'priority', label: '优先级（小者先匹配）', type: 'number', precision: 0 }, { prop: 'riskLevel', label: '风险等级', type: 'select', options: [{ label: '低', value: 'LOW' }, { label: '中', value: 'MEDIUM' }, { label: '高', value: 'HIGH' }] }, { prop: 'relatedExpenseTypes', label: '适用单据类型', placeholder: '逗号分隔，如 CLAIM,LOAN；留空=全部（写金额规则时务必限定，否则会误杀借款/付款单）' }, { prop: 'status', label: '状态', type: 'select', options: [{ label: '启用', value: 'NORMAL' }, { label: '停用', value: 'DISABLED' }] }, { prop: 'matchExpression', label: '匹配表达式', type: 'textarea', rows: 3, placeholder: "如 amount > 50000；支持 contains(字段,'值')、in(...)、&&、||" }] },
  // read-only pages
  'job-heartbeat': { title: '定时任务健康', readOnly: true, api: { page: (p) => jobApi.heartbeatPage(p) }, columns: [{ prop: 'jobName', label: '任务名称', minWidth: 180 }, { prop: 'lastResult', label: '状态', width: 100, align: 'center', formatter: jobResultLabel }, { prop: 'lastRunAt', label: '上次执行', width: 160 }, { prop: 'durationMs', label: '耗时(ms)', width: 100, align: 'center' }, { prop: 'failCount', label: '失败次数', width: 100, align: 'center' }, { prop: 'lastError', label: '最近错误', minWidth: 200, formatter: lastErrCell, tooltip: true }] },
  fraud: { title: '反欺诈检测', readOnly: true, api: { page: (p) => complianceApi.fraudList(p) }, columns: [{ prop: 'billId', label: '单据ID', width: 100, align: 'center' }, { prop: 'detectionType', label: '检测类型', width: 140 }, { prop: 'riskScore', label: '风险分', width: 100, align: 'center' }, { prop: 'details', label: '详情', minWidth: 200 }, { prop: 'actionTaken', label: '处置动作', width: 120 }, { prop: 'createTime', label: '检测时间', width: 160 }] },
  'service-catalog': { title: '服务目录', api: { page: (p) => complianceApi.catalogPage(p), create: (b) => complianceApi.catalogCreate(b), update: (b) => complianceApi.catalogUpdate(b), delete: (id) => complianceApi.catalogDelete(id) }, columns: [{ prop: 'serviceName', label: '服务名称', minWidth: 180 }, { prop: 'serviceCode', label: '编码', width: 120 }, { prop: 'category', label: '类别', width: 100, formatter: (v) => serviceCategoryLabel(v) }, { prop: 'responseSlaHours', label: '响应SLA(小时)', width: 120, align: 'center' }, { prop: 'ownerRole', label: '责任岗位', width: 120 }, { prop: 'status', label: '状态', width: 80, align: 'center', formatter: 'enable' }], formFields: [{ prop: 'serviceName', label: '服务名称', required: true }, { prop: 'serviceCode', label: '编码', required: true }, { prop: 'category', label: t('master.complianceRule.Category') }, { prop: 'responseSlaHours', label: '响应SLA(小时)', type: 'number', precision: 0 }, { prop: 'description', label: '说明', type: 'textarea' }] },
  satisfaction: { title: '满意度调查', readOnly: true, api: { page: (p) => complianceApi.satisfactionPage(p) }, columns: [{ prop: 'billNo', label: '单据号', minWidth: 140 }, { prop: 'serviceCode', label: '服务编码', width: 120 }, { prop: 'score', label: '评分', width: 100, align: 'center' }, { prop: 'surveyUserId', label: '评价人', width: 100, align: 'center' }, { prop: 'comment', label: '评价', minWidth: 200 }] },
  'audit-trail': { title: '审计轨迹', readOnly: true, api: { page: (p) => auditApi.trailPage(p) }, columns: [{ prop: 'action', label: '动作', width: 120, formatter: (v) => auditActionLabel(v) }, { prop: 'bizType', label: '业务类型', width: 120, formatter: (v) => docTypeLabel(v) }, { prop: 'bizNo', label: '单据号', width: 140 }, { prop: 'operator', label: '操作人', width: 120 }, { prop: 'createTime', label: '时间', width: 160 }, { prop: 'remark', label: '备注', minWidth: 250 }] },
  'wf-instance': { title: '流程实例', readOnly: true, api: { page: (p) => flowApi.instancePage(p) }, columns: [{ prop: 'title', label: '流程名称', minWidth: 180 }, { prop: 'bizType', label: '业务类型', width: 120, formatter: (v) => docTypeLabel(v) }, { prop: 'bizNo', label: '单据号', width: 140 }, { prop: 'status', label: '状态', width: 100, align: 'center', formatter: (v) => statusLabel(v) }, { prop: 'currentNode', label: '当前节点', width: 120 }, { prop: 'currentAssignee', label: '当前审批人', width: 120 }, { prop: 'startTime', label: '发起时间', width: 160 }, { prop: 'endTime', label: '结束时间', width: 160 }] },
}

const cfg = computed(() => REGISTRY[props.configKey] || { title: props.configKey, columns: [], formFields: [], api: {} })

// 写按钮按后端真实权限码门控；未声明 perms 的配置沿用原 readOnly 规则，避免扩大改动面。
// 一旦声明了 perms，就按「白名单」判：动作没给码＝该动作不许写（不是放行）。
// 原先 code 缺失即 return true，导致后端根本没有的删除动作（如全局参数无 system:config:delete）
// 也画成可点；而无权限的角色（如 99006 的 tenant_id=0 死授权）同样看到写按钮，点了吃 4030
// 平台属主参数前缀：与后端 ConfigService.PLATFORM_OWNED_PREFIXES 逐字同源
const PLATFORM_OWNED_PREFIXES = ['wf.', 'approve.']
const PLATFORM_OWNED_TIP = '工作流参数与组织无关，只能由平台管理员设置；普通管理员设置不生效。需要变更请联系平台运维。'
function isPlatformOwnedRow(row) {
  const k = String(row?.configKey || '').trim().toLowerCase()
  return PLATFORM_OWNED_PREFIXES.some((p) => k.startsWith(p))
}

function canWrite(action) {
  if (cfg.value.readOnly) return false
  const perms = cfg.value.perms
  if (!perms) return true
  const code = perms[action]
  return code ? hasPerm(code) : false
}

/**
 * 列未声明 formatter 时，用本页 formField 自带的 select 选项把原码换回中文。
 * 名称表只在这一处声明（编辑弹窗下拉与列表列同源），不在这里再抄一份 map。
 */
function optionLabel(col, row) {
  const f = (cfg.value.formFields || []).find(x => x.prop === col.prop && x.type === 'select' && x.options)
  if (!f) return null
  const hit = f.options.find(o => String(o.value) === String(row[col.prop]))
  return hit ? hit.label : null
}

const cfgFormRef = ref(null)
/**
 * 配置驱动的必填规则。el-form-item 没有 prop 的话，这份规则从未被 el-form 绑定过，
 * 红星只由 :required 画出来、save() 也不校验——补上 prop 后规则必须走自定义 validator：
 * 本注册表的必填字段里有数字（汇率/额度/余额），纯 {required,type,trigger} 三键规则会把 0 判成未填。
 */
const configRules = computed(() => {
  const rules = {}
  cfg.value.formFields.forEach(f => {
    if (f.prop && f.rules) rules[f.prop] = [...f.rules]
    if (!f.required || !f.prop) return
    const msg = ['select', 'date', 'datetime'].includes(f.type) ? `请选择${f.label}`
      : (f.type === 'textarea' ? `请填写${f.label}` : `请输入${f.label}`)
    rules[f.prop] = [...(rules[f.prop] || []), ...commonRules.required(msg)]
  })
  return rules
})

// State
const rows = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(20)
const searchForm = reactive({ keyword: '' })
// 4030（无读权限）与「确实没有数据」必须分开：同形空表会把权限缺口读成业务空态
const denied = ref(false)
const loading = ref(false)
const dlg = ref(false)
const editing = ref({})
const selRows = ref([])

// 查询方案（个人常用筛选组合）
// 本组件被 30+ 条路由复用且 router 未加 :key ⇒ pageKey 必须现取，不能定死在 setup 里
const {
  variantList, currentVariantId, variantLoading,
  saveDialogVisible, saveDialogForm, saveDialogUpdate,
  selectVariant, openSaveDialog, openUpdateDialog, confirmSave,
  deleteVariant, setDefaultVariant, loadDefaultVariant,
} = useQueryVariant(() => `master_config:${props.configKey}`, searchForm, load)

const variantFormRef = ref(null)
const variantRules = { variantName: commonRules.required('请输入方案名称') }

function onVariantCommand(cmd) {
  if (cmd === 'save') openSaveDialog()
  else if (cmd === 'update') openUpdateDialog()
  else if (cmd === 'default') setDefaultVariant(currentVariantId.value)
  else if (cmd === 'delete') deleteVariant(currentVariantId.value)
  // 弹窗常驻不销毁，上次遗留的行内报错要清掉
  nextTick(() => variantFormRef.value?.clearValidate())
}

async function submitVariant() {
  if (!(await validateForms([variantFormRef]))) return
  await confirmSave()
}

/** 重置：搜索条件与已选方案一起清，否则下拉里的名字和表单内容会对不上 */
function resetSearch() {
  searchForm.keyword = ''
  currentVariantId.value = null
  load()
}

const fmt = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

// Methods
async function load() {
  if (!cfg.value.api?.page) return
  loading.value = true
  try {
    if (props.configKey === 'glConfig') await loadItemMeta()
    const d = await cfg.value.api.page({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: searchForm.keyword })
    rows.value = d?.list || d?.records || []
    total.value = Number(d.total || 0)
    denied.value = false
  } catch (e) {
    if (e?.code === 4030) { denied.value = true; rows.value = []; total.value = 0 }
    else ElMessage.error(e.message)
  } finally { loading.value = false }
}

function openCreate() {
  const obj = {}
  cfg.value.formFields.forEach((f) => { obj[f.prop] = f.type === 'switch' ? true : (f.type === 'number' ? 0 : '') })
  editing.value = obj
  loadFormSources()
  dlg.value = true
  // 弹窗不销毁重建，上一次打开留下的行内报错须清掉
  nextTick(() => cfgFormRef.value?.clearValidate())
}

function openEdit(row) {
  editing.value = { ...row }
  loadFormSources()
  dlg.value = true
  nextTick(() => cfgFormRef.value?.clearValidate())
}

async function save() {
  if (!(await validateForms([cfgFormRef]))) return
  try {
    if (editing.value.id) { await cfg.value.api.update(editing.value) } else { await cfg.value.api.create(editing.value) }
    ElMessage.success(t('useCrud.main.Saved')); dlg.value = false; load()
  } catch (e) { ElMessage.error(e.message) }
}

async function del(row) {
  try {
    await ElMessageBox.confirm('确认删除？', '提示', { type: 'warning' })
    await cfg.value.api.delete(row.id)
    ElMessage.success(t('useCrud.main.Deleted')); load()
  } catch (e) { /* cancelled */ }
}

async function toggleEnable(row) {
  try {
    const isEnabled = row.enabled ?? ['NORMAL', 'ACTIVE', 'ENABLED'].includes(row.status)
    await cfg.value.api.enable(row.id, !isEnabled)
    if ('enabled' in row) {
      row.enabled = !isEnabled
    } else {
      row.status = !isEnabled ? 'NORMAL' : 'DISABLED'
    }
    ElMessage.success(t('master.invoiceRule.Enabled')); load()
  } catch (e) { ElMessage.error(e.message) }
}

function onSelChange(val) { selRows.value = val }

// 编号规则段定义（多段引擎，仅 sys-number 页使用；保存＝全量替换，空列表回退单段逻辑）
const segDlg = ref(false)
const segSaving = ref(false)
const segRule = ref({})
const segRows = ref([])
async function openSegEditor(row) {
  segRule.value = row
  segRows.value = []
  segDlg.value = true
  try {
    const list = await numberApi.ruleSegs(row.id)
    segRows.value = (list || []).map((s) => ({ segType: s.segType, segValue: s.segValue || '', seqLength: s.seqLength ?? 4, resetCycle: s.resetCycle || 'DAY' }))
  } catch (e) {
    ElMessage.error(e.message)
    segDlg.value = false
  }
}
function addSeg() { segRows.value.push({ segType: 'FIXED', segValue: '', seqLength: 4, resetCycle: 'DAY' }) }
function moveSeg(i, dir) {
  const arr = segRows.value
  const tmp = arr[i]
  arr[i] = arr[i + dir]
  arr[i + dir] = tmp
}
async function saveSegEditor() {
  // 与后端 saveSegs 同一规则的前置闸：固定值必填段值、序号段至多一枚
  if (segRows.value.some((s) => s.segType === 'FIXED' && !String(s.segValue || '').trim())) {
    ElMessage.warning('固定值段必须填写段值'); return
  }
  if (segRows.value.filter((s) => s.segType === 'SEQ').length > 1) {
    ElMessage.warning('流水号段只允许配置一个'); return
  }
  segSaving.value = true
  try {
    const payload = segRows.value.map((s) => ({
      segType: s.segType,
      segValue: (s.segType === 'FIXED' || s.segType === 'DATE') ? s.segValue : null,
      seqLength: s.segType === 'SEQ' ? s.seqLength : null,
      resetCycle: s.segType === 'SEQ' ? s.resetCycle : null,
    }))
    await numberApi.ruleSegSave(segRule.value.id, payload)
    ElMessage.success('段定义已保存')
    segDlg.value = false
  } catch (e) { ElMessage.error(e.message) } finally { segSaving.value = false }
}

// 表单配置历史版本（仅声明 versions:true 的页使用）
const verDlg = ref(false)
const verLoading = ref(false)
const verRows = ref([])
const verRow = ref(null)
const verViewDlg = ref(false)
const verView = ref(null)
const verViewText = computed(() => {
  const raw = verView.value?.configJson
  if (raw == null || raw === '') return '（该版本未留存配置JSON）'
  try { return JSON.stringify(JSON.parse(raw), null, 2) } catch { return String(raw) }
})
async function openVersions(row) {
  verRow.value = row
  verRows.value = []
  verDlg.value = true
  verLoading.value = true
  try {
    const d = await cfg.value.api.versions(row.id, { pageNum: 1, pageSize: 100 })
    verRows.value = d?.list || d?.records || []
  } catch (e) { ElMessage.error(e.message) } finally { verLoading.value = false }
}
function viewVersion(row) {
  verView.value = row
  verViewDlg.value = true
}
async function rollbackVersion(row) {
  try {
    await ElMessageBox.confirm(`确认回滚到 V${row.version}？将以该版本内容重新发布，覆盖当前生效配置。`, '回滚确认', { type: 'warning' })
  } catch { return }
  try {
    const v = await cfg.value.api.rollback(verRow.value.id, row.id)
    ElMessage.success(`已回滚发布，当前版本 V${v}`)
    openVersions(verRow.value)
    load()
  } catch (e) { ElMessage.error(e.message) }
}

// configKey 变化（组件实例被复用时，如外层直接嵌入无 :key 的场景）：重置分页/搜索并按新配置重新加载，
// 否则会残留上一页签的 rows 与本页签的 columns 错配 → 整页字段全空
watch(() => props.configKey, () => {
  pageNum.value = 1
  pageSize.value = 20
  searchForm.keyword = ''
  denied.value = false
  rows.value = []
  total.value = 0
  initVariantAndLoad()
})

// 表单下拉的「动态选项源」——费用ID 等外键字段由选项源拉取 label/value，
// 避免用户手输数字 ID 且名称列悬空。
const dynOptions = reactive({})
const sourceLoaded = reactive({})
const DYN_OPTION_SOURCES = {
  'expense-item': async () => {
    const d = await masterApi.item.page({ pageNum: 1, pageSize: 500 })
    return (d?.list || d?.records || []).map((x) => ({ label: x.itemName, value: x.id }))
  },
  // 费用项目「对应会计科目」：只列启用＋末级＋本公司/租户共用科目，避免配成父科目导致无法制证
  'subject-leaf': async () => {
    const d = await masterApi.subject.options({})
    return (d || []).map((x) => ({ label: `${x.subjectCode} ${x.subjectName}`, value: x.id }))
  },
  // 收款方「开户行」：选项值＝银行名称（md_payee.bank_name 存名称），cnaps 供选中后带出联行号；
  // 走登录即可读的 /bank/options（普通维护岗也可能无 md:fininst:list 码）
  'bank-inst': async () => {
    const d = await masterCfgApi.bank.options()
    return (d || []).map((x) => ({ label: x.bankName, value: x.bankName, cnaps: x.cnapsCode || '' }))
  },
  // 资金项目映射的「公司」：公司树拍平（同 useBill 的 walkComp 口径，取 companyName 兜底 name）
  'company': async () => {
    const tree = (await orgApi.companyTree()) || []
    const flat = []
    const walk = (arr) => arr.forEach((n) => { if (n) { flat.push({ label: n.companyName || n.name || '', value: n.id }); if (n.children?.length) walk(n.children) } })
    walk(tree)
    return flat
  },
  // 资金项目映射的「资金计划项目」：走登录即可读的 /fundProject/options（含 direction 供名称回填后展示）
  'fund-project': async () => {
    const d = await masterCfgApi.fundProject.options()
    return (d || []).map((x) => ({ label: `${x.projectCode} ${x.projectName}`, value: x.id, name: x.projectName }))
  },
}
async function loadFormSources() {
  for (const f of cfg.value.formFields || []) {
    const src = f.optionsSource
    if (!src || sourceLoaded[src]) continue
    const loader = DYN_OPTION_SOURCES[src]
    if (!loader) continue
    sourceLoaded[src] = true
    try { dynOptions[src] = await loader() } catch { dynOptions[src] = [] }
  }
}
// 选中费用项后回填名称（itemCashMap：itemId 是外键，itemName 是展示名）
watch(() => editing.value?.itemId, (v) => {
  if (v == null || v === '') return
  const hit = (dynOptions['expense-item'] || []).find((o) => String(o.value) === String(v))
  if (hit) editing.value.itemName = hit.label
})
// 收款方选中金融机构后带出联行号（md_payee.bank_code 即联行号位，以银行主数据为准）；手输行名不带出
watch(() => editing.value?.bankName, (v) => {
  if (props.configKey !== 'payee' || v == null || v === '') return
  const hit = (dynOptions['bank-inst'] || []).find((o) => o.value === v)
  if (hit && hit.cnaps) editing.value.bankCode = hit.cnaps
})
// 资金项目映射：选公司/项目后回填冗余名称列（与 itemCashMap 的 itemId→itemName 同形态）
watch(() => editing.value?.companyId, (v) => {
  if (props.configKey !== 'fundProjectMap' || v == null || v === '') return
  const hit = (dynOptions['company'] || []).find((o) => String(o.value) === String(v))
  if (hit) editing.value.companyName = hit.label
})
watch(() => editing.value?.fundProjectId, (v) => {
  if (props.configKey !== 'fundProjectMap' || v == null || v === '') return
  const hit = (dynOptions['fund-project'] || []).find((o) => String(o.value) === String(v))
  if (hit) editing.value.fundProjectName = hit.name || hit.label
})

async function initVariantAndLoad() {
  currentVariantId.value = null
  // 只读页没有搜索框，方案无处可存，不必发这两个请求
  if (!cfg.value.readOnly) await loadDefaultVariant()
  load()
}

onMounted(initVariantAndLoad)
defineExpose({ load })
</script>

<style scoped>
.pager { margin-top: 10px; justify-content: flex-end; }
.variant-select { width: 160px; }
.variant-tip { margin: -8px 0 0 90px; font-size: 12px; color: #909399; line-height: 18px; }
.ver-json { max-height: 420px; overflow: auto; background: #f5f7fa; padding: 10px; font-size: 12px; white-space: pre-wrap; word-break: break-all; }
</style>
