<script setup lang="ts">
// 首页：面向全部登录用户的中性概览——欢迎横幅 + 通知公告（含已读跟踪）+ 文件存储概览。
// 后台管理敏感数据（登录趋势/操作日志/在线数）已移至「系统管理 → 数据大屏」（system:screen:list 权限）。
// 契约：GET /dashboard/home → { fileStats, unreadNoticeCount }；GET /dashboard/notices → { list, unread }
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import { DocumentTextOutline, ServerOutline, HardwareChipOutline, NotificationsOutline, RefreshOutline } from '@vicons/ionicons5'
import { getHomeStats, getHomeNotices, readNotice, readAllNotices } from '@/api/dashboard'
import { useAppStore } from '@/stores/app'
import { useSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import { useSiteStore } from '@/stores/site'
import { getThemeTokens } from '@/theme/presets'
import { useEcharts } from '@/composables/useEcharts'
import { formatTime } from '@/utils/format'
import type { HomeNotice, HomeStats } from '@/types/api'

marked.use({ gfm: true, breaks: true })

defineOptions({ name: 'Dashboard' })

const appStore = useAppStore()
const settingsStore = useSettingsStore()
const userStore = useUserStore()
const siteStore = useSiteStore()

// ---------- 欢迎横幅 ----------
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '早上好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const displayName = computed(() => userStore.userInfo?.nickName || userStore.userInfo?.userName || '')
const today = new Date().toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' })

// ---------- 数据加载 ----------
const loading = ref(true)
const stats = ref<HomeStats>({})
const notices = ref<HomeNotice[]>([])
const unread = ref(0)

async function load() {
  loading.value = true
  try {
    const [statsRes, noticesRes] = await Promise.all([getHomeStats(), getHomeNotices()])
    stats.value = statsRes.data ?? {}
    notices.value = noticesRes.data?.list ?? []
    unread.value = noticesRes.data?.unread ?? 0
  } catch {
    // 错误提示已由响应拦截器统一弹出；各区块回落空态
    stats.value = {}
    notices.value = []
    unread.value = 0
  } finally {
    loading.value = false
  }
}

onMounted(load)

// ---------- 文件存储概览（中性数据） ----------
const fileStats = computed(() => stats.value.fileStats ?? [])
const fileCount = computed(() => fileStats.value.reduce((sum, f) => sum + (f.count ?? 0), 0))
const fileTotalSize = computed(() => fileStats.value.reduce((sum, f) => sum + (f.totalSize ?? 0), 0))
const storageTypeCount = computed(() => new Set(fileStats.value.map((f) => f.fileType)).size)

function formatSize(bytes: number): string {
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

const STORAGE_LABELS: Record<string, string> = {
  local: '本地存储',
  aliyun: '阿里云 OSS',
  tencent: '腾讯云 COS',
  minio: 'MinIO',
}
function storageLabel(fileType: string): string {
  return STORAGE_LABELS[fileType] ?? fileType
}

const fileCards = computed(() => {
  const mask = (v: string) => (loading.value ? '--' : v)
  return [
    { label: '文件总数', value: mask(String(fileCount.value)), icon: DocumentTextOutline },
    { label: '文件总容量', value: mask(formatSize(fileTotalSize.value)), icon: ServerOutline },
    { label: '存储类型', value: mask(String(storageTypeCount.value)), icon: HardwareChipOutline },
  ]
})

// ---------- 主题相关颜色（跟随明暗切换 × 配色预设 × 自定义配色组） ----------
function themeTokens() {
  return getThemeTokens(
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
function palette(): string[] {
  return [...themeTokens().chart]
}
function mutedColor(): string {
  return themeTokens().text3
}
function textColor(): string {
  return themeTokens().text2
}

// 存储类型环形图（唯一保留的图表：中性数据）
const fileEmpty = computed(() => fileStats.value.length === 0)
const { elRef: fileEl } = useEcharts(() => {
  const list = fileStats.value
  return {
    color: palette(),
    title: {
      text: String(fileCount.value),
      subtext: '文件总数',
      left: 'center',
      top: '32%',
      itemGap: 4,
      textStyle: { fontSize: 20, fontWeight: 700, color: textColor() },
      subtextStyle: { fontSize: 11, color: mutedColor() },
    },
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
        data: list.map((f) => ({ name: storageLabel(f.fileType ?? ''), value: f.count ?? 0 })),
        label: { show: false },
      },
    ],
  }
})

// ---------- 公告：查看详情即标记已读 ----------
const showNotice = ref(false)
const activeNotice = ref<HomeNotice | null>(null)
const noticeHtml = computed(() => {
  const content = activeNotice.value?.noticeContent
  if (!content) return ''
  const html = marked.parse(content) as string
  return DOMPurify.sanitize(html)
})

async function openNotice(notice: HomeNotice) {
  activeNotice.value = notice
  showNotice.value = true
  if (!notice.readFlag) {
    notice.readFlag = true
    unread.value = Math.max(0, unread.value - 1)
    await readNotice(notice.noticeId)
  }
}

const markingAll = ref(false)
async function handleReadAll() {
  markingAll.value = true
  try {
    await readAllNotices()
    notices.value.forEach((n) => {
      n.readFlag = true
    })
    unread.value = 0
    window.$message?.success('已全部标记为已读')
  } finally {
    markingAll.value = false
  }
}

function noticeTypeName(type: string): string {
  return type === '1' ? '通知' : '公告'
}
</script>

<template>
  <div class="home">
    <!-- 欢迎横幅：站点名 + 问候 + 日期（hero 渐变随主题联动） -->
    <section class="hero">
      <div class="hero-text">
        <h2 class="hero-title">{{ greeting }}{{ displayName ? '，' + displayName : '' }}</h2>
        <p class="hero-sub">欢迎回到 {{ siteStore.siteName }}，今天{{ today }}，祝工作顺利。</p>
      </div>
    </section>

    <div class="home-grid">
      <!-- 通知公告（含已读跟踪） -->
      <n-card class="ql-card notice-card" :bordered="true">
        <template #header>
          <span class="card-title">
            <n-icon :component="NotificationsOutline" :size="16" style="vertical-align: -2px; margin-right: 4px" />
            通知公告
            <n-badge v-if="unread > 0" :value="unread" :max="99" style="margin-left: 6px" />
          </span>
        </template>
        <template #header-extra>
          <n-space size="small">
            <n-button size="tiny" quaternary :loading="markingAll" :disabled="unread === 0" @click="handleReadAll">
              全部已读
            </n-button>
            <n-button size="tiny" quaternary :loading="loading" @click="load">
              <template #icon><n-icon :component="RefreshOutline" :size="14" /></template>
            </n-button>
          </n-space>
        </template>

        <n-spin :show="loading" size="small">
          <div v-if="notices.length" class="notice-list">
            <div
              v-for="notice in notices"
              :key="notice.noticeId"
              class="notice-item"
              @click="openNotice(notice)"
            >
              <span class="notice-dot" :class="{ unread: !notice.readFlag }" />
              <n-tag size="small" :bordered="false" :type="notice.noticeType === '1' ? 'warning' : 'success'">
                {{ noticeTypeName(notice.noticeType) }}
              </n-tag>
              <span class="notice-title" :class="{ unread: !notice.readFlag }">{{ notice.noticeTitle }}</span>
              <span class="notice-time mono">{{ formatTime(notice.createTime, 'MM-DD HH:mm') }}</span>
            </div>
          </div>
          <n-empty v-else description="暂无公告" style="padding: 24px 0" />
        </n-spin>
      </n-card>

      <!-- 文件存储概览 -->
      <n-card class="ql-card" :bordered="true">
        <template #header><span class="card-title">文件存储概览</span></template>
        <div class="file-cards">
          <div v-for="card in fileCards" :key="card.label" class="file-stat">
            <span class="file-stat-icon"><n-icon :component="card.icon" :size="18" style="color: var(--ql-primary)" /></span>
            <div class="file-stat-body">
              <span class="file-stat-label">{{ card.label }}</span>
              <span class="file-stat-value mono">{{ card.value }}</span>
            </div>
          </div>
        </div>
        <div v-if="loading" class="chart chart-empty"><n-spin size="small" /></div>
        <div v-else-if="!fileEmpty" ref="fileEl" class="chart" />
        <div v-else class="chart chart-empty"><n-empty description="暂无文件数据" /></div>
      </n-card>
    </div>

    <!-- 公告详情：Markdown 渲染（marked + DOMPurify 消毒），打开即标记已读 -->
    <n-modal v-model:show="showNotice" preset="card" style="width: 640px" :title="activeNotice?.noticeTitle ?? '公告详情'">
      <div class="notice-meta">
        <n-tag size="small" :bordered="false" :type="activeNotice?.noticeType === '1' ? 'warning' : 'success'">
          {{ noticeTypeName(activeNotice?.noticeType ?? '2') }}
        </n-tag>
        <span class="notice-meta-time mono">{{ formatTime(activeNotice?.createTime) }}</span>
      </div>
      <div class="notice-content ql-markdown" v-html="noticeHtml" />
    </n-modal>
  </div>
</template>

<style lang="scss" scoped>
.home {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

// hero：主题渐变横幅（--ql-hero-from/to 随预设/明暗联动）
.hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 24px;
  border-radius: var(--ql-radius);
  background: linear-gradient(120deg, var(--ql-hero-from), var(--ql-hero-to));
}

.hero-title {
  margin: 0 0 6px;
  font-size: 20px;
  font-weight: 700;
  color: var(--ql-accent-foreground, #fff);
}

.hero-sub {
  margin: 0;
  font-size: 13px;
  color: var(--ql-accent-foreground, #fff);
  opacity: 0.8;
}

.home-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 12px;

  @media (min-width: 900px) {
    grid-template-columns: 5fr 4fr;
  }
}

.card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ql-text);
}

.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

// ---- 公告列表 ----
.notice-list {
  display: flex;
  flex-direction: column;
}

.notice-item {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 9px 4px;
  cursor: pointer;
  border-bottom: 1px solid var(--ql-border);
  transition: background-color 0.15s ease;

  &:last-child {
    border-bottom: none;
  }

  &:hover {
    background: var(--ql-bg-muted);
  }
}

// 已读圆点：未读主色实心，已读置灰
.notice-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--ql-border);
  flex-shrink: 0;

  &.unread {
    background: var(--ql-primary);
  }
}

