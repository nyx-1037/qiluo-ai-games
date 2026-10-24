<script setup lang="ts">
import { NSpace, NTag } from 'naive-ui'
import { SearchOutline, TrashOutline } from '@vicons/ionicons5'
import type { DataTableColumns, DataTableRowKey } from 'naive-ui'
import { listOperLog, delOperLog, cleanOperLog } from '@/api/system'
import type { SysOperLog } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { formatTime } from '@/utils/format'
import { OPERATE_STATUS } from '@/constants/common'

defineOptions({ name: 'Operlog' })

const userStore = useUserStore()
const { sys_oper_type } = useDict('sys_oper_type')

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// 操作类型 dict 映射
function operTypeLabel(value?: number): string {
  const hit = sys_oper_type.value.find((d) => d.dictValue === String(value))
  return hit?.dictLabel ?? String(value ?? '-')
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysOperLog[]>([])
const checkedRowKeys = ref<DataTableRowKey[]>([])
const pagination = reactive({
  page: 1,
  pageSize: 10,
  showSizePicker: true,
  pageSizes: [10, 20, 50],
  itemCount: 0,
  prefix: (info: { itemCount: number | undefined }) => `共 ${info.itemCount ?? 0} 条`,
  onChange: (page: number) => {
    pagination.page = page
    getList()
  },
  onUpdatePageSize: (size: number) => {
    pagination.pageSize = size
    pagination.page = 1
    getList()
  },
})
const queryParams = reactive({
  title: '',
  operName: '',
  businessType: null as string | null,
  status: null as string | null,
})

async function getList() {
  loading.value = true
  try {
    const res = await listOperLog({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      title: queryParams.title || undefined,
      operName: queryParams.operName || undefined,
      businessType: queryParams.businessType ?? undefined,
      status: queryParams.status ?? undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.title = ''
  queryParams.operName = ''
  queryParams.businessType = null
  queryParams.status = null
  pagination.page = 1
  getList()
}

const columns = computed<DataTableColumns<SysOperLog>>(() => [
  { type: 'selection' },
  { title: '日志编号', key: 'operId', width: 90 },
  { title: '系统模块', key: 'title', width: 120 },
  { title: '操作类型', key: 'businessType', width: 90, render: (row) => operTypeLabel(row.businessType) },
  { title: '操作人员', key: 'operName', width: 110 },
  { title: '主机地址', key: 'operIp', width: 130 },
  {
    title: '操作状态',
    key: 'status',
    width: 90,
    render(row) {
      return h(
        NTag,
        { size: 'small', type: row.status === OPERATE_STATUS.SUCCESS ? 'success' : 'error', bordered: false },
        { default: () => (row.status === OPERATE_STATUS.SUCCESS ? '成功' : '失败') },
      )
    },
  },
  { title: '消耗时间', key: 'costTime', width: 90, render: (row) => `${row.costTime ?? 0} ms` },
  {
    title: '操作时间',
    key: 'operTime',
    width: 170,
    render: (row) => formatTime(row.operTime),
  },
  {
    title: '操作',
    key: 'action',
    width: 130,
    render(row) {
      const btns = [
        h(
          NButton,
          { size: 'small', quaternary: true, type: 'primary', onClick: () => openDetail(row) },
          { default: () => '详情' },
        ),
      ]
      if (hasPerm('monitor:operlog:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.operId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 条操作日志？` : '是否删除该条操作日志？',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delOperLog(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

function handleClean() {
  window.$dialog?.warning({
    title: '清空确认',
    content: '是否清空所有操作日志？此操作不可恢复。',
    positiveText: '清空',
    negativeText: '取消',
    onPositiveClick: async () => {
      await cleanOperLog()
      window.$message?.success('清空成功')
      getList()
    },
  })
}

// ============ 详情弹窗 ============
const showDetail = ref(false)
const detail = ref<SysOperLog>({})

function openDetail(row: SysOperLog) {
  detail.value = row
  showDetail.value = true
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="系统模块">
          <n-input v-model:value="queryParams.title" placeholder="请输入系统模块" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="操作人员">
          <n-input v-model:value="queryParams.operName" placeholder="请输入操作人员" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="类型">
          <n-select
            v-model:value="queryParams.businessType"
            :options="sys_oper_type"
            placeholder="操作类型"
            clearable
            style="width: 140px"
            label-field="dictLabel"
            value-field="dictValue"
          />
        </n-form-item>
        <n-form-item label="状态">
          <n-select
            v-model:value="queryParams.status"
            :options="[
              { label: '成功', value: OPERATE_STATUS.SUCCESS },
              { label: '失败', value: OPERATE_STATUS.FAIL },
            ]"
            placeholder="操作状态"
            clearable
            style="width: 120px"
          />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="getList">
              <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
              搜索
            </n-button>
            <n-button @click="handleReset">重置</n-button>
          </n-space>
        </n-form-item>
      </n-form>

      <n-space class="toolbar">
        <n-button
          v-hasPermi="['monitor:operlog:remove']"
          type="error"
          ghost
          :disabled="!checkedRowKeys.length"
          @click="handleDelete(checkedRowKeys as number[])"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          批量删除
        </n-button>
        <n-button v-hasPermi="['monitor:operlog:remove']" type="error" ghost @click="handleClean">
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          清空
        </n-button>
      </n-space>

      <n-data-table
        v-model:checked-row-keys="checkedRowKeys"
        remote
        :columns="columns"
        :data="data"
        :loading="loading"
        :pagination="pagination"
        :row-key="(row: SysOperLog) => row.operId!"
        :scroll-x="1100"
      />
    </n-card>

    <!-- 日志详情 -->
    <n-modal v-model:show="showDetail" preset="card" title="操作日志详情" style="width: 720px">
      <n-descriptions :column="2" bordered size="small" label-placement="left">
        <n-descriptions-item label="日志编号">{{ detail.operId ?? '-' }}</n-descriptions-item>
        <n-descriptions-item label="系统模块">{{ detail.title ?? '-' }}</n-descriptions-item>
        <n-descriptions-item label="操作类型">{{ operTypeLabel(detail.businessType) }}</n-descriptions-item>
        <n-descriptions-item label="操作状态">
          <n-tag size="small" :type="detail.status === OPERATE_STATUS.SUCCESS ? 'success' : 'error'">
            {{ detail.status === OPERATE_STATUS.SUCCESS ? '成功' : '失败' }}
          </n-tag>
        </n-descriptions-item>
        <n-descriptions-item label="请求方式">{{ detail.requestMethod ?? '-' }}</n-descriptions-item>
        <n-descriptions-item label="操作人员">{{ detail.operName ?? '-' }}</n-descriptions-item>
        <n-descriptions-item label="主机地址">{{ detail.operIp ?? '-' }}</n-descriptions-item>
        <n-descriptions-item label="操作地点">{{ detail.operLocation || '-' }}</n-descriptions-item>
        <n-descriptions-item label="操作方法" :span="2">
          <span class="mono">{{ detail.method ?? '-' }}</span>
        </n-descriptions-item>
        <n-descriptions-item label="请求 URL" :span="2">
          <span class="mono">{{ detail.operUrl ?? '-' }}</span>
        </n-descriptions-item>
        <n-descriptions-item label="请求参数" :span="2">
          <pre class="pre-box mono">{{ detail.operParam || '-' }}</pre>
        </n-descriptions-item>
        <n-descriptions-item label="返回结果" :span="2">
          <pre class="pre-box mono">{{ detail.jsonResult || '-' }}</pre>
        </n-descriptions-item>
        <n-descriptions-item label="错误信息" :span="2">
          <pre class="pre-box mono">{{ detail.errorMsg || '-' }}</pre>
        </n-descriptions-item>
        <n-descriptions-item label="消耗时间">{{ detail.costTime ?? 0 }} ms</n-descriptions-item>
        <n-descriptions-item label="操作时间">{{ formatTime(detail.operTime) || '-' }}</n-descriptions-item>
      </n-descriptions>
    </n-modal>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.toolbar {
  margin-bottom: 12px;
}

.pre-box {
  margin: 0;
  max-height: 140px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
