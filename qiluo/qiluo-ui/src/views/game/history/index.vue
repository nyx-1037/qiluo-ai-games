<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { NAlert, NButton, NInput, NModal, NSelect, NSlider, NTag } from 'naive-ui'
import { abandonMatch, gameData, gameErrorText, gameRequest, getReplay, listMatches, type ListedMatch } from '@/api/game'
import type { ApiResponse } from '@/types/api'
import type { AdventureMatch } from '@/types/adventure'
import type { GameReplay } from '@/types/game'
import GameFeedback from '@/components/game/GameFeedback.vue'
import MonopolyIcon from '@/components/game/MonopolyIcon.vue'
import BoardStage from '../BoardStage.vue'
import { dateLabel, eventNames, gameNames, matchPlayPath, replayTimeline, statusNames, useDebouncedQuery, useGamePage, useGameRoute } from '../support'
import '@/styles/game.scss'

const route = useRoute()
const router = useRouter()
const { eligible } = useGameRoute()
const matches = ref<ListedMatch[]>([])
const status = ref('ALL')
const search = ref('')
const query = useDebouncedQuery(search)
const filtered = computed(() => matches.value.filter((match) => (
  (status.value === 'ALL' || match.status === status.value)
  && `${gameNames[match.gameType]} ${match.gameType === 'ADVENTURE' ? match.title : ''} ${match.id}`.toLowerCase().includes(query.value)
)).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)))
const removing = ref<ListedMatch>()
const abandonCommand = ref('')
watch(removing, () => { abandonCommand.value = crypto.randomUUID() })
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
const onThisPage = () => pageActive && eligible.value && route.path.replace(/\/$/, '') === '/game/history'
const { loading, busy, error, success, reload, run } = useGamePage(async (signal) => {
  const response = await listMatches(signal)
  if (!signal.aborted) matches.value = gameData(response)
}, eligible)

