<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { NAlert, NButton, NForm, NFormItem, NModal, NSelect, NSwitch, NTag } from 'naive-ui'
import { gameData, gameErrorText, getCatalog, listAgents, listGameModels } from '@/api/game'
import type { GameAgent, GameCatalog, GameModel, GameType, MatchPreferences } from '@/types/game'
import { useGameMatch } from '@/composables/useGameMatch'
import AgentFields from '@/components/game/AgentFields.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import MatchActivity from '@/components/game/MatchActivity.vue'
import WerewolfSidebar from '@/components/game/WerewolfSidebar.vue'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import DesktopHint from '@/components/game/DesktopHint.vue'
import GameRulesCard from '@/components/game/GameRulesCard.vue'
import GameResultOverlay from '@/components/game/GameResultOverlay.vue'
import ModelActivity from '@/components/game/ModelActivity.vue'
import { boardThemeStyle } from '@/components/game/boardThemes'
import { resultOutcome, resultTexts } from '@/components/game/gameResult'
import BoardStage from '../BoardStage.vue'
import { effortOptions, gameNames, isMock, modeNames, textCapabilities, useGameRoute } from '../support'
import '@/styles/game.scss'

const route = useRoute()
const router = useRouter()
const { path: pagePath, value: id, eligible: routeEligible } = useGameRoute('id')
const leaving = ref(false)
const editor = ref(false)
const eligible = computed(() => routeEligible.value && !leaving.value)
const { match, loading, submitting, error, active, elapsed, myTurn, canAct, canConfigure, jobPending, refresh, act, abandon, settings, spectatorPaused, continueSpectating } = useGameMatch(id, eligible, editor)
const root = ref<HTMLElement>()
const full = ref(false)
const immersive = ref(false)
const fullBusy = ref(false)
const fullscreenNote = ref('')
const confirmation = ref<'leave' | 'abandon'>()
const reducedMotion = ref(false)
const models = ref<GameModel[]>([])
const presets = ref<GameAgent[]>([])
const replaceAgents = ref(false)
const agents = ref<{ seat: number; agent: GameAgent }[]>([])
const draft = ref<MatchPreferences>({ mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false })
// 棋盘主题与规则卡都是纯展示偏好，只读取公开目录，不参与任何对局裁决。
const boardTheme = ref(localStorage.getItem('ql-board-theme') ?? 'classic')
const rules = ref<GameCatalog>()
let rulesController: AbortController | undefined
const themedGames = ['GOMOKU', 'XIANGQI', 'GO', 'CHECKERS']
const showThemePicker = computed(() => !!match.value && themedGames.includes(match.value.gameType))
const boardSurface = computed(() => boardThemeStyle(boardTheme.value))
// 结算浮层只呈现已确认结果，可关闭；关闭后仍保留页面内的结果面板与回放入口。
const overlayDismissed = ref(false)
const outcome = computed(() => match.value ? resultOutcome(match.value) : 'draw')
const resultCopy = computed(() => match.value ? resultTexts(match.value) : { title: '', detail: '' })
const showOverlay = computed(() => finished.value && !overlayDismissed.value)
watch(() => match.value?.id, () => { overlayDismissed.value = false })
function startAgain() { if (match.value) void router.push(`/game/detail/${match.value.gameType}`) }
watch(boardTheme, (value) => { localStorage.setItem('ql-board-theme', value) })
async function loadRules(type: GameType) {
  rulesController?.abort()
  const controller = new AbortController()
  rulesController = controller
  rules.value = undefined
  try {
    const catalog = gameData(await getCatalog(type, controller.signal))
    if (!controller.signal.aborted && rulesController === controller) rules.value = catalog
  } catch { /* 规则卡只是辅助信息，读取失败不阻断对局。 */ }
}
const settingsLoading = ref(false)
const settingsError = ref('')
let settingsVersion = 0
let settingsController: AbortController | undefined
let media: MediaQueryList | undefined
let returnFocus: HTMLElement | null = null
let screenGeneration = 0
let listening = false
const phases: Record<string, string> = { QUEUED: '等待执行', ANALYZING: '文本模型分析', DECIDING: '决策模型选择', COMPLETED: '回合完成', FALLBACK: '本地策略接管', CANCELLED: '任务已取消' }
const currentSeat = computed(() => match.value?.seats.find((seat) => seat.seat === match.value?.state.turn))
const finished = computed(() => !!match.value && (match.value.status !== 'PLAYING' || match.value.state.finished))
const resultLabel = computed(() => {
  const value = match.value
  if (!value) return ''
  if (value.status === 'ABANDONED') return '本局已放弃'
  return value.result || (value.state.winner < 0 ? '平局，同样精彩' : `${value.seats.find((seat) => seat.seat === value.state.winner)?.name ?? '获胜席位'} 获胜`)
})
const estatePhases: Record<string, string> = { MANAGEMENT: '资产管理', BUILD_REQUESTS: '建造意向', ROLL: '掷骰', JAIL: '出狱选择', PURCHASE: '购买地契', AUCTION: '公开竞拍', TRADE: '交易响应', DEBT: '债务救援', TRANSFER: '抵押继承' }
const werewolfPhases: Record<string, string> = { NIGHT: '夜晚行动', DISCUSSION: '白天发言', VOTE: '投票放逐', FINISHED: '本局结束' }
const werewolfSteps: Record<string, string> = { WOLF: '狼人袭击', SEER: '预言家查验', WITCH: '女巫用药' }
const decisionLabel = computed(() => {
  const value = match.value
  if (!value) return '回合'
  if (value.gameType === 'MONOPOLY') return estatePhases[value.state.phase] ?? '当前决策'
  if (value.gameType === 'WEREWOLF') {
    const phase = value.state.werewolf?.phase ?? value.state.phase
    const step = value.state.werewolf?.step
    return phase === 'NIGHT' && step ? `夜晚 · ${werewolfSteps[step] ?? step}` : werewolfPhases[phase] ?? '当前决策'
  }
  return '回合'
})
const turnLabel = computed(() => finished.value ? '本局已结束' : !active.value ? '对局已暂停' : loading.value ? '正在同步对局' : error.value ? '等待重新同步' : submitting.value ? '正在确认你的操作' : spectatorPaused.value ? '你已破产 · 等待观战确认' : editor.value ? '回合边界 · 调整设置中' : myTurn.value ? `轮到你了 · ${decisionLabel.value}` : `${currentSeat.value?.name ?? 'AI'} · ${decisionLabel.value}`)
const settingsHint = computed(() => jobPending.value ? '在途任务结束后可修改' : match.value?.canConfigure === false ? match.value.gameType === 'AEROPLANE' ? '请先完成本次飞机移动' : '请先完成当前移动、拍卖、交易或债务结算' : '回合边界可改模式和搭档，设置期间不创建新 AI 任务')
const capabilities = computed(() => replaceAgents.value
  ? textCapabilities(models.value, agents.value.map((seat) => seat.agent))
  : { efforts: [...new Set(models.value.flatMap((model) => model.thinkingType === 'REASONING_EFFORT' ? model.reasoningEfforts ?? [] : []))], thinking: models.value.some((model) => model.thinkingType === 'ENABLE_THINKING') })
