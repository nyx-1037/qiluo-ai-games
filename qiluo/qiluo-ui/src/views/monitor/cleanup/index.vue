<script setup lang="ts">
import { NSpace, NTag, NInputNumber } from 'naive-ui'
import type { DataTableColumns } from 'naive-ui'
import type { VNode } from 'vue'
import { SearchOutline } from '@vicons/ionicons5'
import { getCleanupTables, getCleanupTargets, updateCleanupPolicy, runCleanup } from '@/api/monitor'
import type { CleanupTableInfo, CleanupTarget } from '@/api/monitor'
import { formatFileSize } from '@/utils/format'
import { useUserStore } from '@/stores/user'

defineOptions({ name: 'Cleanup' })

const userStore = useUserStore()

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 数据表总览 ============
const tableLoading = ref(false)
const tables = ref<CleanupTableInfo[]>([])
const tableQuery = reactive({ tableName: '' })

const filteredTables = computed(() =>
  tables.value.filter((t) => !tableQuery.tableName || (t.tableName ?? '').includes(tableQuery.tableName)),
)

const tableColumns: DataTableColumns<CleanupTableInfo> = [
  { title: '表名', key: 'tableName', minWidth: 180, render: (r) => h('span', { class: 'mono' }, r.tableName ?? '-') },
  { title: '注释', key: 'tableComment', minWidth: 160, render: (r) => r.tableComment || '-' },
  {
    title: '行数（估算）',
    key: 'tableRows',
    width: 120,
    render: (r) => h('span', { class: 'mono' }, (r.tableRows ?? 0).toLocaleString()),
  },
  { title: '数据大小', key: 'dataLength', width: 110, render: (r) => formatFileSize(r.dataLength) },
  { title: '索引大小', key: 'indexLength', width: 110, render: (r) => formatFileSize(r.indexLength) },
  { title: '总大小', key: 'totalSize', width: 110, render: (r) => formatFileSize(r.totalSize) },
]

async function getTables() {
  tableLoading.value = true
  try {
    const res = await getCleanupTables()
    tables.value = res.data ?? []
  } finally {
    tableLoading.value = false
  }
}

// ============ 清理目标 ============
const targetLoading = ref(false)
const targets = ref<CleanupTarget[]>([])
// 每行保留天数的编辑副本（key → 待保存值）
const retainDrafts = reactive<Record<string, number>>({})
// 每行最近一次清理结果（key → 提示文本）
const runResults = reactive<Record<string, string>>({})

const targetColumns = computed<DataTableColumns<CleanupTarget>>(() => [
  {
    title: '目标',
    key: 'key',
    width: 130,
    render: (r) => h('span', { class: 'mono' }, r.key ?? '-'),
  },
  { title: '数据表', key: 'tableName', width: 160, render: (r) => h('span', { class: 'mono' }, r.tableName ?? '-') },
  { title: '说明', key: 'description', minWidth: 200, render: (r) => r.description || '-' },
  {
    title: '状态',
    key: 'enabled',
    width: 90,
    render: (r) =>
      h(
        NTag,
        { size: 'small', type: r.enabled ? 'success' : 'default', bordered: false },
        { default: () => (r.enabled ? '启用' : '停用') },
      ),
  },
  {
    title: '保留天数',
    key: 'retainDays',
    width: 160,
    render: (r) => {
      const key = r.key ?? ''
      return h(NInputNumber, {
        value: retainDrafts[key] ?? r.retainDays ?? 0,
        size: 'small',
        min: 0,
        max: 3650,
        style: 'width: 120px',
        'onUpdate:value': (v: number | null) => {
          retainDrafts[key] = v ?? 0
        },
      })
    },
  },
  {
    title: '操作',
    key: 'action',
    width: 260,
    render: (r) => {
      const key = r.key ?? ''
      const btns: VNode[] = []
      if (hasPerm('monitor:cleanup:edit')) {
        btns.push(
          h(
            'button',
            {
              class: 'ql-inline-btn',
              type: 'button',
              onClick: () => savePolicy(key),
            },
            '保存策略',
          ),
        )
      }
      if (hasPerm('monitor:cleanup:run')) {
        btns.push(
          h(
            'button',
            {
              class: 'ql-inline-btn danger',
              type: 'button',
              onClick: () => runOne(key),
            },
            '立即清理',
          ),
        )
      }
      return h(NSpace, { size: 6, wrap: false }, { default: () => btns })
    },
  },
])