async function openReplay(id: string) {
  if (!id || !onThisPage() || document.hidden) return
  const match = matches.value.find((item) => item.id === id)
  if (match?.gameType === 'ADVENTURE') { await router.push(matchPlayPath(match)); return }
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
    if (data.match.gameType === 'MONOPOLY' && data.frames.some((snapshot) => snapshot.monopoly?.tiles.length !== 40 || !snapshot.monopoly.players.length)) throw new Error('大富翁回放缺少完整公开棋盘，请重新加载')
    if (!Array.isArray(data.decisions)) throw new Error('回放缺少策略记录字段，请重新加载')
    replay.value = data
  } catch (e) {
    if (!current.signal.aborted && replayController === current) replayError.value = gameErrorText(e)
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
async function remove() {
  if (!removing.value) return
  const target = removing.value
  const id = target.id
  const ok = await run(async (signal) => {
    const data = target.gameType === 'ADVENTURE'
      ? gameData(await gameRequest.post<ApiResponse<AdventureMatch>>(`/game/adventures/${encodeURIComponent(id)}/abandon`, { commandId: abandonCommand.value, expectedVersion: target.version }, { signal }))
      : gameData(await abandonMatch(id, signal))
    if (!signal.aborted) matches.value = matches.value.map((match) => match.id === id ? data : match)
  }, '对局已放弃')
  if (ok) removing.value = undefined
}
function openQueryReplay() {
  if (!onThisPage() || document.hidden || loading.value) return
  const value = route.query.replay
  const target = typeof value === 'string' ? value : ''
  if (!target) { if (handledQuery) closeReplay(); handledQuery = ''; return }
  if (target === handledQuery) return
  handledQuery = target
  void openReplay(target)
}
function activate() { pageActive = true; openQueryReplay() }
function deactivate() { pageActive = false; closeReplay(); removing.value = undefined; handledQuery = '' }
function visibility() {
  if (document.hidden) { stopPlayback(); cancelReplayRequest(); return }
  if (!onThisPage()) return
  if (replayOpen.value && requestedReplayId.value && !replay.value && !replayError.value) retryReplay()
  else openQueryReplay()
}
watch(speed, () => { if (autoplay.value) nextFrame() })
watch(loading, (value) => { if (!value) openQueryReplay() })
watch(eligible, (value) => { if (!value) { closeReplay(); removing.value = undefined; handledQuery = '' } }, { flush: 'sync' })
watch(() => [route.path, route.query.replay], openQueryReplay, { flush: 'post' })
onMounted(() => { document.addEventListener('visibilitychange', visibility); activate() })
onActivated(activate)
onDeactivated(deactivate)
onBeforeUnmount(() => { deactivate(); document.removeEventListener('visibilitychange', visibility) })
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading"><div><router-link to="/game/plaza" class="ql-back">← 游戏广场</router-link><h1>对局记录</h1><p>继续未完的对局，或者重新发现那一步的精彩。</p></div><n-button :loading="loading" :disabled="busy" @click="reload">刷新记录</n-button></header>
    <div class="ql-section-heading"><n-select v-model:value="status" class="ql-filter-select" aria-label="对局状态" :options="[{ label: '全部状态', value: 'ALL' }, ...Object.entries(statusNames).map(([value, label]) => ({ label, value }))]" /><n-input v-model:value="search" class="ql-search" clearable placeholder="搜索游戏或对局编号" aria-label="搜索对局" /></div>
    <game-feedback :loading="loading" :error="error" :success="success" :empty="!filtered.length" empty-text="没有符合条件的对局。去广场开启第一局吧。" @retry="reload" />
    <div v-if="!loading" class="ql-history-list">
      <article v-for="match in filtered" :key="match.id" class="ql-history-row ql-panel">
        <div class="ql-history-game">
          <span class="ql-game-glyph ql-monopoly-skin"><monopoly-icon v-if="match.gameType === 'MONOPOLY'" kind="house" /><template v-else>{{ match.gameType === 'XIANGQI' ? '象' : match.gameType === 'ADVENTURE' ? '书' : match.gameType === 'GOMOKU' ? '五' : match.gameType === 'DOUDIZHU' ? '牌' : '飞' }}</template></span>
          <div><h3>{{ gameNames[match.gameType] }} <n-tag size="small" :type="match.status === 'PLAYING' ? 'info' : 'default'">{{ statusNames[match.status] }}</n-tag></h3>
            <p class="ql-muted">{{ dateLabel(match.updatedAt) }} · {{ match.gameType === 'ADVENTURE' ? `第 ${match.chapter} / ${match.chapterCount} 章` : `最近 ${match.moves.length} 条动作` }}</p>
            <p class="ql-muted">{{ match.ruleVersion }}</p>
          </div>
        </div>
        <div class="ql-history-summary"><strong>{{ match.result || (match.gameType === 'ADVENTURE' ? match.title : match.status === 'PLAYING' ? '你的搭档在等你' : '对局已归档') }}</strong><p class="ql-muted ql-truncate">编号 {{ match.id }}</p></div>
        <div class="ql-actions">
          <template v-if="match.status === 'PLAYING'"><router-link :to="matchPlayPath(match)" class="ql-link-button">{{ match.gameType === 'ADVENTURE' ? '继续故事 →' : '继续对局 →' }}</router-link><n-button quaternary type="error" :disabled="busy" @click="removing = match">放弃</n-button></template>
          <router-link v-else-if="match.gameType === 'ADVENTURE'" :to="matchPlayPath(match)" class="ql-link-button">阅读存档</router-link>
          <n-button v-else @click="openReplay(match.id)">逐步回放</n-button>
        </div>
      </article>
    </div>
    <n-modal :show="replayOpen" preset="card" title="对局回放" class="ql-game-dialog ql-replay-dialog" @update:show="value => { if (!value) closeReplay(true) }">
      <game-feedback :loading="replayLoading" :error="replayError" :empty="!replay?.events.length" empty-text="这场对局暂无可用的回放事件" @retry="retryReplay" />
      <template v-if="replay && currentFrame && currentEvent">
        <div class="ql-replay-meta"><strong>{{ gameNames[replay.match.gameType] }}</strong><span>{{ replay.match.result || '按已保存事件回放，不重新掷骰或调用模型' }}</span><n-tag v-if="replay.match.simulated" size="small" type="warning">模拟对局 / 模拟策略</n-tag></div>
        <board-stage :key="replay.match.id" :state="currentFrame" :seats="replay.match.seats" :human-seat="replay.match.humanSeat" readonly disabled reduced-motion />
        <div class="ql-replay-current" aria-live="polite"><strong>事件 {{ currentEvent.seq }} · {{ eventNames[currentEvent.eventType] }}</strong><p>{{ currentMove?.text || (currentEvent.eventType === 'SETTINGS' ? '配置已更新，棋盘保持该事件保存的状态。' : '服务端已保存快照') }}</p><p class="ql-muted">规则 {{ currentEvent.ruleVersion }} · 配置 v{{ currentEvent.configVersion }}</p><p v-if="currentMove" class="ql-muted">席位 {{ currentMove.seat + 1 }} · {{ dateLabel(currentMove.createdAt) }} · 来源 {{ currentMove.source || '未记录' }}</p><p v-if="currentEvent.randomEvent?.diceValues?.length">已保存双骰：{{ currentEvent.randomEvent.diceValues.join(' + ') }} 点</p><p v-else-if="currentEvent.randomEvent?.dice != null">已保存随机结果：骰子 {{ currentEvent.randomEvent.dice }} 点</p></div>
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
        <div class="ql-replay-controls"><div class="ql-actions ql-between"><span class="mono">事件 {{ frame + 1 }} / {{ timeline.length }}</span><span class="ql-muted">{{ currentFrame.finished ? '终局快照' : `当前席位 ${currentFrame.turn + 1}` }}</span></div><n-slider :value="frame" :min="0" :max="Math.max(0, timeline.length - 1)" :step="1" :tooltip="false" :disabled="timeline.length < 2" aria-label="回放进度" @update:value="seek" /><div class="ql-actions"><n-button :disabled="frame === 0" @click="seek(frame - 1)">上一步</n-button><n-button type="primary" :disabled="timeline.length < 2" @click="togglePlayback">{{ autoplay ? '暂停' : '自动播放' }}</n-button><n-button :disabled="frame >= timeline.length - 1" @click="seek(frame + 1)">下一步</n-button><n-select v-model:value="speed" class="ql-playback-speed" aria-label="回放速度" :options="[{ label: '0.5×', value: 2400 }, { label: '1×', value: 1200 }, { label: '2×', value: 600 }]" /></div></div>
      </template>
    </n-modal>
    <n-modal :show="!!removing" preset="card" title="放弃这场对局？" class="ql-game-dialog ql-dialog-small" :closable="!busy" :mask-closable="!busy" :close-on-esc="!busy" @update:show="value => { if (!value) removing = undefined }"><p>放弃后不能继续。如果只是暂时离开，不需要放弃对局。</p><p v-if="error" role="alert" class="ql-error-text">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="busy" @click="removing = undefined">保留对局</n-button><n-button type="error" :loading="busy" @click="remove">确认放弃</n-button></div></n-modal>
  </main>
</template>
