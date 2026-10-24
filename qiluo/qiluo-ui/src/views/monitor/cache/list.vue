<script setup lang="ts">
import { NSpace } from 'naive-ui'
import { TrashOutline } from '@vicons/ionicons5'
import {
  getCacheNames,
  getCacheKeys,
  getCacheValue,
  clearCacheName,
  clearCacheKey,
  clearCacheAll,
} from '@/api/system'
import type { SysCache } from '@/types/api'

defineOptions({ name: 'CacheList' })

// ============ 左：缓存名称列表 ============
const namesLoading = ref(false)
const cacheNames = ref<SysCache[]>([])
const selectedName = ref<string | null>(null)

async function loadNames() {
  namesLoading.value = true
  try {
    const res = await getCacheNames()
    cacheNames.value = res.data ?? []
    selectedName.value = null
    keys.value = []
    cacheValue.value = null
  } finally {
    namesLoading.value = false
  }
}

async function selectName(name: string) {
  selectedName.value = name
  cacheValue.value = null
  await loadKeys()
}

// ============ 右：键列表与键值 ============
const keysLoading = ref(false)
const keys = ref<string[]>([])
const keyFilter = ref('')
const cacheValue = ref<SysCache | null>(null)
const showValue = ref(false)

const filteredKeys = computed(() =>
  keyFilter.value ? keys.value.filter((k) => k.includes(keyFilter.value)) : keys.value,
)

async function loadKeys() {
  if (!selectedName.value) return
  keysLoading.value = true
  try {
    const res = await getCacheKeys(selectedName.value)
    keys.value = res.data ?? []
  } finally {
    keysLoading.value = false
  }
}

async function viewValue(cacheKey: string) {
  if (!selectedName.value) return
  const res = await getCacheValue(selectedName.value, cacheKey)
  cacheValue.value = res.data ?? null
  showValue.value = true
}

// ============ 清理操作 ============
function handleClearName(name: string) {
  window.$dialog?.warning({
    title: '清理确认',
    content: `确定清理缓存「${name}」下的全部键吗？`,
    positiveText: '清理',
    negativeText: '取消',
    onPositiveClick: async () => {
      await clearCacheName(name)
      window.$message?.success('清理成功')
      await loadNames()
      if (selectedName.value === name) {
        selectedName.value = null
        keys.value = []
      }
    },
  })
}

function handleClearKey(cacheKey: string) {
  window.$dialog?.warning({
    title: '清理确认',
    content: `确定清理键「${cacheKey}」吗？`,
    positiveText: '清理',
    negativeText: '取消',
    onPositiveClick: async () => {
      await clearCacheKey(cacheKey)
      window.$message?.success('清理成功')
      await loadKeys()
    },
  })
}

function handleClearAll() {
  window.$dialog?.warning({
    title: '清空确认',
    content: '确定清空全部缓存吗？可能导致在线用户全部下线，需重新登录。',
    positiveText: '清空全部',
    negativeText: '取消',
    onPositiveClick: async () => {
      await clearCacheAll()
      window.$message?.success('缓存已全部清空')
      loadNames()
    },
  })
}

const nameColumns = [
  { title: '缓存名称', key: 'cacheName', render: (r: SysCache) => h('span', { class: 'mono' }, r.cacheName ?? '-') },
  { title: '备注', key: 'remark', render: (r: SysCache) => r.remark || '-' },
  {
    title: '',
    key: 'action',
    width: 70,
    render: (r: SysCache) =>
      h(
        NButton,
        { size: 'tiny', quaternary: true, type: 'error', onClick: () => handleClearName(r.cacheName ?? '') },
        { default: () => '清理' },
      ),
  },
]

onMounted(loadNames)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <template #header>
        缓存管理
        <n-button size="tiny" quaternary type="error" style="margin-left: 12px" @click="handleClearAll">
          <template #icon><n-icon :component="TrashOutline" :size="14" /></template>
          清空全部缓存
        </n-button>
      </template>
      <div class="cache-layout">
        <div class="cache-names">
          <n-data-table
            :columns="nameColumns"
            :data="cacheNames"
            :loading="namesLoading"
            :row-key="(r: SysCache) => r.cacheName ?? ''"
            :row-class-name="(r: SysCache) => (selectedName === r.cacheName ? 'row-selected' : '')"
            :row-props="(r: SysCache) => ({ style: 'cursor: pointer', onClick: () => selectName(r.cacheName ?? '') })"
            size="small"
            :max-height="480"
          />
        </div>
        <div class="cache-keys">
          <n-space align="center" size="small" class="keys-toolbar">
            <span class="mono">{{ selectedName ?? '（请选择左侧缓存名称）' }}</span>
            <n-input
              v-model:value="keyFilter"
              size="small"
              placeholder="过滤键名"
              clearable
              style="width: 180px"
              :disabled="!selectedName"
            />
          </n-space>
          <n-spin :show="keysLoading">
            <div class="keys-box">
              <div
                v-for="k in filteredKeys"
                :key="k"
                class="key-item"
              >
                <span class="mono key-text" @click="viewValue(k)">{{ k }}</span>
                <n-space size="small">
                  <n-button size="tiny" quaternary type="primary" @click="viewValue(k)">查看</n-button>
                  <n-button size="tiny" quaternary type="error" @click="handleClearKey(k)">清理</n-button>
                </n-space>
              </div>
              <n-empty
                v-if="selectedName && !keysLoading && !filteredKeys.length"
                description="该缓存下暂无键"
                style="margin-top: 48px"
              />
              <n-empty
                v-if="!selectedName"
                description="请选择左侧缓存名称查看键列表"
                style="margin-top: 48px"
              />
            </div>
          </n-spin>
        </div>
      </div>
    </n-card>

    <!-- 键值预览 -->
    <n-modal v-model:show="showValue" preset="card" title="缓存内容" style="width: 640px">
      <n-descriptions v-if="cacheValue" :column="1" size="small" label-placement="left" bordered>
        <n-descriptions-item label="缓存名称">
          <span class="mono">{{ cacheValue.cacheName }}</span>
        </n-descriptions-item>
        <n-descriptions-item label="缓存键名">
          <span class="mono">{{ cacheValue.cacheKey }}</span>
        </n-descriptions-item>
        <n-descriptions-item label="缓存内容">
          <pre class="pre-box mono">{{ cacheValue.cacheValue || '-' }}</pre>
        </n-descriptions-item>
      </n-descriptions>
    </n-modal>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.cache-layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}

.cache-names {
  width: 46%;
  flex-shrink: 0;
}

.cache-keys {
  flex: 1;
  min-width: 0;
}

.keys-toolbar {
  margin-bottom: 8px;
}

.keys-box {
  max-height: 480px;
  overflow: auto;
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius, 8px);
  padding: 4px 0;
}

.key-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 12px;

  &:hover {
    background: rgba(66, 133, 244, 0.06);
  }
}

.key-text {
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-selected {
  background-color: rgba(66, 133, 244, 0.08);
}

.pre-box {
  margin: 0;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
