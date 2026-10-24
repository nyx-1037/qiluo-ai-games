<script setup lang="ts">
// 数据大屏：运营级统计（需 system:screen:list 权限，菜单在系统管理下）
// 契约：GET /dashboard/screen → ScreenStats（登录趋势/操作分布/在线数/文件/用户/角色/公告/库表体量）
// 图表按需引入经 useEcharts（echarts/core），配色取 getChartPalette 并随明暗主题与配色组联动
import { getScreenStats } from '@/api/dashboard'
import { useAppStore } from '@/stores/app'
import { useSettingsStore } from '@/stores/settings'
import { getChartPalette, getThemeTokens } from '@/theme/presets'
import { useEcharts } from '@/composables/useEcharts'
import { formatTime } from '@/utils/format'
import {
  PeopleOutline,
  ShieldCheckmarkOutline,
  MegaphoneOutline,
  WifiOutline,
  ServerOutline,
  LayersOutline,
  RefreshOutline,
} from '@vicons/ionicons5'
import type { ScreenStats } from '@/types/api'

defineOptions({ name: 'Screen' })

const appStore = useAppStore()
const settingsStore = useSettingsStore()
const loading = ref(true)
const stats = ref<ScreenStats>({})
const updatedAt = ref('')

async function load() {
  loading.value = true
  try {
    const res = await getScreenStats()
    stats.value = res.data ?? {}
    updatedAt.value = formatTime(Date.now())
  } catch {
    // 错误提示已由响应拦截器统一弹出；图表区回落到空态
    stats.value = {}
  } finally {
    loading.value = false
  }
}

onMounted(load)

function formatSize(bytes?: number): string {
  if (!bytes || bytes <= 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB'] as const
  let value = bytes
  let i = 0
  while (value >= 1024 && i < units.length - 1) {
    value /= 1024
    i += 1
  }
  const unit = units[i] ?? 'B'
  return `${value >= 100 || i === 0 ? Math.round(value) : value.toFixed(1)} ${unit}`
}

// ---- 统计卡 ----
const statCards = computed(() => {
  const mask = (v: string | number) => (loading.value ? '--' : String(v))
  return [
    { label: '用户总数', value: mask(stats.value.userCount ?? 0), icon: PeopleOutline },
    { label: '角色总数', value: mask(stats.value.roleCount ?? 0), icon: ShieldCheckmarkOutline },
    { label: '公告总数', value: mask(stats.value.noticeCount ?? 0), icon: MegaphoneOutline },
    { label: '在线用户', value: mask(stats.value.onlineCount ?? 0), icon: WifiOutline },
    { label: '库表数量', value: mask(stats.value.tableCount ?? 0), icon: LayersOutline },
    { label: '库表总大小', value: mask(formatSize(stats.value.tableTotalSize)), icon: ServerOutline },
  ]
})

// ---- 主题相关颜色（跟随明暗切换 × 配色预设 × 自定义配色组） ----
function palette(): string[] {
  return getChartPalette(
    settingsStore.themePreset,
    appStore.isDark,
    {
      primary: settingsStore.customPrimary,
      success: settingsStore.customSuccess,
      warning: settingsStore.customWarning,
      info: settingsStore.customInfo,
    },
  )
}
function mutedColor(): string {
  return getThemeTokens(
    settingsStore.themePreset,
    appStore.isDark,
    {
      primary: settingsStore.customPrimary,
      success: settingsStore.customSuccess,
      warning: settingsStore.customWarning,
      info: settingsStore.customInfo,
    },
  ).text3
}
function borderColor(): string {
  return getThemeTokens(
    settingsStore.themePreset,
    appStore.isDark,
    {
      primary: settingsStore.customPrimary,
      success: settingsStore.customSuccess,
      warning: settingsStore.customWarning,
      info: settingsStore.customInfo,
    },
  ).border
}

// ---- 图表：近14日登录趋势折线（通栏） + 操作类型饼图 + 存储类型环形 ----
const trendEmpty = computed(() => (stats.value.loginTrend ?? []).length === 0)
const { elRef: trendEl } = useEcharts(() => {
  const list = stats.value.loginTrend ?? []
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 44, right: 20, top: 18, bottom: 28 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: list.map((i) => i.date.slice(5)),
      axisLine: { lineStyle: { color: borderColor() } },
      axisTick: { show: false },
      axisLabel: { color: mutedColor(), fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: mutedColor(), fontSize: 11 },
      splitLine: { lineStyle: { color: borderColor() } },
    },
    series: [
      {
        name: '登录次数',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        data: list.map((i) => i.count),
        areaStyle: { opacity: 0.08 },
      },
    ],
  }
})

const operEmpty = computed(() => (stats.value.operTypeDist ?? []).length === 0)
const { elRef: operEl } = useEcharts(() => {
  const list = stats.value.operTypeDist ?? []
  return {
    color: palette(),
    tooltip: { trigger: 'item', formatter: '{b}: {c} 次（{d}%）' },
    legend: {
      bottom: 0,
      type: 'scroll',
      textStyle: { color: mutedColor(), fontSize: 11 },
      pageTextStyle: { color: mutedColor() },
    },
    series: [
      {
        name: '操作类型',
        type: 'pie',
        radius: '58%',
        center: ['50%', '44%'],
        data: list.map((i) => ({ name: i.name, value: i.value })),
        label: { color: mutedColor(), fontSize: 11 },
        labelLine: { lineStyle: { color: borderColor() } },
      },
    ],
  }
})