async function getTargets() {
  targetLoading.value = true
  try {
    const res = await getCleanupTargets()
    targets.value = res.data ?? []
    for (const t of targets.value) {
      if (t.key) retainDrafts[t.key] = t.retainDays ?? 0
    }
  } finally {
    targetLoading.value = false
  }
}

async function savePolicy(key: string) {
  const value = retainDrafts[key]
  if (value === undefined || value < 0 || value > 3650) {
    window.$message?.warning('保留天数必须在 0-3650 之间（0 为停用）')
    return
  }
  await updateCleanupPolicy(key, value)
  window.$message?.success('策略已保存')
  getTargets()
}

async function runOne(key: string) {
  const draft = retainDrafts[key]
  if (draft !== undefined && draft <= 0) {
    window.$message?.warning('该目标保留天数为 0（停用状态），请先修改策略')
    return
  }
  window.$dialog?.warning({
    title: '清理确认',
    content: `确定立即清理「${key}」超过保留天数的记录吗？删除后不可恢复。`,
    positiveText: '清理',
    negativeText: '取消',
    onPositiveClick: async () => {
      const res = await runCleanup([key])
      const deleted = res.data?.[key] ?? 0
      runResults[key] = `已删除 ${deleted} 条`
      window.$message?.success(`清理完成：${key} 删除 ${deleted} 条`)
      getTables()
    },
  })
}

async function runAll() {
  window.$dialog?.warning({
    title: '清理确认',
    content: '确定对所有启用的清理目标执行一次清理吗？将按各自的保留天数删除超期记录，删除后不可恢复。',
    positiveText: '全部清理',
    negativeText: '取消',
    onPositiveClick: async () => {
      const res = await runCleanup()
      const data = res.data ?? {}
      const summary = Object.entries(data)
        .map(([k, v]) => `${k}:${v < 0 ? '停用' : `${v} 条`}`)
        .join('，')
      for (const [k, v] of Object.entries(data)) {
        runResults[k] = v < 0 ? '已停用' : `已删除 ${v} 条`
      }
      window.$message?.success(`清理完成：${summary}`)
      getTables()
    },
  })
}

onMounted(() => {
  getTables()
  getTargets()
})
</script>

<template>
  <div class="page">
    <!-- 数据表总览 -->
    <n-card class="ql-card" :title="`数据表总览（${filteredTables.length} 张）`">
      <template #header-extra>
        <n-space>
          <n-input
            v-model:value="tableQuery.tableName"
            placeholder="搜索表名"
            size="small"
            clearable
            style="width: 200px"
            @keyup.enter="getTables"
          />
          <n-button size="small" @click="getTables">
            <template #icon><n-icon :component="SearchOutline" :size="15" /></template>
            刷新
          </n-button>
        </n-space>
      </template>
      <n-data-table
        remote
        :columns="tableColumns"
        :data="filteredTables"
        :loading="tableLoading"
        :pagination="false"
        :max-height="380"
        :row-key="(row: CleanupTableInfo) => row.tableName!"
        size="small"
      />
      <p class="table-tip">行数为 InnoDB 统计估算值（information_schema），精确行数以 COUNT(*) 为准。</p>
    </n-card>

    <!-- 清理目标 -->
    <n-card class="ql-card cleanup-targets" title="清理目标">
      <template #header-extra>
        <n-button
          v-hasPermi="['monitor:cleanup:run']"
          type="warning"
          size="small"
          @click="runAll"
        >
          全部清理
        </n-button>
      </template>
      <n-data-table
        remote
        :columns="targetColumns"
        :data="targets"
        :loading="targetLoading"
        :pagination="false"
        :row-key="(row: CleanupTarget) => row.key!"
        size="small"
      />
      <p class="table-tip">
        修改保留天数后点「保存策略」生效（0 为停用）；每日 04:00 自动按策略清理超期记录；立即清理仅删除超过保留天数的数据。
      </p>
    </n-card>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.cleanup-targets {
  margin-top: 12px;
}

.table-tip {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--ql-text-muted, #999);
  line-height: 1.5;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}

// 行内操作按钮（render 函数内不可用指令组件，用轻量按钮样式）
:global(.ql-inline-btn) {
  padding: 2px 8px;
  font-size: 12px;
  color: var(--ql-primary, #4285f4);
  background: transparent;
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: 4px;
  cursor: pointer;

  &:hover {
    border-color: var(--ql-primary, #4285f4);
  }

  &.danger {
    color: var(--ql-danger, #ef4444);

    &:hover {
      border-color: var(--ql-danger, #ef4444);
    }
  }
}
</style>