const reasoningOptions = computed(() => {
  const options = effortOptions(capabilities.value.efforts)
  return options.some((option) => option.value === draft.value.reasoningEffort) ? options : [...options, { value: draft.value.reasoningEffort, label: `${draft.value.reasoningEffort} · 保留原设置（当前未声明）`, disabled: true }]
})
const settingsValid = computed(() => !replaceAgents.value || agents.value.every(({ agent }) => agent.name.trim().length > 0 && agent.name.trim().length <= 40 && (agent.description ?? '').length <= 500 && Number.isInteger(agent.difficulty) && agent.difficulty >= 1 && agent.difficulty <= 5 && [ ['TEXT', agent.textModelId], ['DECISION', agent.decisionModelId] ].every(([kind, modelId]) => modelId == null || models.value.some((model) => model.id === modelId && model.kind === kind && model.enabled))))
async function loadSettings() {
  settingsController?.abort()
  const controller = new AbortController()
  settingsController = controller
  settingsLoading.value = true
  settingsError.value = ''
  try {
    const [modelList, agentList] = await Promise.all([listGameModels(controller.signal), listAgents(controller.signal)])
    if (!controller.signal.aborted && editor.value && eligible.value) { models.value = gameData(modelList); presets.value = gameData(agentList) }
  } catch (e) { if (!controller.signal.aborted) settingsError.value = gameErrorText(e) }
  finally { if (settingsController === controller) { settingsLoading.value = false; settingsController = undefined } }
}
function openSettings() {
  if (!canConfigure.value || !match.value) return
  settingsVersion = match.value.version
  draft.value = { mode: match.value.mode, reasoningEffort: match.value.reasoningEffort ?? '', thinkingEnabled: match.value.thinkingEnabled }
  replaceAgents.value = false
  agents.value = match.value.seats.filter((seat) => !seat.human).map((seat) => ({ seat: seat.seat, agent: { name: seat.name, avatar: seat.avatar, personality: seat.personality || '均衡稳健', description: '', difficulty: 3, textModelId: null, decisionModelId: null } }))
  editor.value = true
  void loadSettings()
}
function closeSettings() { editor.value = false; settingsController?.abort(); settingsController = undefined; settingsLoading.value = false }
function usePreset(seat: number, agentId: number) {
  const preset = presets.value.find((agent) => agent.id === agentId)
  const target = agents.value.find((item) => item.seat === seat)
  if (preset && target) target.agent = { ...preset }
}
async function saveSettings() {
  if (!canConfigure.value || !settingsValid.value || settingsLoading.value || settingsError.value) return
  if (match.value?.version !== settingsVersion) { settingsError.value = '对局版本已改变，请关闭设置并重新打开后确认。'; return }
  const saved = await settings({ ...draft.value, agents: replaceAgents.value ? agents.value.map(({ agent }) => ({ ...agent, name: agent.name.trim() })) : undefined })
  if (saved) { closeSettings(); fullscreenNote.value = '设置已保存，将用于后续 AI 回合；历史事件保持不变。' }
}
const mediaChange = () => { reducedMotion.value = media?.matches ?? false }
function restoreFocus() { if (eligible.value && returnFocus?.isConnected) returnFocus.focus({ preventScroll: true }) }
function fullChange() {
  const wasFull = full.value
  full.value = document.fullscreenElement === root.value
  if (wasFull && !full.value) restoreFocus()
}
async function toggleFullscreen() {
  const element = root.value
  if (!element || fullBusy.value || !eligible.value) return
  const ticket = screenGeneration
  fullBusy.value = true
  try {
    if (document.fullscreenElement === element) await document.exitFullscreen()
    else if (immersive.value) { immersive.value = false; await nextTick(); restoreFocus() }
    else {
      returnFocus = document.activeElement as HTMLElement | null
      try {
        if (!element.requestFullscreen) throw new Error('不支持原生全屏')
        await element.requestFullscreen()
        if (ticket !== screenGeneration && document.fullscreenElement === element) await document.exitFullscreen()
      } catch {
        if (ticket !== screenGeneration || !eligible.value) return
        immersive.value = true
        fullscreenNote.value = '浏览器不支持原生全屏，已切换页面内沉浸模式。'
        await nextTick()
        if (eligible.value) root.value?.focus()
      }
    }
  } catch { if (eligible.value) fullscreenNote.value = '无法切换全屏，可使用浏览器退出全屏功能。' }
  finally { fullBusy.value = false }
}
const escape = (event: KeyboardEvent) => {
  if (event.key === 'Escape' && immersive.value && !confirmation.value && !editor.value) { immersive.value = false; restoreFocus() }
}
function cleanupScreen() {
  screenGeneration += 1
  confirmation.value = undefined
  closeSettings()
  if (document.fullscreenElement === root.value) void document.exitFullscreen().catch(() => undefined)
  immersive.value = false
  full.value = false
}
async function confirm() {
  if (confirmation.value === 'abandon') { if (await abandon()) confirmation.value = undefined; return }
  leaving.value = true
  cleanupScreen()
  try { await router.push('/game/plaza') }
  catch { fullscreenNote.value = '暂时无法离开，请重试。已完成的操作已保留。' }
  finally { if (route.path === pagePath.value) leaving.value = false }
}
function activateScreen() {
  leaving.value = false
  if (listening) return
  listening = true
  media ??= window.matchMedia('(prefers-reduced-motion: reduce)')
  media.addEventListener('change', mediaChange)
  document.addEventListener('fullscreenchange', fullChange)
  document.addEventListener('keydown', escape)
  document.addEventListener('visibilitychange', settingsVisibility)
}
function settingsVisibility() { if (document.hidden) closeSettings() }
function deactivateScreen() {
  cleanupScreen()
  media?.removeEventListener('change', mediaChange)
  document.removeEventListener('fullscreenchange', fullChange)
  document.removeEventListener('keydown', escape)
  document.removeEventListener('visibilitychange', settingsVisibility)
  returnFocus = null
  listening = false
}
watch(id, () => { cleanupScreen(); fullscreenNote.value = ''; leaving.value = false }, { flush: 'sync' })
watch(routeEligible, (value) => { if (!value) cleanupScreen() }, { flush: 'sync' })
watch(() => match.value?.gameType, (type) => { if (type) void loadRules(type) }, { immediate: true })
onMounted(() => { activateScreen(); mediaChange() })
onActivated(activateScreen)
onDeactivated(deactivateScreen)
onBeforeUnmount(() => { deactivateScreen(); rulesController?.abort() })
</script>