const fileStats = computed(() => stats.value.fileStats ?? [])
const fileEmpty = computed(() => fileStats.value.length === 0)
const STORAGE_LABELS: Record<string, string> = {
  local: '本地存储',
  aliyun: '阿里云 OSS',
  tencent: '腾讯云 COS',
  minio: 'MinIO',
}
const { elRef: fileEl } = useEcharts(() => {
  const list = fileStats.value
  return {
    color: palette(),
    tooltip: { trigger: 'item', formatter: '{b}: {c} 个（{d}%）' },
    legend: {
      bottom: 0,
      type: 'scroll',
      textStyle: { color: mutedColor(), fontSize: 11 },
      pageTextStyle: { color: mutedColor() },
    },
    series: [
      {
        name: '存储类型',
        type: 'pie',
        radius: ['42%', '60%'],
        center: ['50%', '44%'],
        itemStyle: { borderRadius: 4, borderWidth: 2, borderColor: 'transparent' },
        data: list.map((f) => ({ name: STORAGE_LABELS[f.fileType ?? ''] ?? f.fileType, value: f.count ?? 0 })),
        label: { show: false },
      },
    ],
  }
})
</script>

<template>
  <div class="screen">
    <div class="screen-head">
      <div>
        <h2 class="screen-title">数据大屏</h2>
        <p v-if="updatedAt" class="screen-sub mono">更新于 {{ updatedAt }}</p>
      </div>
      <n-button size="small" quaternary :loading="loading" @click="load">
        <template #icon><n-icon :component="RefreshOutline" :size="16" /></template>
        刷新
      </n-button>
    </div>

    <!-- 统计卡：lg 4 列 / sm 2 列 -->
    <section class="stats-grid">
      <n-card v-for="card in statCards" :key="card.label" class="ql-card stat-card" :bordered="true">
        <div class="stat">
          <div class="stat-top">
            <span class="stat-icon"><n-icon :component="card.icon" :size="20" style="color: var(--ql-primary)" /></span>
            <span class="stat-label">{{ card.label }}</span>
          </div>
          <span class="stat-value mono">{{ card.value }}</span>
        </div>
      </n-card>
    </section>

    <!-- 图表区：折线通栏 + 饼图/环形并排 -->
    <section class="charts-grid">
      <n-card class="ql-card chart-card chart-wide" :bordered="true">
        <template #header><span class="chart-title">近14日登录趋势</span></template>
        <div v-if="loading" class="chart chart-empty"><n-spin size="small" /></div>
        <div v-else-if="!trendEmpty" ref="trendEl" class="chart chart-line" />
        <div v-else class="chart chart-empty"><n-empty description="暂无数据" /></div>
      </n-card>

      <n-card class="ql-card chart-card" :bordered="true">
        <template #header><span class="chart-title">操作类型分布（近30天）</span></template>
        <div v-if="loading" class="chart chart-empty"><n-spin size="small" /></div>
        <div v-else-if="!operEmpty" ref="operEl" class="chart" />
        <div v-else class="chart chart-empty"><n-empty description="暂无数据" /></div>
      </n-card>

      <n-card class="ql-card chart-card" :bordered="true">
        <template #header><span class="chart-title">存储类型分布</span></template>
        <div v-if="loading" class="chart chart-empty"><n-spin size="small" /></div>
        <div v-else-if="!fileEmpty" ref="fileEl" class="chart" />
        <div v-else class="chart chart-empty"><n-empty description="暂无数据" /></div>
      </n-card>
    </section>
  </div>
</template>

<style lang="scss" scoped>
.screen {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.screen-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.screen-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--ql-text);
}

.screen-sub {
  margin: 2px 0 0;
  font-size: 11px;
  color: var(--ql-text-muted);
}

.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

// ---- 栅格：sm 单列 / md 双列 / lg 统计卡 4 列 ----
.stats-grid,
.charts-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 12px;
}

@media (min-width: 640px) {
  .stats-grid,
  .charts-grid {
    grid-template-columns: repeat(2, 1fr);
  }

  .chart-wide {
    grid-column: span 2;
  }
}

@media (min-width: 1024px) {
  .stats-grid {
    grid-template-columns: repeat(4, 1fr);
  }
}

// ---- 统计卡（扁平：边框分隔，无阴影） ----
.stat-card {
  :deep(.n-card__content) {
    padding: 14px 16px;
  }
}

.stat {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.stat-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

// 装饰图标容器：主色淡化色块，扁平无阴影
.stat-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: var(--ql-radius, 8px);
  background: var(--ql-accent, #dbeafe);
}

.stat-label {
  font-size: 12px;
  color: var(--ql-text-muted);
}

.stat-value {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--ql-text);
}

// ---- 图表卡 ----
.chart-card {
  :deep(.n-card__content) {
    padding: 8px 16px 12px;
  }
}

.chart-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ql-text);
}

.chart {
  width: 100%;
  height: 250px;
}

.chart-line {
  height: 270px;
}

.chart-empty {
  display: flex;
  align-items: center;
  justify-content: center;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
