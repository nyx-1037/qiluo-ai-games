<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { NAlert, NButton, NForm, NFormItem, NSelect, NSwitch, NTag } from 'naive-ui'
import { createMatch, gameData, getCatalog, listAgents, listGameModels } from '@/api/game'
import type { AiMode, CreateMatch, GameAgent, GameCatalog, GameModel, GameType } from '@/types/game'
import AgentFields from '@/components/game/AgentFields.vue'
import AgentAvatar from '@/components/game/AgentAvatar.vue'
import GameArtwork from '@/components/game/GameArtwork.vue'
import MonopolyCity from '@/components/game/MonopolyCity.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import { BOARD_THEMES } from '@/components/game/boardThemes'
import { useSettingsStore } from '@/stores/settings'
import { sampleAgents, usableAgents } from '../agentPool'
import { effortOptions, isMock, modeNames, textCapabilities, useGamePage, useGameRoute } from '../support'
import '@/styles/game.scss'

const router = useRouter()
const settingsStore = useSettingsStore()
const boardTheme = computed({
  get: () => settingsStore.boardTheme,
  set: (value) => settingsStore.changeSetting('boardTheme', value),
})
const backdropOpacity = computed({
  get: () => settingsStore.backdropOpacity,
  set: (value: number) => settingsStore.changeSetting('backdropOpacity', value),
})
const boardThemeDescription = computed(() => BOARD_THEMES.find((item) => item.key === boardTheme.value)?.description ?? '')
const { value: routeType, eligible } = useGameRoute('gameType')
const gameType = computed(() => routeType.value.toUpperCase())
const catalog = ref<GameCatalog & { type: GameType }>()
const models = ref<GameModel[]>([])
const savedAgents = ref<GameAgent[]>([])
const seats = ref<{ key: string; agent: GameAgent }[]>([])
const randomAgents = ref(false)
const randomPool = computed(() => usableAgents(savedAgents.value, models.value))
const canRandom = computed(() => randomPool.value.length >= seats.value.length)
const mode = ref<AiMode>('HYBRID')
const variant = ref('')
const firstPlayer = ref<CreateMatch['firstPlayer']>('HUMAN')
const reasoningEffort = ref('')
const thinkingEnabled = ref(false)
const pending = ref<CreateMatch>()
const boardTypes = ['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI', 'GO', 'CHECKERS', 'WEREWOLF']
const makeSeat = (number: number) => ({ key: crypto.randomUUID(), agent: { name: `AI 搭档 ${number}`, avatar: 'orbit', personality: '均衡稳健', description: '', difficulty: 3, textModelId: null, decisionModelId: null } satisfies GameAgent })
/** 狼人杀人数由变体决定；其余游戏沿用目录声明的席位区间。 */
const seatsForVariant = (metadata: GameCatalog, value: string) => {
  if (metadata.type !== 'WEREWOLF') return metadata.type === 'MONOPOLY' ? metadata.maxAi : metadata.minAi
  const players = Number(value)
  return Number.isInteger(players) && players > 1 ? players - 1 : metadata.minAi
}
watch(gameType, () => {
  catalog.value = undefined
  seats.value = []
  pending.value = undefined
  mode.value = 'HYBRID'
  variant.value = ''
  firstPlayer.value = 'HUMAN'
  reasoningEffort.value = ''
  thinkingEnabled.value = false
  randomAgents.value = false
}, { flush: 'sync' })
const { loading, busy, error, reload, run } = useGamePage(async (signal) => {
  const type = gameType.value
  if (!boardTypes.includes(type)) throw new Error('暂不支持这款游戏，请返回游戏广场')
  const [game, options, agents] = await Promise.all([getCatalog(type as GameType, signal), listGameModels(signal), listAgents(signal)])
  if (signal.aborted || type !== gameType.value) return
  const metadata = gameData(game)
  if (metadata.type === 'ADVENTURE' || metadata.type !== type) throw new Error('返回的游戏类型不一致，请重新加载')
  if (!Number.isInteger(metadata.minAi) || !Number.isInteger(metadata.maxAi) || metadata.minAi < 1 || metadata.maxAi > 7 || metadata.maxAi < metadata.minAi) throw new Error('游戏席位配置不可用，请稍后重试')
  models.value = gameData(options).filter((model) => model.enabled)
  savedAgents.value = gameData(agents)
  if (!catalog.value) {
    variant.value = metadata.defaultVariant ?? metadata.variants?.[0]?.value ?? ''
    seats.value = Array.from({ length: seatsForVariant(metadata, variant.value) }, (_, index) => makeSeat(index + 1))
  }
  catalog.value = { ...metadata, type: metadata.type }
}, eligible)
const variantOptions = computed(() => (catalog.value?.variants ?? []).map((item) => ({ label: item.label, value: item.value })))
const variantHint = computed(() => catalog.value?.variants?.find((item) => item.value === variant.value)?.description ?? '')
const fixedSeats = computed(() => catalog.value?.type === 'WEREWOLF')
const countOptions = computed(() => catalog.value ? Array.from({ length: catalog.value.maxAi - catalog.value.minAi + 1 }, (_, index) => ({ label: `${catalog.value!.minAi + index} 位 AI`, value: catalog.value!.minAi + index })) : [])
function setCount(count: number) {
  if (!catalog.value || !Number.isInteger(count) || count < catalog.value.minAi || count > catalog.value.maxAi) return
  while (seats.value.length < count) seats.value.push(makeSeat(seats.value.length + 1))
  seats.value.splice(count)
  if (randomAgents.value) {
    if (canRandom.value) fillRandomAgents()
    else randomAgents.value = false
  }
}
function fillRandomAgents() {
  if (!canRandom.value) return
  const picked = sampleAgents(randomPool.value, seats.value.length)
  if (picked.length !== seats.value.length) return
  seats.value = seats.value.map((seat, index) => ({ key: seat.key, agent: { ...picked[index]! } }))
}
function rerollAgents() { fillRandomAgents() }
function applyAgent(key: string, id: number) {
  const source = savedAgents.value.find((agent) => agent.id === id)
  const target = seats.value.find((seat) => seat.key === key)
  if (source && target) target.agent = { ...source }
}
watch(randomAgents, (enabled) => { if (enabled) fillRandomAgents() })
const capabilities = computed(() => textCapabilities(models.value, seats.value.map((seat) => seat.agent)))
const supportsEffort = computed(() => mode.value !== 'DECISION_ONLY' && capabilities.value.efforts.length > 0)
const supportsThinking = computed(() => mode.value !== 'DECISION_ONLY' && capabilities.value.thinking)
const options = computed(() => effortOptions(supportsEffort.value ? capabilities.value.efforts : [], supportsEffort.value ? capabilities.value.defaults : []))
const validModel = (id: number | null | undefined, kind: GameModel['kind']) => id == null || models.value.some((model) => model.id === id && model.kind === kind)
const valid = computed(() => !!catalog.value && seats.value.length >= catalog.value.minAi && seats.value.length <= catalog.value.maxAi && (!fixedSeats.value || seats.value.length === seatsForVariant(catalog.value, variant.value)) && (!catalog.value.variants?.length || catalog.value.variants.some((item) => item.value === variant.value)) && seats.value.every(({ agent }) => agent.name.trim().length > 0 && agent.name.trim().length <= 40 && Number.isInteger(agent.difficulty) && agent.difficulty >= 1 && agent.difficulty <= 5 && (agent.description ?? '').length <= 500 && (mode.value === 'DECISION_ONLY' || validModel(agent.textModelId, 'TEXT')) && (mode.value === 'TEXT_ONLY' || validModel(agent.decisionModelId, 'DECISION'))))
watch(options, (value) => { if (!value.some((option) => option.value === reasoningEffort.value)) reasoningEffort.value = '' })
watch(supportsThinking, (supported) => { if (!supported) thinkingEnabled.value = false })
watch(variant, (value) => { if (catalog.value && fixedSeats.value) setCount(seatsForVariant(catalog.value, value)) }, { flush: 'sync' })
watch([seats, mode, variant, firstPlayer, reasoningEffort, thinkingEnabled], () => { pending.value = undefined }, { deep: true, flush: 'sync' })
async function start() {
  if (!eligible.value || !catalog.value || !valid.value || loading.value || busy.value || error.value) return
  pending.value ??= {
    commandId: crypto.randomUUID(), gameType: catalog.value.type,
    agents: seats.value.map(({ agent }) => ({ ...agent, description: agent.description ?? '', name: agent.name.trim(), textModelId: mode.value === 'DECISION_ONLY' ? null : agent.textModelId, decisionModelId: mode.value === 'TEXT_ONLY' ? null : agent.decisionModelId })),
    mode: mode.value, variant: variant.value || undefined, firstPlayer: firstPlayer.value,
    reasoningEffort: supportsEffort.value ? reasoningEffort.value : '', thinkingEnabled: supportsThinking.value && thinkingEnabled.value,
  }
  const data = pending.value
  await run(async (signal) => {
    const match = gameData(await createMatch(data, signal))
    if (signal.aborted || !eligible.value) return
    if (!match.id || match.gameType !== gameType.value) throw new Error('创建结果与当前游戏不一致，请同步后重试')
    await router.push(`/game/play/${encodeURIComponent(match.id)}`)
  })
}
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading"><div><router-link to="/game/plaza" class="ql-back">← 游戏广场</router-link><h1>准备一场好对局</h1><p>每个席位，都是一个有自己风格的搭档。</p></div><nav class="ql-actions" aria-label="联机入口"><router-link v-if="catalog?.multiplayer?.available" class="ql-link-button" :to="{ path: '/game/lobby', query: { game: catalog.type } }">联机对战</router-link><router-link v-if="catalog?.multiplayer?.ranked" class="ql-link-button" :to="{ path: '/game/leaderboard', query: { game: catalog.type } }">排行榜</router-link><n-tag v-if="isMock" type="warning">模拟环境 / 模拟 AI</n-tag></nav></header>
    <p v-if="catalog?.multiplayer && !catalog.multiplayer.available" class="ql-muted">多人对战暂未开放：{{ catalog.multiplayer.reason || '暂不支持联机' }}</p>
    <game-feedback :loading="loading" :error="error" @retry="reload" />
    <div v-if="catalog && !loading" class="ql-detail-layout">
      <aside class="ql-panel ql-rules"><monopoly-city v-if="catalog.type === 'MONOPOLY'" cover /><game-artwork v-else :type="catalog.type" /><div class="ql-panel-body"><div class="ql-eyebrow">游戏规则</div><h2>{{ catalog.name }}</h2><p>{{ catalog.description }}</p><p class="ql-muted">规则版本：{{ catalog.ruleVersion }}</p><div class="ql-card-meta"><span>{{ catalog.players }}</span><span>{{ catalog.duration }}</span></div><ol><li v-for="rule in catalog.rules" :key="rule">{{ rule }}</li></ol><n-alert type="info" :show-icon="false">无模型也能开局。模型编号留空使用管理员默认配置；没有可用默认模型、异常或额度不足时，本地规则策略接管。</n-alert></div></aside>
      <n-form label-placement="top" class="ql-setup" :disabled="busy" @submit.prevent="start">
        <section class="ql-panel ql-panel-body"><div class="ql-section-heading"><h2><span class="ql-step">01</span> 对局偏好</h2></div><div class="ql-form-grid"><n-form-item v-if="!fixedSeats" label="AI 席位"><n-select :value="seats.length" :options="countOptions" :disabled="busy || catalog.minAi === catalog.maxAi" @update:value="setCount" /></n-form-item><n-form-item v-if="variantOptions.length" :label="fixedSeats ? '规则变体' : '棋盘规格'"><n-select v-model:value="variant" :options="variantOptions" :disabled="busy" /></n-form-item><n-form-item label="棋盘材质" class="ql-span-all"><board-theme-picker v-model="boardTheme" show-opacity v-model:opacity="backdropOpacity" /></n-form-item><n-form-item v-if="catalog.type !== 'WEREWOLF'" :label="catalog.type === 'GOMOKU' || catalog.type === 'GO' ? '先后手 · 黑棋先行' : '开局顺序'"><n-select v-model:value="firstPlayer" :options="[{ label: '我先手', value: 'HUMAN' }, { label: 'AI 先手', value: 'AI' }, { label: '随机分配', value: 'RANDOM' }]" /></n-form-item><n-form-item label="模型协作模式" class="ql-span-all"><n-select v-model:value="mode" :options="Object.entries(modeNames).map(([value, label]) => ({ value, label }))" /></n-form-item></div><p class="ql-muted">{{ boardThemeDescription }}</p><p class="ql-muted">{{ mode === 'HYBRID' ? '混合决策：规则生成候选 → 文本模型分析 → 决策模型选择。' : mode === 'TEXT_ONLY' ? '规则生成候选 → 文本模型分析并选择；不调用决策模型。' : '规则生成候选 → System One 选择；不调用文本模型。' }}</p><p v-if="variantHint" class="ql-muted">{{ variantHint }}</p><p v-if="catalog.type === 'WEREWOLF' && mode === 'DECISION_ONLY'" class="ql-muted">狼人杀推荐混合或文本模式；决策模型只选择关注目标，发言将使用内置模板。</p></section>
        <section class="ql-panel ql-panel-body">
          <div class="ql-section-heading">
            <h2><span class="ql-step">02</span> 配置你的搭档</h2>
            <div class="ql-actions">
              <n-switch v-model:value="randomAgents" :disabled="busy || !canRandom" aria-label="开局随机分配个人智能体" />
              <span class="ql-muted">随机分配</span>
              <router-link to="/game/agents" class="ql-text-link">管理智能体 ↗</router-link>
            </div>
          </div>
          <p class="ql-muted">开启后从 {{ randomPool.length }} 位可用个人智能体中不重复抽取 {{ seats.length }} 位，填满 AI 席位。</p>
          <p v-if="!canRandom" class="ql-muted">可用个人智能体不足 {{ seats.length }} 位（当前 {{ randomPool.length }} 位）。请先在个人智能体中补齐，或关闭随机分配。</p>
          <template v-if="randomAgents">
            <article v-for="(seat, index) in seats" :key="seat.key" class="ql-seat-config">
              <div class="ql-section-heading">
                <div class="ql-actions"><agent-avatar :variant="seat.agent.avatar" :size="36" /><h3>AI 席位 {{ index + 1 }} · {{ seat.agent.name }}</h3></div>
                <span class="ql-chip">{{ seat.agent.personality }} · 难度 {{ seat.agent.difficulty }}</span>
              </div>
              <p class="ql-muted">{{ seat.agent.description || '不预设台词，用每一步表达风格。' }}</p>
            </article>
            <div class="ql-actions"><n-button :disabled="busy || !canRandom" @click="rerollAgents">重新抽取</n-button></div>
          </template>
          <template v-else>
            <article v-for="(seat, index) in seats" :key="seat.key" class="ql-seat-config"><div class="ql-section-heading"><div class="ql-actions"><agent-avatar :variant="seat.agent.avatar" :size="36" /><h3>AI 席位 {{ index + 1 }}</h3></div><n-select v-if="savedAgents.length" placeholder="载入个人智能体" :options="savedAgents.filter(agent => agent.id != null).map(agent => ({ label: agent.name, value: agent.id! }))" class="ql-agent-preset" :disabled="busy" @update:value="applyAgent(seat.key, $event)" /></div><agent-fields v-model="seat.agent" :models="models" :mode="mode" compact :disabled="busy" /></article>
          </template>
        </section>
        <section v-if="supportsEffort || supportsThinking" class="ql-panel ql-panel-body"><h2><span class="ql-step">03</span> 思考设置</h2><p class="ql-muted">等级来自所选模型（含管理员默认）的能力声明。不支持该等级的模型保留管理员默认值；概率与置信度不代表胜率。</p><n-form-item v-if="supportsEffort" label="推理强度"><n-select v-model:value="reasoningEffort" :options="options" /></n-form-item><n-form-item v-if="supportsThinking" label="启用模型思考"><n-switch v-model:value="thinkingEnabled" /></n-form-item></section>
        <div class="ql-start-bar ql-panel"><div><strong>{{ catalog.name }} · 你 + {{ seats.length }} 位 AI</strong><p class="ql-muted">{{ valid ? '创建后自动保存，可在回合边界调整设置' : '请补全席位名称、难度，或重选已下线模型' }}</p></div><n-button type="primary" attr-type="submit" :loading="busy" :disabled="!valid || loading || !!error">{{ pending ? '重试创建对局' : '开始对局 →' }}</n-button></div>
      </n-form>
    </div>
  </main>
</template>
