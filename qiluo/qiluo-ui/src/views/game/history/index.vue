<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { NAlert, NButton, NInput, NModal, NPagination, NRadioButton, NRadioGroup, NSelect, NSlider, NTag } from 'naive-ui'
import { abandonMatch, gameData, gameErrorText, getReplay, listCatalog } from '@/api/game'
import type { GameCatalog, GameReplay } from '@/types/game'
import type { HistoryRow, StatsBucket } from '@/types/lobby'
import type { HistoryFilterState, HistoryResult } from '@/composables/useHistory'
import GameFeedback from '@/components/game/GameFeedback.vue'
import GeoScape from '@/components/game/GeoScape.vue'
import BoardStage from '../BoardStage.vue'
import { useHistory } from '@/composables/useHistory'
import { useSettingsStore } from '@/stores/settings'
import {
  arenaNames, dateLabel, endReasonNames, eventNames, formatDuration, formatWinRate, matchPlayPath, matchSourceNames,
  outcomeGlyphs, outcomeNames, replayTimeline, signedNumber, statusNames, unratedReasonNames, useDebouncedQuery, useGameRoute,
} from '../support'
import '@/styles/game.scss'

const route = useRoute()
const router = useRouter()
const settingsStore = useSettingsStore()
const { eligible } = useGameRoute()
const history = useHistory({ eligible })
const {
  filters, page, pageSize, rows, total, loading, error, activeFilters, stats, statsLoading, statsError,
  load, loadStats, setGame, setResult, setArena, setKeyword, setPage, clearAll, applyQuery, retry, retryStats,
} = history

/* ---------- 游戏筛选：名称全部来自目录，不在前端写死 ---------- */
const catalog = ref<GameCatalog[]>([])
const catalogError = ref('')
const gameOptions = computed(() => [{ label: '全部游戏', value: 'ALL' }, ...catalog.value.map((game) => ({ label: game.name, value: game.type }))])

async function loadCatalog() {
  if (catalog.value.length) return
  catalogError.value = ''
  try {
    catalog.value = gameData(await listCatalog())
  } catch (errorValue) {
    catalogError.value = gameErrorText(errorValue)
  }
}

/* ---------- 筛选与地址栏 ---------- */
const resultOptions = [
  { label: '全部结果', value: 'ALL' },
  { label: '进行中', value: 'PLAYING' },
  { label: '胜', value: 'WIN' },
  { label: '负', value: 'LOSS' },
  { label: '和', value: 'DRAW' },
  { label: '未完成', value: 'UNFINISHED' },
]
const onGameFilter = (value: string | number) => setGame(value as HistoryFilterState['gameType'])
const onResultFilter = (value: string | number) => setResult(value as HistoryResult)
const search = ref('')
const debouncedSearch = useDebouncedQuery(search)
watch(debouncedSearch, () => setKeyword(search.value.trim()))

function writeQuery() {
  const query: Record<string, string> = {}
  const current = filters.value
  if (current.gameType !== 'ALL') query.game = current.gameType
  if (current.result !== 'ALL') query.result = current.result
  if (current.arena !== 'ALL') query.arena = current.arena
  if (current.keyword.trim()) query.keyword = current.keyword.trim()
  if (page.value > 1) query.page = String(page.value)
  if (typeof route.query.replay === 'string' && route.query.replay) query.replay = route.query.replay
  void router.replace({ path: route.path, query }).catch(() => undefined)
}
watch([() => filters.value, page], writeQuery, { deep: true })

function clearFilters() {
  search.value = ''
  clearAll()
}

/* ---------- 战绩条 ---------- */
const statsMode = ref<'solo' | 'multi'>('solo')
const activeBucket = computed<StatsBucket | null>(() => {
  const value = stats.value
  if (!value) return null
  const gameType = filters.value.gameType
  if (gameType === 'ADVENTURE') return null
  if (gameType !== 'ALL') {
    return value.games.find((game) => game.gameType === gameType)?.[statsMode.value] ?? null
  }
  return value[statsMode.value]
})
const statsScope = computed(() => {
  const gameType = filters.value.gameType
  if (gameType === 'ALL') return '全部游戏'
  if (gameType === 'ADVENTURE') return '该游戏不写战绩统计'
  return stats.value?.games.find((game) => game.gameType === gameType)?.gameName ?? '所选游戏'
})