.notice-title {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  color: var(--ql-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;

  &.unread {
    color: var(--ql-text);
    font-weight: 600;
  }
}

.notice-time {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--ql-text-muted);
}

.notice-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.notice-meta-time {
  font-size: 12px;
  color: var(--ql-text-muted);
}

.notice-content {
  max-height: 55vh;
  overflow-y: auto;
  font-size: 14px;
  line-height: 1.7;
  color: var(--ql-text);

  // Markdown 渲染基础排版（v-html 内容不带 scope 属性，需 :deep 穿透）
  :deep(p) {
    margin: 0 0 10px;
  }

  :deep(ul),
  :deep(ol) {
    margin: 0 0 10px;
    padding-left: 20px;
  }

  :deep(h1),
  :deep(h2),
  :deep(h3),
  :deep(h4) {
    margin: 14px 0 8px;
    font-size: 15px;
  }

  :deep(a) {
    color: var(--ql-primary);
  }

  :deep(code) {
    padding: 1px 5px;
    border-radius: 4px;
    background: var(--ql-bg-muted);
    font-size: 13px;
    font-family: 'JetBrains Mono', monospace;
  }

  :deep(pre) {
    padding: 12px;
    border-radius: 6px;
    background: var(--ql-bg-muted);
    overflow-x: auto;
  }

  :deep(blockquote) {
    margin: 0 0 10px;
    padding: 4px 12px;
    border-left: 3px solid var(--ql-primary);
    background: var(--ql-bg-muted);
    color: var(--ql-text-secondary);
  }

  :deep(img) {
    max-width: 100%;
  }
}

// ---- 文件存储概览 ----
.file-cards {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
  margin-bottom: 8px;
}

.file-stat {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
}

.file-stat-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: var(--ql-radius);
  background: var(--ql-accent);
  flex-shrink: 0;
}

.file-stat-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.file-stat-label {
  font-size: 11px;
  color: var(--ql-text-muted);
}

.file-stat-value {
  font-size: 15px;
  font-weight: 700;
  color: var(--ql-text);
}

.chart {
  width: 100%;
  height: 230px;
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
