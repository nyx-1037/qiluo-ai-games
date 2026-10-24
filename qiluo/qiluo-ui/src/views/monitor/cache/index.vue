<script setup lang="ts">
import { getCacheInfo } from '@/api/system'
import type { CacheInfo } from '@/types/api'

defineOptions({ name: 'CacheMonitor' })

const loading = ref(false)
const cacheData = ref<CacheInfo>({})

// info 中重点展示的字段（不存在时自动隐藏）
const infoKeys = [
  'redis_version',
  'redis_mode',
  'connected_clients',
  'used_memory_human',
  'total_system_memory_human',
  'maxmemory_human',
  'uptime_in_days',
  'aof_enabled',
  'rdb_last_bgsave_status',
]

const infoItems = computed(() => {
  const info = cacheData.value.info ?? {}
  return infoKeys
    .filter((k) => info[k] !== undefined)
    .map((k) => ({ key: k, value: String(info[k]) }))
})

// commandStats：name（命令）+ value（如 calls=15,usec=21,...）
const commandStats = computed(() => {
  const list = cacheData.value.commandStats ?? []
  return list.map((s, i) => ({
    index: i,
    name: s.name ?? '-',
    value: s.value ?? '-',
    calls: /calls=(\d+)/.exec(s.value ?? '')?.[1] ?? '-',
  }))
})

const statColumns = [
  { title: '命令', key: 'name', width: 220, render: (r: { name: string }) => h('span', { class: 'mono' }, r.name) },
  { title: '调用次数', key: 'calls', width: 120 },
  {
    title: '统计信息',
    key: 'value',
    render: (r: { value: string }) => h('span', { class: 'mono' }, r.value),
  },
]

async function loadInfo() {
  loading.value = true
  try {
    const res = await getCacheInfo()
    cacheData.value = res.data ?? {}
  } finally {
    loading.value = false
  }
}

onMounted(loadInfo)
</script>

<template>
  <div class="page">
    <n-spin :show="loading">
      <n-grid :cols="3" :x-gap="16" :y-gap="16">
        <n-gi>
          <n-card class="ql-card">
            <n-statistic label="当前 Key 总数（dbSize）">
              <n-number-animation :from="0" :to="cacheData.dbSize ?? 0" show-separator />
            </n-statistic>
          </n-card>
        </n-gi>
        <n-gi :span="2">
          <n-card class="ql-card" title="Redis 基本信息">
            <n-descriptions :column="2" size="small" label-placement="left" bordered>
              <n-descriptions-item v-for="item in infoItems" :key="item.key" :label="item.key">
                <span class="mono">{{ item.value }}</span>
              </n-descriptions-item>
            </n-descriptions>
          </n-card>
        </n-gi>
        <n-gi :span="3">
          <n-card class="ql-card" title="命令统计（CommandStats）">
            <n-data-table
              :columns="statColumns"
              :data="commandStats"
              :row-key="(r: { index: number }) => r.index"
              size="small"
              :max-height="420"
            />
          </n-card>
        </n-gi>
      </n-grid>
    </n-spin>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