/* ---------- 列表行文案 ---------- */
const resultLabel = (row: HistoryRow) => {
  if (!row.outcome) return row.status === 'PLAYING' ? '进行中' : statusNames[row.status]
  return `${outcomeNames[row.outcome]}${row.endReason && row.endReason !== 'NORMAL' ? ` · ${endReasonNames[row.endReason]}` : ''}`
}
const opponentText = (row: HistoryRow) => {
  if (row.gameType === 'ADVENTURE') return row.title ?? row.gameName
  if (row.arena === 'SOLO') return '对 AI'
  if (!row.opponents.length) return row.opponentCount > 0 ? `${row.opponentCount} 名真人` : '没有其他真人'
  const suffix = row.opponentCount > row.opponents.length ? ` 等 ${row.opponentCount} 人` : ''
  return `对 ${row.opponents.join('、')}${suffix}`
}
const seatText = (row: HistoryRow) => {
  if (row.gameType === 'ADVENTURE') return `第 ${row.chapter ?? 1} 章`
  const seat = row.mySeat != null && row.seatCount != null ? `第 ${row.mySeat + 1} 席 / 共 ${row.seatCount} 席` : ''
  const moves = row.moveCount != null ? `${row.moveCount} 手` : ''
  return [seat, moves].filter(Boolean).join(' · ')
}
const ratingText = (row: HistoryRow) => {
  if (row.rated === true && row.ratingDelta != null) return `天梯计分 ${signedNumber(row.ratingDelta)}${row.ratingAfter != null ? `（${row.ratingAfter}）` : ''}`
  if (row.rated === false) return `不计分${row.unratedReason ? ` · ${unratedReasonNames[row.unratedReason]}` : ''}`
  return ''
}
const canAbandon = (row: HistoryRow) => row.status === 'PLAYING' && row.arena === 'SOLO' && row.gameType !== 'ADVENTURE'
const canReplay = (row: HistoryRow) => row.gameType !== 'ADVENTURE' && row.replayable && row.status !== 'PLAYING'

/* ---------- 放弃（仅人机进行中） ---------- */
const removing = ref<HistoryRow | null>(null)
const abandonBusy = ref(false)
const actionError = ref('')
async function remove() {
  if (!removing.value || abandonBusy.value) return
  const row = removing.value
  abandonBusy.value = true
  actionError.value = ''
  try {
    gameData(await abandonMatch(row.id))
    removing.value = null
    await Promise.all([load(), loadStats()])
  } catch (errorValue) {
    actionError.value = gameErrorText(errorValue)
  } finally {
    abandonBusy.value = false
  }
}