<template>
  <Teleport to="body" :disabled="!immersive">
    <main ref="root" class="ql-game-page ql-match-page" :class="{ 'ql-immersive': immersive, 'ql-reduced-motion': reducedMotion || !active }" tabindex="-1">
      <header class="ql-match-toolbar">
        <div class="ql-match-title"><n-button :disabled="submitting" @click="confirmation = 'leave'">← 离开</n-button><div><h1>{{ match ? gameNames[match.gameType] : '恢复对局' }}</h1><span class="ql-muted">{{ match ? modeNames[match.mode] : '正在同步服务端存档' }}</span></div><n-tag v-if="isMock || match?.simulated" size="small" type="warning">模拟 AI</n-tag></div>
        <div class="ql-actions"><board-theme-picker v-if="showThemePicker" v-model="boardTheme" /><label class="ql-motion-toggle"><n-switch v-model:value="reducedMotion" size="small" aria-label="减少动画" /><span>减少动画</span></label><n-button :loading="fullBusy" @click="toggleFullscreen">{{ full || immersive ? '退出全屏' : '全屏对局' }}</n-button></div>
      </header>
      <desktop-hint />
      <n-alert v-if="fullscreenNote" type="info" closable class="ql-feedback" @close="fullscreenNote = ''">{{ fullscreenNote }}</n-alert>
      <game-feedback :loading="loading && !match" :error="error" @retry="refresh" />
      <template v-if="match">
        <div class="ql-turn-banner" :class="{ 'my-turn': canAct && !finished }" role="status"><span class="ql-status-dot" /><strong>{{ turnLabel }}</strong><span v-if="jobPending" class="ql-muted">{{ phases[match.job?.phase ?? ''] || 'AI 正在思考' }} · {{ Math.max(0, Math.floor(elapsed / 1000)) }}s</span><span v-else class="ql-muted">{{ finished ? match.result || '结果已保存' : '自动保存已开启' }}</span><span class="ql-version mono">v{{ match.version }} · {{ match.ruleVersion }}</span></div>
        <n-alert v-if="spectatorPaused" type="info" class="ql-feedback" title="你已完成本局，其他席位仍在对局中">
          新 AI 任务已暂停；当前在途任务可能完成。继续观战将沿用本局模型配置与个人额度，离开则保留当前存档。
          <div class="ql-actions"><n-button type="primary" :disabled="submitting || !active" @click="continueSpectating">继续观战（可能调用付费模型）</n-button><n-button :disabled="submitting" @click="confirmation = 'leave'">保存并离开</n-button></div>
        </n-alert>
        <n-alert v-if="match.job?.phase === 'FALLBACK'" type="warning" :show-icon="false" class="ql-feedback">本地策略接管 · {{ match.job.message || '当前模型不可用，规则策略会继续对局。' }}<p v-if="match.job.source">实际来源：{{ match.job.source }}</p></n-alert>
        <section v-if="finished" class="ql-result ql-panel" aria-live="polite"><div><span class="ql-eyebrow">对局结束</span><h2>{{ resultLabel }}</h2><p>每一步都已记录。回放可查看公开策略摘要、候选分布与置信度（不是胜率）。</p></div><div class="ql-actions"><router-link class="ql-link-button" :to="{ path: '/game/history', query: { replay: match.id } }">回放与策略摘要</router-link><router-link class="ql-card-start" :to="`/game/detail/${match.gameType}`">再来一局 →</router-link></div></section>
        <div class="ql-match-layout">
          <div class="ql-board-panel ql-panel" :style="boardSurface"><board-stage :key="match.id" :state="match.state" :seats="match.seats" :human-seat="match.humanSeat" :disabled="!canAct" :busy="submitting" :readonly="finished" :reduced-motion="reducedMotion || !active" @action="act" /><game-rules-card v-if="rules" :title="rules.name" :rules="rules.rules" :rule-version="rules.ruleVersion" :players="rules.players" :duration="rules.duration" /><div class="ql-board-footer"><span class="ql-muted">局面、随机结果与胜负均由服务端确认</span><n-button text :loading="loading" :disabled="submitting" @click="refresh">同步状态</n-button></div></div>
          <aside class="ql-sidebar-panel ql-panel"><details class="ql-mobile-activity"><summary>对局席位与最近记录 <span>{{ match.moves.length }} 条 ↓</span></summary><werewolf-sidebar v-if="match.gameType === 'WEREWOLF'" :state="match.state" :seats="match.seats" :human-seat="match.humanSeat" :reduced-motion="reducedMotion || !active" /><match-activity v-else :match="match" :elapsed="elapsed" /></details><div class="ql-desktop-activity"><werewolf-sidebar v-if="match.gameType === 'WEREWOLF'" :state="match.state" :seats="match.seats" :human-seat="match.humanSeat" :reduced-motion="reducedMotion || !active" /><match-activity v-else :match="match" :elapsed="elapsed" /></div><details class="ql-model-activity"><summary>模型活动与动作来源 <span>↓</span></summary><model-activity :match="match" :elapsed="elapsed" /></details><div v-if="!finished" class="ql-sidebar-footer"><n-button :disabled="!canConfigure" @click="openSettings">回合设置</n-button><p class="ql-muted" role="status">{{ settingsHint }}</p><n-button type="error" quaternary :disabled="submitting" @click="confirmation = 'abandon'">放弃本局</n-button><p class="ql-muted">只想暂停？请使用「离开」。</p></div></aside>
        </div>
      </template>
      <n-modal :show="editor" :to="root" preset="card" title="回合边界设置" class="ql-game-dialog" :closable="!submitting" :mask-closable="!submitting" :close-on-esc="!submitting" @update:show="value => { if (!value) closeSettings() }">
        <game-feedback :loading="settingsLoading" :error="settingsError" @retry="loadSettings" />
        <p>此面板暂停新 AI 任务；保存后使用新配置。不能修改在途任务，当前移动、拍卖、交易或债务结算必须先完成。</p>
        <n-form label-placement="top" :disabled="submitting || settingsLoading" @submit.prevent="saveSettings">
          <n-form-item label="模型协作模式"><n-select v-model:value="draft.mode" :to="false" :options="Object.entries(modeNames).map(([value, label]) => ({ value, label }))" /></n-form-item>
          <n-form-item label="重新配置本局所有 AI 席位"><n-switch v-model:value="replaceAgents" /></n-form-item>
          <p v-if="!replaceAgents" class="ql-muted">保留现有席位快照，不提交 agents。原模型编号不在公开对局中；下列等级来自已开放模型声明，不支持所选等级的模型沿用管理员默认。</p>
          <template v-else><n-alert type="warning" class="ql-feedback">这是重新配置，不是原快照回显：描述为空、难度为 3、模型使用管理员默认。请逐席位确认或载入个人智能体；人数不会改变。</n-alert><article v-for="seat in agents" :key="seat.seat" class="ql-seat-config"><h3>席位 {{ seat.seat + 1 }}</h3><n-select v-if="presets.length" :to="false" placeholder="载入个人智能体" :options="presets.filter(agent => agent.id != null).map(agent => ({ label: agent.name, value: agent.id! }))" @update:value="usePreset(seat.seat, $event)" /><agent-fields v-model="seat.agent" :models="models" :mode="draft.mode" :disabled="submitting" compact /></article></template>
          <n-form-item v-if="draft.mode !== 'DECISION_ONLY'" label="推理强度（仅对声明支持的模型生效）"><n-select v-model:value="draft.reasoningEffort" :to="false" :options="reasoningOptions" /></n-form-item>
          <n-form-item v-if="draft.mode !== 'DECISION_ONLY' && (capabilities.thinking || draft.thinkingEnabled)" label="启用思考（仅 ENABLE_THINKING 模型）"><n-switch v-model:value="draft.thinkingEnabled" /></n-form-item>
          <p v-if="error" class="ql-error-text" role="alert">{{ error }} <n-button text :disabled="submitting" @click="refresh">同步状态</n-button></p><p v-if="!settingsValid" class="ql-error-text">请检查名称、难度与已下线模型。</p>
          <div class="ql-actions ql-end"><n-button :disabled="submitting" @click="closeSettings">取消</n-button><n-button type="primary" attr-type="submit" :loading="submitting" :disabled="!canConfigure || settingsLoading || !!settingsError || !settingsValid">保存回合设置</n-button></div>
        </n-form>
      </n-modal>
      <game-result-overlay :show="showOverlay" :outcome="outcome" :title="resultCopy.title" :detail="resultCopy.detail" :reduced-motion="reducedMotion || !active" @close="overlayDismissed = true" @again="startAgain" />
      <n-modal :show="!!confirmation" :to="root" preset="card" class="ql-game-dialog ql-dialog-small" :title="confirmation === 'abandon' ? '确认放弃本局？' : '暂时离开对局？'" :mask-closable="!submitting" :closable="!submitting" :close-on-esc="!submitting" @update:show="value => { if (!value) confirmation = undefined }"><p>{{ confirmation === 'abandon' ? '放弃后无法继续，当前对局将作为已放弃记录保存。此操作不可撤销。' : '已完成动作会保留。离开后不再请求下一 AI 回合，当前在途回合可能完成；可从游戏广场继续。' }}</p><p v-if="error" class="ql-error-text" role="alert">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="submitting" @click="confirmation = undefined">留在对局</n-button><n-button :type="confirmation === 'abandon' ? 'error' : 'primary'" :loading="submitting" @click="confirm">{{ confirmation === 'abandon' ? '确认放弃' : '保存并离开' }}</n-button></div></n-modal>
    </main>
  </Teleport>
</template>
