<script setup lang="ts">
import type { VNode } from 'vue'
import { NSpace, NTag } from 'naive-ui'
import { SearchOutline, TrashOutline } from '@vicons/ionicons5'
import type { DataTableColumns, DataTableRowKey } from 'naive-ui'
import { listLogininfor, delLogininfor, cleanLogininfor, unlockLogininfor } from '@/api/system'
import type { SysLogininfor } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatTime } from '@/utils/format'
import { OPERATE_STATUS } from '@/constants/common'

defineOptions({ name: 'Logininfor' })

const userStore = useUserStore()

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysLogininfor[]>([])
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
  userName: '',
  ipaddr: '',
  status: null as string | null,
})

async function getList() {
  loading.value = true
  try {
    const res = await listLogininfor({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      userName: queryParams.userName || undefined,
      ipaddr: queryParams.ipaddr || undefined,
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
  queryParams.userName = ''
  queryParams.ipaddr = ''
  queryParams.status = null
  pagination.page = 1
  getList()
}

const columns = computed<DataTableColumns<SysLogininfor>>(() => [
  { type: 'selection' },
  { title: '日志编号', key: 'infoId', width: 90 },
  { title: '用户名称', key: 'userName', width: 120 },
  { title: '登录地址', key: 'ipaddr', width: 130 },
  { title: '登录地点', key: 'loginLocation', minWidth: 130, render: (r) => r.loginLocation || '-' },
  { title: '浏览器', key: 'browser', width: 110 },
  { title: '操作系统', key: 'os', width: 130 },
  {
    title: '登录状态',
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
  { title: '描述', key: 'msg', minWidth: 160 },
  {
    title: '登录时间',
    key: 'loginTime',
    width: 170,
    render: (row) => formatTime(row.loginTime),
  },
  {
    title: '操作',
    key: 'action',
    width: 130,
    render(row) {
      const btns: VNode[] = []
      // 仅失败的登录记录提供解锁入口（清除该用户 Redis 登录重试计数）
      if (hasPerm('monitor:logininfor:unlock') && row.status === OPERATE_STATUS.FAIL) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => handleUnlock(row) },
            { default: () => '解锁' },
          ),
        )
      }
      if (hasPerm('monitor:logininfor:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.infoId!]) },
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
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 条登录日志？` : '是否删除该条登录日志？',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delLogininfor(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

function handleClean() {
  window.$dialog?.warning({
    title: '清空确认',
    content: '是否清空所有登录日志？此操作不可恢复。',
    positiveText: '清空',
    negativeText: '取消',
    onPositiveClick: async () => {
      await cleanLogininfor()
      window.$message?.success('清空成功')
      getList()
    },
  })
}

async function handleUnlock(row: SysLogininfor) {
  await unlockLogininfor(row.userName ?? '')
  window.$message?.success(`用户「${row.userName}」解锁成功`)
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="用户名称">
          <n-input v-model:value="queryParams.userName" placeholder="请输入用户名称" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="登录地址">
          <n-input v-model:value="queryParams.ipaddr" placeholder="请输入登录地址" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="登录状态">
          <n-select
            v-model:value="queryParams.status"
            :options="[
              { label: '成功', value: OPERATE_STATUS.SUCCESS },
              { label: '失败', value: OPERATE_STATUS.FAIL },
            ]"
            placeholder="登录状态"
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
          v-hasPermi="['monitor:logininfor:remove']"
          type="error"
          ghost
          :disabled="!checkedRowKeys.length"
          @click="handleDelete(checkedRowKeys as number[])"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          批量删除
        </n-button>
        <n-button v-hasPermi="['monitor:logininfor:remove']" type="error" ghost @click="handleClean">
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
        :row-key="(row: SysLogininfor) => row.infoId!"
        :scroll-x="1100"
      />
    </n-card>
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
</style>