/* ---------- 回放（沿用既有弹窗与冲突检查，仅数据源改为摘要） ---------- */
const replay = ref<GameReplay>()
const replayOpen = ref(false)
const replayLoading = ref(false)
const replayError = ref('')
const requestedReplayId = ref('')
const frame = ref(0)
const autoplay = ref(false)
const speed = ref(1200)
let playback: ReturnType<typeof setTimeout> | undefined
let replayController: AbortController | undefined
let pageActive = false
let handledQuery = ''
const currentFrame = computed(() => replay.value?.frames[frame.value])
const timeline = computed(() => replay.value ? replayTimeline(replay.value) : [])
/** 播放按钮文案：播放中显示“播放中”，暂停在中途显示“继续播放”，停在结尾显示“重新播放”。 */
const playbackLabel = computed(() => {
  if (autoplay.value) return '播放中'
  if (timeline.value.length > 1 && frame.value >= timeline.value.length - 1) return '重新播放'
  return frame.value > 0 ? '继续播放' : '自动播放'
})
/** 回放状态：让手动暂停在界面与读屏上都有明确反馈。 */
const playbackState = computed(() => {
  if (!timeline.value.length) return ''
  if (autoplay.value) return '播放中'
  if (frame.value >= timeline.value.length - 1) return '已到结尾'
  return frame.value > 0 ? '已暂停' : '待播放'
})
const currentEvent = computed(() => timeline.value[frame.value])
const currentMove = computed(() => currentEvent.value?.move)
const decisionMap = computed(() => new Map((replay.value?.decisions ?? []).map((decision) => [decision.seq, decision.detail])))
const currentDecision = computed(() => currentEvent.value ? decisionMap.value.get(currentEvent.value.seq) : undefined)
const answers = computed(() => [
  { key: 'text', label: '文本策略', answer: currentDecision.value?.text },
  { key: 'decision', label: '决策选择', answer: currentDecision.value?.decision },
].filter((item) => item.answer))
const percent = (value?: number) => value != null && Number.isFinite(value) && value >= 0 && value <= 1 ? `${(value * 100).toFixed(1)}%` : '未提供'
const decisionEvents = computed(() => timeline.value.filter((event) => decisionMap.value.has(event.seq)))
const replayGameName = computed(() => {
  const id = replay.value?.match.id
  return id ? rows.value.find((row) => row.id === id)?.gameName ?? '' : ''
})
const onThisPage = () => pageActive && eligible.value && route.path.replace(/\/$/, '') === '/game/history'

