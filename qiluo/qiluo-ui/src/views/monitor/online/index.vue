<script setup lang="ts">
import { NSpace } from 'naive-ui'
import { SearchOutline } from '@vicons/ionicons5'
import type { DataTableColumns, DataTableRowKey } from 'naive-ui'
import { listOnline, forceLogout } from '@/api/system'
import type { SysUserOnline } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatTime } from '@/utils/format'

defineOptions({ name: 'Online' })

const userStore = useUserStore()

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysUserOnline[]>([])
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
const queryParams = reactive({ ipaddr: '', userName: '' })

async function getList() {
  loading.value = true
  try {
    const res = await listOnline({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      ipaddr: queryParams.ipaddr || undefined,
      userName: queryParams.userName || undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.ipaddr = ''
  queryParams.userName = ''
  pagination.page = 1
  getList()
}

const columns = computed<DataTableColumns<SysUserOnline>>(() => [
  { type: 'selection' },
  { title: '会话编号', key: 'tokenId', minWidth: 160, render: (r) => h('span', { class: 'mono' }, (r.tokenId ?? '').slice(0, 16)) },
  { title: '登录名称', key: 'userName', width: 120 },
  { title: '主机地址', key: 'ipaddr', width: 130 },
  { title: '登录地点', key: 'loginLocation', minWidth: 130, render: (r) => r.loginLocation || '-' },
  { title: '浏览器', key: 'browser', width: 110 },
  { title: '操作系统', key: 'os', width: 130 },
  {
    title: '登录时间',
    key: 'loginTime',
    width: 170,
    render: (row) => formatTime(row.loginTime),
  },
  {
    title: '操作',
    key: 'action',
    width: 90,
    render(row) {
      if (!hasPerm('monitor:online:forceLogout')) return '-'
      return h(
        NButton,
        { size: 'small', quaternary: true, type: 'error', onClick: () => handleForceLogout([row.tokenId!]) },
        { default: () => '强退' },
      )
    },
  },
])

function handleForceLogout(tokenIds: string[]) {
  window.$dialog?.warning({
    title: '强退确认',
    content: tokenIds.length > 1 ? `是否强制退出选中的 ${tokenIds.length} 个会话？` : '是否强制退出该用户会话？',
    positiveText: '确定',
    negativeText: '取消',
    onPositiveClick: async () => {
      for (const tokenId of tokenIds) {
        await forceLogout(tokenId)
      }
      window.$message?.success('强退成功')
      getList()
    },
  })
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="登录地址">
          <n-input v-model:value="queryParams.ipaddr" placeholder="请输入登录地址" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="登录名称">
          <n-input v-model:value="queryParams.userName" placeholder="请输入登录名称" clearable @keyup.enter="getList" />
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
          v-hasPermi="['monitor:online:forceLogout']"
          type="error"
          ghost
          :disabled="!checkedRowKeys.length"
          @click="handleForceLogout(checkedRowKeys as string[])"
        >
          批量强退
        </n-button>
      </n-space>

      <n-data-table
        v-model:checked-row-keys="checkedRowKeys"
        remote
        :columns="columns"
        :data="data"
        :loading="loading"
        :pagination="pagination"
        :row-key="(row: SysUserOnline) => row.tokenId!"
        :scroll-x="1000"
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

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