async function openReplay(id: string) {
  if (!id || !onThisPage() || document.hidden) return
  const row = rows.value.find((item) => item.id === id)
  if (!row) return
  if (row.gameType === 'ADVENTURE') { await router.push(matchPlayPath(row)); return }
  if (!canReplay(row)) return
  stopPlayback()
  replayController?.abort()
  const current = new AbortController()
  replayController = current
  requestedReplayId.value = id
  replayOpen.value = true
  replayLoading.value = true
  replayError.value = ''
  replay.value = undefined
  frame.value = 0
  try {
    const data = gameData(await getReplay(id, current.signal))
    if (current.signal.aborted || replayController !== current || !onThisPage()) return
    if (data.match.id !== id) throw new Error('回放编号不一致，请重新加载')
    if (data.match.status === 'PLAYING') throw new Error('进行中的对局暂不可回放，请返回记录继续对局')
    replayTimeline(data)
    if (data.frames.some((snapshot) => snapshot.type !== data.match.gameType)) throw new Error('回放快照类型不一致，请重新加载')
    if (!Array.isArray(data.decisions)) throw new Error('回放缺少策略记录字段，请重新加载')
    replay.value = data
  } catch (errorValue) {
    if (!current.signal.aborted && replayController === current) replayError.value = gameErrorText(errorValue)
  } finally {
    if (replayController === current) { replayLoading.value = false; replayController = undefined }
  }
}
function retryReplay() { void openReplay(requestedReplayId.value) }
function stopPlayback() { autoplay.value = false; clearTimeout(playback); playback = undefined }
function nextFrame() {
  clearTimeout(playback)
  if (!autoplay.value || !replay.value || document.hidden || !onThisPage() || !replayOpen.value) return
  if (frame.value >= timeline.value.length - 1) { stopPlayback(); return }
  playback = setTimeout(() => {
    if (!onThisPage() || document.hidden || !replayOpen.value) { stopPlayback(); return }
    frame.value += 1
    nextFrame()
  }, speed.value)
}
function togglePlayback() {
  if (autoplay.value) { stopPlayback(); return }
  if (!timeline.value.length || document.hidden || !onThisPage()) return
  if (frame.value === timeline.value.length - 1) frame.value = 0
  autoplay.value = true
  nextFrame()
}
/** 手动暂停：立即停止计时器并保留当前帧，可随时继续或逐步查看。 */
function pausePlayback() { stopPlayback() }
/** 回放打开时空格键切换播放/暂停；按钮、滑块与输入控件保持各自键盘语义。 */
function replayKeydown(event: KeyboardEvent) {
  if (event.key !== ' ' || event.defaultPrevented || !replayOpen.value) return
  const target = event.target instanceof Element ? event.target : null
  if (target?.closest('button, a, input, textarea, select, [role="slider"], [contenteditable="true"]')) return
  if (replayLoading.value || replayError.value || timeline.value.length < 2) return
  event.preventDefault()
  togglePlayback()
}
function seek(value: number) {
  stopPlayback()
  frame.value = Math.max(0, Math.min(Math.round(value), Math.max(0, timeline.value.length - 1)))
}
function cancelReplayRequest() {
  replayController?.abort()
  replayController = undefined
  replayLoading.value = false
}
function closeReplay(removeQuery = false) {
  stopPlayback()
  cancelReplayRequest()
  replayOpen.value = false
  requestedReplayId.value = ''
  if (removeQuery && onThisPage() && route.query.replay) {
    const nextQuery = { ...route.query }
    delete nextQuery.replay
    void router.replace({ query: nextQuery }).catch(() => undefined)
  }
}
function openQueryReplay() {
  if (!onThisPage() || document.hidden || loading.value) return
  const value = route.query.replay
  const target = typeof value === 'string' ? value : ''
  if (!target) { if (handledQuery) closeReplay(); handledQuery = ''; return }
  // 摘要行未就绪时不能消费 ?replay=：否则 handledQuery 会记住一个从未打开的目标。
  if (!rows.value.length) return
  if (target === handledQuery) return
  handledQuery = target
  void openReplay(target)
}
function activate() { pageActive = true; openQueryReplay() }
function deactivate() { pageActive = false; closeReplay(); removing.value = null; handledQuery = '' }
function visibility() {
  if (document.hidden) { stopPlayback(); cancelReplayRequest(); return }
  if (!onThisPage()) return
  if (replayOpen.value && requestedReplayId.value && !replay.value && !replayError.value) retryReplay()
  else openQueryReplay()
}
watch(speed, () => { if (autoplay.value) nextFrame() })
watch(loading, (value) => { if (!value) openQueryReplay() })
watch(eligible, (value) => { if (!value) { closeReplay(); removing.value = null; handledQuery = '' } }, { flush: 'sync' })
watch(() => [route.path, route.query.replay], openQueryReplay, { flush: 'post' })

/* ---------- 首屏 ---------- */
const initialized = ref(false)
const initializing = ref(true)
async function initialize() {
  if (initialized.value || !eligible.value) return
  initialized.value = true
  try {
    await loadCatalog()
    applyQuery(route.query, [...catalog.value.map((game) => game.type), 'ADVENTURE'])
    search.value = filters.value.keyword
    await Promise.all([load(), loadStats()])
  } finally {
    initializing.value = false
  }
}
watch(eligible, (value) => { if (value) void initialize() })
onMounted(() => {
  document.addEventListener('visibilitychange', visibility)
  window.addEventListener('keydown', replayKeydown)
  activate()
  void initialize()
})
onActivated(activate)
onDeactivated(deactivate)
onBeforeUnmount(() => { deactivate(); document.removeEventListener('visibilitychange', visibility); window.removeEventListener('keydown', replayKeydown) })
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading">
      <div><router-link to="/game/plaza" class="ql-back">← 游戏广场</router-link><h1>对局记录</h1><p>继续未完的对局，或者重新发现那一步的精彩。</p></div>
      <n-button :loading="loading" @click="load">刷新记录</n-button>
    </header>

    <div class="ql-history-filters">
      <n-select :value="filters.gameType" class="ql-filter-select" aria-label="按游戏筛选" :options="gameOptions" @update:value="onGameFilter" />
      <n-select :value="filters.result" class="ql-filter-select" aria-label="按结果筛选" :options="resultOptions" @update:value="onResultFilter" />
      <n-radio-group :value="filters.arena" aria-label="按模式筛选" @update:value="value => setArena(value === 'SOLO' || value === 'MULTI' ? value : 'ALL')">
        <n-radio-button value="ALL">全部模式</n-radio-button>
        <n-radio-button value="SOLO">人机</n-radio-button>
        <n-radio-button value="MULTI">联机</n-radio-button>
      </n-radio-group>
      <n-input v-model:value="search" class="ql-search" clearable placeholder="搜索游戏、对手或对局编号" aria-label="搜索对局" />
      <n-button v-if="activeFilters" text type="primary" @click="clearFilters">清除筛选</n-button>
    </div>
    <p v-if="catalogError" class="ql-muted" role="status">游戏目录暂时无法加载，筛选仅显示全部游戏。<n-button text @click="loadCatalog">重试</n-button></p>

    <section class="ql-history-stats ql-panel" aria-label="我的战绩">
      <div class="ql-section-heading">
        <div class="ql-actions">
          <n-radio-group :value="statsMode" aria-label="统计口径" @update:value="value => statsMode = value === 'multi' ? 'multi' : 'solo'">
            <n-radio-button value="solo">人机</n-radio-button>
            <n-radio-button value="multi">联机</n-radio-button>
          </n-radio-group>
          <span class="ql-muted">范围：{{ statsScope }}</span>
        </div>
        <span v-if="statsLoading" class="ql-muted" role="status">统计加载中…</span>
      </div>
      <p v-if="statsError" class="ql-muted" role="status">战绩统计暂时无法加载。<n-button text @click="retryStats">重试</n-button></p>
      <template v-else-if="activeBucket">
        <div class="ql-metric-grid">
          <div class="ql-metric ql-panel"><strong>{{ activeBucket.played }}</strong><span>总场次</span></div>
          <div class="ql-metric ql-panel"><strong>{{ activeBucket.wins }}</strong><span>胜</span></div>
          <div class="ql-metric ql-panel"><strong>{{ activeBucket.losses }}</strong><span>负</span></div>
          <div class="ql-metric ql-panel"><strong>{{ activeBucket.draws }}</strong><span>和</span></div>
        </div>
        <p class="ql-muted">胜率 {{ formatWinRate(activeBucket.winRate) }} · 未完成 {{ activeBucket.unfinished }}</p>
      </template>
      <p v-else-if="filters.gameType === 'ADVENTURE'" class="ql-muted">该游戏只出现在对局列表，不写战绩统计。</p>
      <details v-if="!statsError && stats?.games.length" class="ql-history-stats-detail">
        <summary>各游戏战绩</summary>
        <div class="ql-data-scroll">
          <table class="ql-data-table">
            <thead><tr><th>游戏</th><th>人机场次</th><th>人机胜率</th><th>联机场次</th><th>联机胜率</th></tr></thead>
            <tbody>
              <tr v-for="game in stats.games" :key="game.gameType">
                <td><button type="button" class="ql-text-link" @click="setGame(game.gameType)">{{ game.gameName }}</button></td>
                <td>{{ game.solo.played }}</td>
                <td>{{ formatWinRate(game.solo.winRate) }}</td>
                <td>{{ game.multi.played }}</td>
                <td>{{ formatWinRate(game.multi.winRate) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </details>
    </section>

    <game-feedback
      :loading="loading || initializing" :error="error" :empty="!error && !loading && !initializing && !rows.length"
      :empty-text="activeFilters ? '没有符合筛选条件的对局。' : '你还没有对局记录。去广场开一局，或到大厅找人对战。'"
      @retry="retry"
    >
      <div class="ql-actions ql-history-empty">
        <template v-if="activeFilters"><n-button type="primary" @click="clearFilters">清除筛选</n-button></template>
        <template v-else><router-link class="ql-link-button" to="/game/plaza">去游戏广场</router-link><router-link class="ql-link-button" to="/game/lobby">去联机大厅</router-link></template>
      </div>
    </game-feedback>
    <div v-if="error" class="ql-actions ql-history-error-actions">
      <router-link class="ql-link-button" to="/game/plaza">返回游戏广场</router-link>
      <router-link class="ql-link-button" to="/game/lobby">去联机大厅</router-link>
    </div>

    <div v-if="!loading && !initializing && !error && rows.length" class="ql-history-list">
      <article v-for="row in rows" :key="row.id" class="ql-history-row ql-panel">
        <div class="ql-history-game">
          <span class="ql-game-glyph" aria-hidden="true">{{ row.gameName.slice(0, 1) }}</span>
          <div>
            <h3>
              {{ row.gameName }}
              <n-tag v-if="row.variantLabel" size="small">{{ row.variantLabel }}</n-tag>
              <n-tag v-if="row.gameType !== 'ADVENTURE'" size="small" :type="row.arena === 'MULTI' ? 'info' : 'default'">{{ arenaNames[row.arena] }}</n-tag>
              <n-tag v-if="row.leftEarly" size="small" type="warning">中途离场</n-tag>
              <n-tag v-if="row.source" size="small">{{ matchSourceNames[row.source] }}</n-tag>
            </h3>
            <p class="ql-muted">{{ dateLabel(row.updatedAt) }} · {{ formatDuration(row.durationMs) }}</p>
            <p class="ql-muted">{{ seatText(row) }}</p>
          </div>
        </div>
        <div class="ql-history-summary">
          <strong>
            <span v-if="row.outcome" aria-hidden="true">{{ outcomeGlyphs[row.outcome] }}</span>
            {{ resultLabel(row) }}
          </strong>
          <p class="ql-muted ql-truncate">{{ opponentText(row) }}</p>
          <p v-if="ratingText(row)" class="ql-muted">{{ ratingText(row) }}</p>
          <p v-else-if="row.status !== 'PLAYING'" class="ql-muted">{{ statusNames[row.status] }}</p>
        </div>
        <div class="ql-actions">
          <template v-if="row.status === 'PLAYING'">
            <router-link :to="matchPlayPath(row)" class="ql-link-button">{{ row.gameType === 'ADVENTURE' ? '继续故事 →' : '继续对局 →' }}</router-link>
            <n-button v-if="canAbandon(row)" quaternary type="error" @click="removing = row">放弃</n-button>
          </template>
          <router-link v-else-if="row.gameType === 'ADVENTURE'" :to="matchPlayPath(row)" class="ql-link-button">阅读存档</router-link>
          <n-button v-else-if="canReplay(row)" @click="openReplay(row.id)">逐步回放</n-button>
        </div>
      </article>
    </div>
    <n-pagination
      v-if="!loading && !initializing && total > pageSize" :page="page" :item-count="total" :page-size="pageSize"
      :page-slot="5" class="ql-history-pagination" @update:page="setPage"
    />

    <footer class="ql-footnote"><span>只保留最近 90 天的对局记录，战绩统计不受影响。</span><span>共 {{ total }} 局</span></footer>

    <n-modal :show="replayOpen" preset="card" title="对局回放" class="ql-game-dialog ql-replay-dialog" @update:show="value => { if (!value) closeReplay(true) }">
      <game-feedback :loading="replayLoading" :error="replayError" :empty="!replay?.events.length" empty-text="这场对局暂无可用的回放事件" @retry="retryReplay" />
      <template v-if="replay && currentFrame && currentEvent">
        <div class="ql-replay-meta"><strong>{{ replayGameName || replay.match.gameType }}</strong><span>{{ replay.match.result || '按已保存事件回放，不重新掷骰或调用模型' }}</span><n-tag v-if="replay.match.simulated" size="small" type="warning">模拟对局 / 模拟策略</n-tag></div>
        <div class="ql-replay-board ql-board-skin" :data-board-theme="settingsStore.boardTheme">
          <geo-scape variant="history" />
          <board-stage :key="replay.match.id" :state="currentFrame" :seats="replay.match.seats" :human-seat="replay.match.humanSeat" :theme="settingsStore.boardTheme" readonly disabled reduced-motion />
        </div>
        <div class="ql-replay-current" aria-live="polite"><strong>事件 {{ currentEvent.seq }}</strong><p>{{ currentMove?.text || (currentEvent.eventType === 'SETTINGS' ? '配置已更新，棋盘保持该事件保存的状态。' : '服务端已保存快照') }}</p><p class="ql-muted">规则 {{ currentEvent.ruleVersion }} · 配置 v{{ currentEvent.configVersion }}</p><p v-if="currentMove" class="ql-muted">席位 {{ currentMove.seat + 1 }} · {{ dateLabel(currentMove.createdAt) }} · 来源 {{ currentMove.source || '未记录' }}</p><p v-if="currentEvent.randomEvent?.diceValues?.length">已保存双骰：{{ currentEvent.randomEvent.diceValues.join(' + ') }} 点</p><p v-else-if="currentEvent.randomEvent?.dice != null">已保存随机结果：骰子 {{ currentEvent.randomEvent.dice }} 点</p></div>
        <section class="ql-panel ql-panel-body ql-decision-panel" aria-label="结束后策略摘要">
          <h3>结束后策略摘要</h3><n-alert type="info" :show-icon="false" class="ql-feedback">仅展示公开摘要、候选选择分布与模型置信度；它们不是胜率，也不是私有思考链。</n-alert>
          <p v-if="!currentDecision" class="ql-muted">当前事件没有模型策略记录（开局、设置、玩家动作或规则直达均可能没有记录）。</p>
          <template v-else><p v-if="currentDecision.textFailure" class="ql-error-text">{{ currentDecision.textFailure }}</p><p v-if="currentDecision.decisionFailure" class="ql-error-text">{{ currentDecision.decisionFailure }}</p><p v-if="!answers.length" class="ql-muted">本事件未记录模型摘要或分布。</p>
            <article v-for="item in answers" :key="item.key" class="ql-decision-answer"><h3>{{ item.label }} · 选择 {{ item.answer?.actionId }}</h3><p>{{ item.answer?.summary || '未提供公开摘要' }}</p><p>模型置信度：{{ percent(item.answer?.confidence) }}</p><h4>候选选择分布</h4><ul v-if="item.answer?.probabilities" class="ql-probabilities"><li v-for="(probability, candidate) in item.answer.probabilities" :key="candidate"><span>{{ candidate }}</span><progress :value="probability" :max="1" :aria-label="`${candidate} 候选选择概率`" /><span>{{ percent(probability) }}</span></li></ul><p v-else class="ql-muted">未提供候选选择分布</p></article>
            <details v-if="currentDecision.candidates?.length"><summary>已校验候选动作</summary><ul><li v-for="candidate in currentDecision.candidates" :key="candidate.id"><strong>{{ candidate.id }}</strong> <code>{{ JSON.stringify(candidate.action) }}</code></li></ul></details>
          </template>
          <details v-if="decisionEvents.length" class="ql-replay-timeline"><summary>全局策略记录 · {{ decisionEvents.length }} 条</summary><ol class="ql-move-list"><li v-for="event in decisionEvents" :key="event.seq"><button type="button" class="ql-timeline-step" @click="seek(event.frameIndex)"><span>事件 {{ event.seq }}</span><span>{{ decisionMap.get(event.seq)?.text?.summary || decisionMap.get(event.seq)?.decision?.summary || '查看候选、置信度或接管原因' }}</span></button></li></ol></details>
        </section>
        <details class="ql-replay-timeline" open><summary>完整事件时间线 · {{ timeline.length }} 条</summary><ol class="ql-move-list"><li v-for="event in timeline" :key="event.seq"><button type="button" class="ql-timeline-step" :class="{ selected: event.frameIndex === frame }" :aria-current="event.frameIndex === frame ? 'step' : undefined" @click="seek(event.frameIndex)"><span class="ql-move-number">{{ event.seq }}</span><span><strong>{{ eventNames[event.eventType] }}</strong><span class="ql-timeline-text">{{ event.move?.text || `配置 v${event.configVersion}` }}</span><span class="ql-muted">{{ event.ruleVersion }} · 配置 v{{ event.configVersion }}</span></span></button></li></ol></details>
        <div class="ql-replay-controls"><div class="ql-actions ql-between"><span class="mono">事件 {{ frame + 1 }} / {{ timeline.length }}</span><span class="ql-replay-state" role="status" aria-live="polite"><span class="ql-replay-state__dot" :class="{ playing: autoplay }" aria-hidden="true" />{{ playbackState }} · {{ currentFrame.finished ? '终局快照' : `当前席位 ${currentFrame.turn + 1}` }}</span></div><n-slider :value="frame" :min="0" :max="Math.max(0, timeline.length - 1)" :step="1" :tooltip="false" :disabled="timeline.length < 2" aria-label="回放进度" @update:value="seek" /><div class="ql-actions"><n-button :disabled="frame === 0" @click="seek(frame - 1)">上一步</n-button><n-button type="primary" data-action="play" :disabled="timeline.length < 2 || autoplay" @click="togglePlayback">{{ playbackLabel }}</n-button><n-button data-action="pause" :disabled="!autoplay" @click="pausePlayback">暂停</n-button><n-button :disabled="frame >= timeline.length - 1" @click="seek(frame + 1)">下一步</n-button><n-select v-model:value="speed" class="ql-playback-speed" aria-label="回放速度" :options="[{ label: '0.5×', value: 2400 }, { label: '1×', value: 1200 }, { label: '2×', value: 600 }]" /></div><p class="ql-replay-hint ql-muted">空格键可手动播放 / 暂停；拖动进度或点击时间线会立即暂停自动播放。</p></div>
      </template>
    </n-modal>

    <n-modal :show="!!removing" preset="card" title="放弃这场对局？" class="ql-game-dialog ql-dialog-small" :closable="!abandonBusy" :mask-closable="!abandonBusy" :close-on-esc="!abandonBusy" @update:show="value => { if (!value) removing = null }"><p>放弃后不能继续。如果只是暂时离开，不需要放弃对局。</p><p v-if="actionError" role="alert" class="ql-error-text">{{ actionError }}</p><div class="ql-actions ql-end"><n-button :disabled="abandonBusy" @click="removing = null">保留对局</n-button><n-button type="error" :loading="abandonBusy" @click="remove">确认放弃</n-button></div></n-modal>
  </main>
</template>

<style scoped>
.ql-history-filters { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-bottom: 16px; }
.ql-history-stats { padding: 16px; margin-bottom: 16px; display: grid; gap: 12px; }
.ql-history-stats .ql-metric-grid { margin-bottom: 0; }
.ql-history-stats-detail summary { min-height: 44px; padding: 8px 0; cursor: pointer; font-weight: 600; }
.ql-history-empty { justify-content: center; margin-top: 12px; }
.ql-history-error-actions { justify-content: center; margin-top: 8px; }
.ql-history-pagination { justify-content: center; margin-top: 12px; }
.ql-replay-state { display: inline-flex; align-items: center; gap: 6px; font-size: 11px; color: var(--ql-text-secondary); }
.ql-replay-state__dot { width: 7px; height: 7px; border-radius: 50%; background: var(--ql-border); flex: 0 0 7px; }
.ql-replay-state__dot.playing { background: var(--ql-primary); animation: ql-replay-pulse 1.2s ease-in-out infinite; }
.ql-replay-hint { margin: 0 !important; font-size: 11px; text-align: center; }
.ql-reduced-motion .ql-replay-state__dot.playing, html.ql-reduced-motion .ql-replay-state__dot.playing { animation: none; }
@keyframes ql-replay-pulse { 50% { opacity: .35; } }
</style>
