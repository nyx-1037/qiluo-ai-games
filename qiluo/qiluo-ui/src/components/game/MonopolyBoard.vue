<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, useId, watch } from 'vue'
import type { GameAction, GameSeat, GameState, MonopolyTile } from '@/types/game'
import MonopolyCity from './MonopolyCity.vue'
import MonopolyIcon from './MonopolyIcon.vue'
import MonopolyPiece from './MonopolyPiece.vue'
import MonopolyDeed from './MonopolyDeed.vue'
import MonopolyTrade from './MonopolyTrade.vue'
import MonopolyDice from './MonopolyDice.vue'
import { isProperty, money, monopolyPhases, mortgageFee, parseMoney, propertyProblem, tileIcon, tilePosition } from './MonopolyRules'
import { MOTION, motionStepMs, moveSegments, type MoveSegment } from './monopolyMotion'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import { assignSeatThemes, seatMood, seatThinking } from './chibi/chibiThemes'
import './Monopoly.scss'

/** 只消费服务端投影并 emit 意图，沿用 useGameMatch 唯一请求链。 */
const props = defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; disabled?: boolean; busy?: boolean; readonly?: boolean; reducedMotion?: boolean }>()
const emit = defineEmits<{ action: [action: GameAction] }>()
const uid = useId()
const view = computed(() => props.state.monopoly)
const human = computed(() => view.value?.players.find((player) => player.seat === props.humanSeat))
const seatThemes = computed(() => assignSeatThemes(props.seats, props.humanSeat))
const themeFor = (seat: number) => seatThemes.value[seat] ?? 'ocean'
const moodFor = (seat: number) => {
  const player = view.value?.players.find((item) => item.seat === seat)
  return player?.bankrupt && !props.state.finished ? 'sad' : seatMood(props.state, seat)
}
const thinkingFor = (seat: number) => seatThinking(props.state, seat, props.humanSeat, !!props.readonly)
const locked = computed(() => !!props.disabled || !!props.busy || !!props.readonly || props.state.finished || props.state.turn !== props.humanSeat || !human.value || human.value.bankrupt)
const name = (seat: number) => seat < 0 ? '银行' : props.seats.find((item) => item.seat === seat)?.name ?? `席位 ${seat + 1}`
const kinds = computed(() => {
  const result = new Set(view.value?.actions.map((action) => action.type) ?? [])
  // 代表候选不可穷举报价与地产组合；这些公开窗口允许人类自行编辑合法意图。
  if (['MANAGEMENT', 'DEBT'].includes(props.state.phase)) result.add('PROPOSE_TRADE')
  if (props.state.phase === 'TRADE') result.add('COUNTER_TRADE')
  if (['MANAGEMENT', 'DEBT', 'AUCTION'].includes(props.state.phase)) {
    for (const type of ['SELL_BUILDING', 'SELL_GROUP', 'MORTGAGE'] as const) result.add(type)
  }
  if (props.state.phase === 'MANAGEMENT') result.add('REDEEM')
  if (props.state.phase === 'BUILD_REQUESTS') result.add('REQUEST_BUILD')
  return [...result]
})
const mode = ref<'route' | 'map' | 'deeds'>('map')
const selectedId = ref(view.value?.purchaseTile != null && view.value.purchaseTile >= 0 ? view.value.purchaseTile : human.value?.position ?? 0)
const selected = computed(() => view.value?.tiles.find((tile) => tile.id === selectedId.value))
const assetSeat = ref(props.humanSeat)
const tradeFocus = ref(false)
const tradeDismissed = ref(false)
const decisionFocus = ref(false)
const decisionDismissed = ref(false)
const diceFocus = ref(false)
const dicePending = ref(false)
const diceConfirmed = ref(false)
const diceStage = ref<{ seat: number; dice: number[] } | null>(null)
const decisionPanel = ref<HTMLElement>()
const tradePanel = ref<HTMLElement>()
const dicePanel = ref<HTMLElement>()
let decisionReturn: HTMLElement | null = null
let tradeReturn: HTMLElement | null = null
let diceReturn: HTMLElement | null = null
const bidText = ref('1')
const feedback = ref('')
const localError = ref('')
const confirmation = ref<{ action: GameAction; text: string }>()
const confirmButton = ref<HTMLButtonElement>()
let returnFocus: HTMLElement | null = null
const can = (type: GameAction['type']) => !locked.value && kinds.value.includes(type)
const purchase = computed(() => view.value?.tiles.find((tile) => tile.id === view.value?.purchaseTile))
const auctionTile = computed(() => view.value?.tiles.find((tile) => tile.id === view.value?.auction?.propertyId))
const transferTile = computed(() => {
  const choice = view.value?.actions.find((action) => action.type === 'TRANSFER_MORTGAGE_CHOICE')
  return view.value?.tiles.find((tile) => tile.id === choice?.propertyId)
})
const bid = computed(() => parseMoney(bidText.value, true))
const bidError = computed(() => {
  if (bid.value == null) return '请输入安全范围内的整数游戏币，不接受小数或指数'
  if (bid.value < 100 || bid.value <= (view.value?.auction?.highestBid ?? 0)) return '报价至少 1 游戏币，并须高于当前最高价'
  if (bid.value > (human.value?.cash ?? 0)) return '报价不能超过你的可用现金，可先在下方变现'
  return ''
})
const focusPlayer = computed(() => human.value && !human.value.bankrupt ? human.value : view.value?.players.find((player) => player.seat === view.value?.turnOwner))
const route = computed(() => {
  const position = focusPlayer.value?.position ?? 0
  return [-2, -1, 0, 1, 2].flatMap((offset) => view.value?.tiles.find((tile) => tile.id === (position + offset + 40) % 40) ?? [])
})
const assets = computed(() => view.value?.tiles.filter((tile) => isProperty(tile) && (assetSeat.value < 0 || tile.owner === assetSeat.value)) ?? [])
const debtPlayer = computed(() => view.value?.players.find((player) => player.seat === view.value?.debt?.debtor))
const debtGap = computed(() => Math.max(0, (view.value?.debt?.amount ?? 0) - (debtPlayer.value?.cash ?? 0)))
const liquid = computed(() => view.value?.tiles.filter((tile) => !propertyProblem(view.value!, props.humanSeat, tile, 'MORTGAGE')).reduce((sum, tile) => sum + tile.mortgage, 0) ?? 0)
const tradeIncoming = computed(() => !!view.value?.trade && (view.value.trade.to === props.humanSeat || view.value.trade.from === props.humanSeat))
const tradeVisible = computed(() => !props.readonly && (tradeFocus.value || (tradeIncoming.value && !tradeDismissed.value)))
const blockingPhases = ['PURCHASE', 'AUCTION', 'DEBT', 'TRANSFER', 'JAIL']
const isHumanBlocking = computed(() => !!human.value && !human.value.bankrupt && !props.readonly && !props.state.finished
  && props.state.turn === props.humanSeat && blockingPhases.includes(props.state.phase))
const decisionKey = computed(() => [props.state.phase, view.value?.purchaseTile, view.value?.auction?.propertyId, view.value?.debt?.debtor, transferTile.value?.id].join('|'))
const general: { type: GameAction['type']; label: string }[] = [
  { type: 'ESTATE_ROLL', label: '掷双骰（服务端确认）' }, { type: 'PAY_JAIL', label: '支付 50 游戏币出狱' },
  { type: 'FINISH_BUILD_REQUESTS', label: '完成建造意向' }, { type: 'FINISH_MANAGEMENT', label: '结束管理，继续回合' },
]
const diceTotal = (values: number[]) => values.reduce((sum, value) => sum + value, 0)
const isActingTile = (tile: MonopolyTile) => diceStage.value?.seat != null && view.value?.players.find((player) => player.seat === diceStage.value!.seat)?.position === tile.id
const isTopRow = (tile: MonopolyTile) => tile.id >= 20 && tile.id <= 30

function focusDecision() {
  if (props.readonly || props.state.finished) return
  if (decisionFocus.value) return
  decisionReturn = typeof document === 'undefined' ? null : document.activeElement as HTMLElement | null
  decisionFocus.value = true
  void nextTick(() => {
    const target = decisionPanel.value?.querySelector<HTMLElement>('button:not(:disabled), input:not(:disabled), select:not(:disabled)')
      ?? decisionPanel.value
    target?.focus({ preventScroll: true })
  })
}
function closeDecision() {
  if (!decisionFocus.value) return
  decisionFocus.value = false
  decisionDismissed.value = true
  void nextTick(() => decisionReturn?.focus?.({ preventScroll: true }))
}
function openTrade() {
  if (props.readonly) return
  tradeReturn = typeof document === 'undefined' ? null : document.activeElement as HTMLElement | null
  decisionFocus.value = false
  tradeDismissed.value = false
  tradeFocus.value = true
  void nextTick(() => tradePanel.value?.focus({ preventScroll: true }))
}
function closeTrade() {
  if (!tradeVisible.value) return
  tradeFocus.value = false
  tradeDismissed.value = true
  void nextTick(() => tradeReturn?.focus?.({ preventScroll: true }))
}
function openDice() {
  if (props.readonly) return
  diceReturn = typeof document === 'undefined' ? null : document.activeElement as HTMLElement | null
  decisionFocus.value = false
  dicePending.value = true
  diceConfirmed.value = false
  diceFocus.value = true
  void nextTick(() => dicePanel.value?.focus({ preventScroll: true }))
}
function closeDice(defer = false) {
  if (!diceFocus.value) return
  const skipFocus = defer || !!queue
  if (skipFocus) deferredDecision = true
  diceFocus.value = false
  dicePending.value = false
  void nextTick(() => {
    if (skipFocus) return
    if (isHumanBlocking.value && !decisionDismissed.value) focusDecision()
    else diceReturn?.focus?.({ preventScroll: true })
  })
}

/** 危险操作二次确认；确认框内的意图同样受最新快照与 disabled 约束。 */
async function request(action: GameAction) {
  if (!can(action.type)) return
  localError.value = ''
  if (action.type === 'ESTATE_ROLL') openDice()
  if (['DECLARE_BANKRUPTCY', 'SELL_GROUP', 'AUCTION_WITHDRAW'].includes(action.type)) {
    returnFocus = typeof document === 'undefined' ? null : document.activeElement as HTMLElement | null
    confirmation.value = { action, text: action.type === 'DECLARE_BANKRUPTCY'
      ? '破产后你将退出经营，建筑清算、现金与资产依债权人规则移交。此操作不可撤销；其他玩家仍可能继续。新 AI 任务将暂停，需明确同意才继续观战。'
      : action.type === 'SELL_GROUP' ? '按地契标准造价的一半出售整组所有建筑，地契保留。酒店与库存由服务端重新校验。确认清售？'
        : '退出后本场拍卖不能重新加入。若其他人退出，最高报价者成交。确认退出？' }
    await nextTick()
    confirmButton.value?.focus()
    return
  }
  send(action)
}
function send(action: GameAction) {
  if (!can(action.type)) return
  if (action.propertyId != null && ['REQUEST_BUILD', 'SELL_BUILDING', 'SELL_GROUP', 'MORTGAGE', 'REDEEM'].includes(action.type)) {
    const tile = view.value?.tiles.find((item) => item.id === action.propertyId)
    const problem = tile && view.value ? propertyProblem(view.value, props.humanSeat, tile, action.type) : '地契不存在，请同步'
    if (problem) { localError.value = problem; return }
  }
  feedback.value = '操作已提交，等待服务端确认；现金与资产尚未在本地更改。'
  confirmation.value = undefined
  emit('action', action)
}
function cancelConfirmation() { confirmation.value = undefined; returnFocus?.focus({ preventScroll: true }) }
function submitBid() {
  if (!can('AUCTION_BID')) return
  if (bidError.value || bid.value == null) { localError.value = bidError.value; return }
  send({ type: 'AUCTION_BID', amount: bid.value })
}
function chooseTransfer(redeem: boolean) {
  if (!transferTile.value) { localError.value = '缺少待接收地契，请同步状态'; return }
  send({ type: 'TRANSFER_MORTGAGE_CHOICE', propertyId: transferTile.value.id, redeem })
}
function select(tile: MonopolyTile) { selectedId.value = tile.id }
const occupants = (tile: MonopolyTile) => view.value?.players.filter((player) => !player.bankrupt && player.position === tile.id) ?? []
const tileLabel = (tile: MonopolyTile) => `${tile.id} 号 ${tile.name}${isProperty(tile) ? `，地价 ${money(tile.price)}，${name(tile.owner)}，${tile.mortgaged ? '抵押中' : `${tile.level} 级建筑`}` : ''}。${occupants(tile).map((player) => name(player.seat)).join('、')} 查看详情`

/** 仅对新确认效果做短暂强调。首次载入/刷新相同快照/回放直接显示最终态，不掷假骰。 */
const effectRevision = ref(0)
const highlighted = ref<number[]>([])
const diceAnimating = ref(false)
const boardEl = ref<HTMLElement>()
const walkers = ref<{ seat: number; x: number; y: number; jump: boolean; ms: number }[]>([])
const hiddenSeats = ref<number[]>([])
const landing = ref<{ tile: number; key: number } | null>(null)
let landingKey = 0
let queue: { segments: MoveSegment[]; index: number; step: number } | null = null
let deferredDecision = false
let animation: ReturnType<typeof setTimeout> | undefined

function cellAt(id: number) {
  const tile = boardEl.value?.querySelector<HTMLElement>(`.mn-tile[data-tile-id="${id}"]`)
  if (!tile) return null
  const lane = tile.querySelector<HTMLElement>('.mn-tile-tokens')
  return {
    x: tile.offsetLeft + tile.offsetWidth / 2,
    y: tile.offsetTop + (lane ? lane.offsetTop + lane.offsetHeight / 2 : tile.offsetHeight - 9),
  }
}
function moveWalker(seat: number, id: number, ms: number, jump = false) {
  const cell = cellAt(id)
  if (!cell) return
  const walker = walkers.value.find((item) => item.seat === seat)
  if (walker) Object.assign(walker, cell, { jump, ms })
  else walkers.value.push({ seat, ...cell, jump, ms })
}
function clearMotion() {
  queue = null
  walkers.value = []
  hiddenSeats.value = []
  landing.value = null
}
function settleDeferred() {
  if (!deferredDecision) return
  deferredDecision = false
  void nextTick(() => {
    if (isHumanBlocking.value && !decisionDismissed.value) { focusDecision(); return }
    // 模态关闭后焦点可能落到 body；仅在这种情况下回到掷骰按钮，避免抢走用户当前操作。
    const active = typeof document === 'undefined' ? null : document.activeElement
    if (!active || active === document.body) diceReturn?.focus?.({ preventScroll: true })
  })
}
function stopAnimation(settle = false) {
  clearTimeout(animation)
  animation = undefined
  clearMotion()
  highlighted.value = []
  diceAnimating.value = false
  diceStage.value = null
  if (settle) settleDeferred()
  else deferredDecision = false
}
function schedule(ms: number) {
  clearTimeout(animation)
  animation = setTimeout(tick, ms)
}
function beginMotion(segments: MoveSegment[], reveal: number) {
  const first = segments[0]
  if (!first || mode.value !== 'map' || !boardEl.value) return false
  const start = cellAt(first.from)
  if (!start) return false
  queue = { segments: segments.filter((segment) => segment.seat === first.seat), index: 0, step: 0 }
  walkers.value = [{ seat: first.seat, ...start, jump: false, ms: 0 }]
  hiddenSeats.value = [first.seat]
  if (isHumanBlocking.value) deferredDecision = true
  schedule(reveal)
  return true
}
function tick() {
  const current = queue
  if (!current) return stopAnimation()
  if (current.index === 0 && current.step === 0 && diceFocus.value) closeDice(true)
  const segment = current.segments[current.index]
  if (!segment) return finishMotion()
  if (segment.kind === 'jump' && current.step === 0) {
    moveWalker(segment.seat, segment.to, MOTION.jump, true)
    current.step = 1
    return schedule(MOTION.jump)
  }
  const cell = segment.cells[current.step]
  if (cell == null) {
    current.index += 1
    current.step = 0
    if (current.index >= current.segments.length) return finishMotion()
    return schedule(MOTION.gap)
  }
  const ms = motionStepMs(segment.cells.length, segment.seat === props.humanSeat)
  moveWalker(segment.seat, cell, ms)
  current.step += 1
  return schedule(ms)
}
function finishMotion() {
  const current = queue
  if (!current) return stopAnimation()
  const last = current.segments[current.segments.length - 1]
  queue = null
  walkers.value = []
  hiddenSeats.value = []
  landing.value = last ? { tile: last.to, key: ++landingKey } : null
  clearTimeout(animation)
  animation = setTimeout(() => stopAnimation(true), MOTION.landing)
}
watch(() => JSON.stringify(props.state), (_next, previous) => {
  stopAnimation()
  confirmation.value = undefined
  localError.value = ''
  feedback.value = '已同步服务端确认状态。'
  const rolled = view.value?.effects.find((effect) => !!effect.dice?.length)
  // 减少动画/只读/隐藏页也更新模态状态，只是不创建动画定时器。
  if (rolled?.seat === props.humanSeat) { dicePending.value = false; diceConfirmed.value = true }
  if (!previous || props.readonly || props.reducedMotion || !view.value || (typeof document !== 'undefined' && document.hidden)) return
  const before = JSON.parse(previous) as GameState
  // 相同 effects、相同资产和位置仅是能力/任务更新，不重复播放。
  if (JSON.stringify([before.monopoly?.effects, before.monopoly?.players, before.monopoly?.tiles]) === JSON.stringify([view.value.effects, view.value.players, view.value.tiles])) return
  if (!view.value.effects.length) return
  effectRevision.value += 1
  highlighted.value = [...new Set(view.value.effects.flatMap((effect) => effect.seat == null ? [] : [effect.seat]))]
  diceAnimating.value = !!rolled
  if (rolled?.dice) diceStage.value = { seat: rolled.seat ?? view.value.turnOwner, dice: [...rolled.dice] }
  const beforePositions = before.monopoly?.players.map((player) => player.position) ?? []
  const afterPositions = view.value.players.map((player) => player.position)
  const segments = moveSegments(view.value.effects, beforePositions, afterPositions)
  const reveal = rolled?.seat === props.humanSeat ? MOTION.revealHuman : MOTION.revealAi
  if (!segments.length || !beginMotion(segments, reveal)) animation = setTimeout(() => stopAnimation(true), MOTION.fallback)
})
watch(() => props.busy, (busy) => { if (!busy && dicePending.value) dicePending.value = false })
watch(decisionKey, () => {
  decisionDismissed.value = false
  if (isHumanBlocking.value && !diceFocus.value && !queue) focusDecision()
})
watch(isHumanBlocking, (value) => {
  if (value && !decisionDismissed.value && !diceFocus.value && !queue) focusDecision()
  if (!value) decisionFocus.value = false
}, { immediate: true })
watch(() => JSON.stringify(view.value?.trade ?? null), () => { tradeDismissed.value = false })
watch(() => [props.state.phase, view.value?.purchaseTile, view.value?.auction?.propertyId, transferTile.value?.id], () => {
  const tile = props.state.phase === 'PURCHASE' ? purchase.value : props.state.phase === 'AUCTION' ? auctionTile.value : props.state.phase === 'TRANSFER' ? transferTile.value : undefined
  if (tile) selectedId.value = tile.id
  if (props.state.phase !== 'TRADE') { tradeFocus.value = false }
}, { immediate: true })
watch(() => view.value?.auction?.highestBid, (highest) => { bidText.value = String(Math.floor((highest ?? 0) / 100) + 1) }, { immediate: true })
watch(() => props.reducedMotion || props.readonly, (value) => {
  if (!value) return
  if (diceFocus.value && queue) closeDice(true)
  stopAnimation(true)
})

function onKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape') return
  if (diceFocus.value) { event.preventDefault(); closeDice(); return }
  if (tradeVisible.value) { event.preventDefault(); closeTrade(); return }
  if (decisionFocus.value) { event.preventDefault(); closeDecision() }
}
function onVisibility() {
  if (typeof document !== 'undefined' && document.hidden) stopAnimation()
}
let listening = false
function activate() {
  if (listening) return
  listening = true
  document.addEventListener('keydown', onKeydown)
  document.addEventListener('visibilitychange', onVisibility)
}
function deactivate() {
  stopAnimation()
  decisionFocus.value = false
  diceFocus.value = false
  dicePending.value = false
  tradeFocus.value = false
  if (!listening) return
  listening = false
  document.removeEventListener('keydown', onKeydown)
  document.removeEventListener('visibilitychange', onVisibility)
}
onMounted(activate)
onActivated(activate)
onDeactivated(deactivate)
onBeforeUnmount(deactivate)
</script>

<template>
  <section class="ql-monopoly-skin ql-monopoly" :class="{ 'mn-reduced': reducedMotion || readonly }" :aria-busy="busy" aria-label="海湾大富翁棋盘">
    <p v-if="!view || view.tiles.length !== 40" class="mn-notice" role="status">海湾棋盘状态尚不完整，请同步对局后重试。</p>
    <template v-else>
      <header class="mn-heading">
        <div><span class="mn-kicker">QILUO / COASTAL ESTATES</span><h2>海湾大富翁</h2></div>
        <div class="mn-heading-meta"><span class="mn-badge">第 {{ view.round }} 轮 · {{ monopolyPhases[state.phase] ?? state.phase }}</span><span class="mn-muted">原回合：{{ name(view.turnOwner) }} · 当前决策：{{ name(state.turn) }}{{ readonly ? ' · 只读快照' : '' }}</span></div>
      </header>
      <div class="mn-workspace">
        <div class="mn-board-column">
          <nav class="mn-map-tabs" aria-label="棋盘查看方式"><button type="button" data-view="route" :aria-pressed="mode === 'route'" @click="mode = 'route'">当前路线</button><button type="button" data-view="map" :aria-pressed="mode === 'map'" @click="mode = 'map'">完整地图</button><button type="button" data-view="deeds" :aria-pressed="mode === 'deeds'" @click="mode = 'deeds'">全部地契</button></nav>
          <div v-if="mode === 'route'" class="mn-route" aria-label="当前路段"><monopoly-city /><h3>{{ name(focusPlayer?.seat ?? humanSeat) }} · {{ view.tiles.find(tile => tile.id === focusPlayer?.position)?.name ?? '出发港' }}</h3><button v-for="tile in route" :key="tile.id" type="button" class="mn-route-tile" :class="{ selected: selectedId === tile.id }" :data-tile="tile.id" :aria-label="tileLabel(tile)" @click="select(tile)"><monopoly-icon :kind="tileIcon(tile)" :level="tile.level" /><span>{{ tile.id }} · {{ tile.name }}<small>{{ tile.id === focusPlayer?.position ? '当前位置' : name(tile.owner) }}</small></span><strong>{{ isProperty(tile) ? money(tile.price) : '查看' }}</strong></button></div>
          <div v-if="mode === 'map'" class="mn-map-scroll" tabindex="0" aria-label="完整40格地图，可横向滚动查看">
            <div ref="boardEl" class="mn-board">
              <div class="mn-city-center" :class="{ 'is-rolling': !!diceStage && !diceFocus }">
                <span class="mn-badge">一座城，你的局。</span>
                <monopoly-city />
                <h3>买下街角，经营整个海湾。</h3>
                <p>银行库存 · {{ view.bankHouses }} 栋房屋 / {{ view.bankHotels }} 座酒店</p>
                <div class="mn-center-cards"><monopoly-icon kind="chance" /><span>机会</span><monopoly-icon kind="community" /><span>社区</span></div>
                <div v-if="diceStage && !diceFocus" class="mn-dice-stage" role="status" aria-live="polite">
                  <div class="mn-dice-stage-head">
                    <chibi-avatar :theme="themeFor(diceStage.seat)" :mood="moodFor(diceStage.seat)" :thinking="false" :interactive="false" :motion="'calm'" :reduced-motion="reducedMotion" />
                    <div><strong>{{ name(diceStage.seat) }}</strong><small>{{ diceStage.seat === humanSeat ? '你' : 'AI' }} · 正在掷骰</small></div>
                  </div>
                  <monopoly-dice :values="diceStage.dice" :rolling="diceAnimating" :reduced-motion="reducedMotion" size="stage" />
                  <p class="mn-dice-stage-result">已确认 {{ diceStage.dice.join(' + ') }} = {{ diceTotal(diceStage.dice) }}</p>
                </div>
              </div>
              <button v-for="tile in view.tiles" :key="tile.id" type="button" class="mn-tile" :class="{ selected: selectedId === tile.id, corner: tile.id % 10 === 0, 'edge-side': (tile.id > 10 && tile.id < 20) || tile.id > 30, 'top-row': isTopRow(tile), mortgaged: tile.mortgaged, acting: isActingTile(tile), 'is-landing': landing?.tile === tile.id }" :style="tilePosition(tile.id)" :data-group="tile.group" :data-tile-id="tile.id" :aria-label="tileLabel(tile)" :aria-pressed="selectedId === tile.id" @click="select(tile)">
                <span class="mn-tile-top"><span class="mn-tile-number">{{ String(tile.id).padStart(2, '0') }}</span><span v-if="tile.owner >= 0" class="mn-owner" :data-seat="tile.owner">{{ tile.owner + 1 }}席</span></span>
                <span class="mn-tile-art" :key="landing?.tile === tile.id ? `landing-${landing.key}` : 'art'"><monopoly-icon :kind="tileIcon(tile)" :level="tile.level" /></span><strong>{{ tile.name }}</strong><span class="mn-tile-price">{{ isProperty(tile) ? money(tile.price) : tile.kind === 'GO' ? '出发' : '公共地点' }}</span><span v-if="isProperty(tile)" class="mn-tile-level">{{ tile.mortgaged ? '抵押' : tile.level === 5 ? '酒店' : tile.level ? `${tile.level} 屋` : tile.kind === 'STREET' ? `组 ${tile.group + 1}` : '地契' }}</span>
                <span class="mn-tile-tokens"><span v-for="player in occupants(tile)" :key="player.seat" class="mn-token" :class="{ 'mn-confirmed': highlighted.includes(player.seat), 'is-away': hiddenSeats.includes(player.seat) }" :data-seat="player.seat" :title="`${name(player.seat)} · 位置 ${player.position} · ${money(player.cash)}`"><monopoly-piece :seat="player.seat" /><span class="mn-token-name" aria-hidden="true">{{ name(player.seat) }}</span></span></span>
              </button>
              <div v-if="walkers.length" class="mn-walkers" aria-hidden="true">
                <span v-for="walker in walkers" :key="walker.seat" class="mn-walker" :class="{ 'is-jump': walker.jump }" :data-seat="walker.seat" :style="{ transform: `translate3d(${walker.x}px, ${walker.y}px, 0)`, transitionDuration: `${walker.ms}ms` }"><monopoly-piece :seat="walker.seat" /></span>
              </div>
            </div>
          </div>
          <div v-if="mode === 'deeds'" class="mn-deed-list" aria-label="全部地契列表"><button v-for="tile in view.tiles.filter(isProperty)" :key="tile.id" type="button" :aria-pressed="selectedId === tile.id" :data-group="tile.group" @click="select(tile)"><span><strong>{{ tile.id }} · {{ tile.name }}</strong><small>{{ name(tile.owner) }} · {{ tile.mortgaged ? '抵押' : tile.level === 5 ? '酒店' : `${tile.level} 屋` }}</small></span><span>{{ money(tile.price) }}</span></button></div>
        </div>
        <aside class="mn-command" aria-label="大富翁指挥台">
          <section class="mn-panel mn-command-head">
            <div class="mn-line"><div><span class="mn-kicker">{{ readonly ? '已保存的决策现场' : state.turn === humanSeat ? '你的指挥台' : '等待当前席位行动' }}</span><h3>{{ monopolyPhases[state.phase] ?? state.phase }}</h3></div><span class="mn-badge">{{ state.turn === humanSeat ? '你的回合' : name(state.turn) }}</span></div>
            <div class="mn-dice-row" aria-label="服务端已确认骰子"><span v-if="!view.dice.length">尚未掷骰</span><span v-for="(value, index) in view.dice" :key="`${effectRevision}-${index}`" class="mn-die" :class="{ 'mn-dice-confirmed': diceAnimating }" :aria-label="`已确认骰子 ${value} 点`"><monopoly-icon kind="dice" :value="value" /></span><span v-if="view.dice.length">已确认 {{ view.dice.join(' + ') }}<small>连续双骰 {{ view.doubles }} 次</small></span><span class="mn-muted">32 屋 / 12 酒店有限库存</span></div>
            <button v-if="tradeIncoming && !tradeVisible" type="button" class="mn-primary mn-trade-reopen" data-modal-open="trade" :disabled="busy" @click="openTrade">交易待回应 · 打开</button>
          </section>
          <section v-if="$slots.activity" class="mn-panel mn-model-panel" aria-label="模型活动"><slot name="activity" /></section>
          <section v-if="decisionFocus" class="mn-panel mn-focus-note">
            <h3>{{ monopolyPhases[state.phase] ?? state.phase }}</h3>
            <p class="mn-muted">决策窗口已弹出。收起后可浏览完整棋盘与地契，决策仍保留在右侧指挥台。</p>
            <button type="button" data-modal-close="decision-note" @click="closeDecision">收起决策窗口</button>
          </section>
          <section ref="decisionPanel" class="mn-panel mn-decision" :class="{ 'is-focus': decisionFocus }" :role="decisionFocus ? 'dialog' : undefined" :aria-modal="decisionFocus ? 'true' : undefined" aria-label="当前决策" tabindex="-1">
            <div v-if="decisionFocus" class="mn-line mn-focus-head"><span class="mn-kicker">决策窗口</span><button type="button" data-modal-close="decision" @click="closeDecision">收起，查看棋盘</button></div>
            <span class="mn-kicker">{{ readonly ? '已保存的决策现场' : state.turn === humanSeat ? '你的决策窗口' : '等待当前席位决策' }}</span><h3>{{ monopolyPhases[state.phase] ?? state.phase }}</h3>
            <p v-if="busy" role="status">正在提交，请勿重复操作…</p><p v-else-if="locked && !readonly" class="mn-muted">现在可浏览地图和资产，操作须等待当前决策或同步完成。</p>
            <template v-if="state.phase === 'PURCHASE' && purchase"><h4>{{ purchase.name }}</h4><dl class="mn-kv"><div><dt>售价</dt><dd>{{ money(purchase.price) }}</dd></div><div><dt>决策者现金</dt><dd>{{ money(view.players.find(player => player.seat === state.turn)?.cash ?? 0) }}</dd></div><div><dt>购买后现金</dt><dd>{{ money((view.players.find(player => player.seat === state.turn)?.cash ?? 0) - purchase.price) }}</dd></div></dl><div v-if="!readonly" class="mn-actions"><button type="button" class="mn-primary" data-action="BUY_PROPERTY" :disabled="!can('BUY_PROPERTY') || (human?.cash ?? 0) < purchase.price" @click="request({ type: 'BUY_PROPERTY' })">按标价购买</button><button type="button" data-action="DECLINE_PURCHASE" :disabled="!can('DECLINE_PURCHASE')" @click="request({ type: 'DECLINE_PURCHASE' })">不购买，进入拍卖</button></div></template>
            <template v-if="state.phase === 'AUCTION' && view.auction"><h4>{{ auctionTile?.name }} · {{ { PROPERTY: '地契', HOUSE: '房屋', HOTEL: '酒店' }[view.auction.kind] }}竞拍</h4><p>最高 {{ money(view.auction.highestBid) }} · {{ name(view.auction.highestSeat) }}</p><p class="mn-muted">仍在竞拍：{{ view.auction.activeSeats.map(name).join('、') }}。退出后本场不能重入。</p><form v-if="!readonly" novalidate @submit.prevent="submitBid"><label class="mn-field" :for="`${uid}-bid`">自由出价（整数游戏币，至少 1）<input :id="`${uid}-bid`" v-model="bidText" data-field="bid" inputmode="numeric" :disabled="locked" /></label><p v-if="bidError" class="mn-error">{{ bidError }}</p><p v-else>成交后你的现金 {{ money((human?.cash ?? 0) - (bid ?? 0)) }}</p><div class="mn-actions"><button type="submit" class="mn-primary" data-action="AUCTION_BID" :disabled="!can('AUCTION_BID') || !!bidError">确认出价</button><button type="button" data-action="AUCTION_WITHDRAW" :disabled="!can('AUCTION_WITHDRAW')" @click="request({ type: 'AUCTION_WITHDRAW' })">退出本场</button></div></form></template>
            <template v-if="view.debt"><div class="mn-debt"><h4>债务救援 · {{ name(view.debt.debtor) }}</h4><p>{{ view.debt.reason }} → {{ name(view.debt.creditor) }}</p><dl class="mn-kv"><div><dt>应付 / 现有现金</dt><dd>{{ money(view.debt.amount) }} / {{ money(debtPlayer?.cash ?? 0) }}</dd></div><div><dt>仍需筹集</dt><dd>{{ money(debtGap) }}</dd></div></dl><p v-if="view.debt.debtor === humanSeat">当前可直接抵押 {{ money(liquid) }}（不含售房 / 交易）。</p><p>可先出售建筑、抵押无建筑地契或协商交易。筹足后由规则自动结清，不需要再次支付按钮。</p></div></template>
            <template v-if="state.phase === 'TRANSFER'"><h4>{{ transferTile?.name ?? '待接收抵押地产' }}</h4><p>保留抵押仍需立即支付 10% 利息；后续赎回再次计息。</p><div v-if="transferTile && !readonly" class="mn-actions"><button type="button" data-action="TRANSFER_REDEEM" :disabled="!can('TRANSFER_MORTGAGE_CHOICE')" @click="chooseTransfer(true)">立即解押 · {{ money(mortgageFee(transferTile, true)) }}</button><button type="button" data-action="TRANSFER_KEEP" :disabled="!can('TRANSFER_MORTGAGE_CHOICE')" @click="chooseTransfer(false)">保持抵押 · {{ money(mortgageFee(transferTile, false)) }}</button></div></template>
            <p v-if="state.phase === 'BUILD_REQUESTS'" class="mn-notice">先收集各席建造意向，再分配库存；房荒会竞价。选择下方完整街区最低等级地契申请，完成后结束意向窗口。</p>
            <p v-if="state.phase === 'JAIL'" class="mn-notice">可尝试掷双骰、支付 50 或使用一张出狱卡。第三次未掷出双骰时须交罚金；不足会进入救援。</p>
            <div v-if="!readonly" class="mn-actions"><button v-for="operation in general.filter(item => kinds.includes(item.type))" :key="operation.type" type="button" :data-action="operation.type" :class="{ 'mn-primary': operation.type === 'ESTATE_ROLL' }" :disabled="!can(operation.type)" @click="request({ type: operation.type })">{{ operation.label }}</button><button v-if="kinds.includes('PROPOSE_TRADE')" type="button" data-action="PROPOSE_TRADE" data-modal-open="trade" :disabled="locked" @click="openTrade">协商交易（多资产）</button><button v-if="kinds.includes('DECLARE_BANKRUPTCY')" type="button" class="mn-danger" data-action="DECLARE_BANKRUPTCY" :disabled="locked" @click="request({ type: 'DECLARE_BANKRUPTCY' })">声明破产…</button></div>
            <div v-if="!readonly && kinds.includes('USE_JAIL_CARD')" class="mn-actions"><button v-for="card in human?.jailCards ?? []" :key="card" type="button" :data-card="card" :disabled="!can('USE_JAIL_CARD')" @click="request({ type: 'USE_JAIL_CARD', cardId: card })">使用出狱卡 · {{ card }}</button></div>
            <p v-if="localError" class="mn-error" role="alert">{{ localError }}</p><p v-if="feedback && !readonly" class="mn-muted" role="status">{{ feedback }}</p>
            <section v-if="confirmation" class="mn-panel mn-confirmation" role="alertdialog" :aria-labelledby="`${uid}-confirm-title`"><h3 :id="`${uid}-confirm-title`">请确认后果</h3><p>{{ confirmation.text }}</p><div class="mn-actions"><button ref="confirmButton" type="button" :disabled="busy" @click="cancelConfirmation">取消，保留现状</button><button type="button" class="mn-danger" data-action="confirm-consequence" :disabled="locked" @click="send(confirmation.action)">确认执行</button></div></section>
          </section>
          <section class="mn-panel mn-roster" aria-label="玩家公开资产">
            <div class="mn-line"><h3>席位</h3><span class="mn-muted">点击席位查看资产</span></div>
            <div class="mn-players">
              <button v-for="player in view.players" :key="player.seat" type="button" class="mn-player" :class="{ current: player.seat === state.turn, bankrupt: player.bankrupt }" :data-seat="player.seat" :aria-pressed="assetSeat === player.seat" @click="assetSeat = player.seat">
                <chibi-avatar :theme="themeFor(player.seat)" :mood="moodFor(player.seat)" :thinking="thinkingFor(player.seat)" :interactive="false" :motion="'calm'" :reduced-motion="reducedMotion" />
                <span><strong><monopoly-piece class="mn-seat-chip" :seat="player.seat" />{{ name(player.seat) }}{{ player.seat === humanSeat ? ' · 你' : '' }}</strong><span class="mn-cash">{{ money(player.cash) }}</span><small>{{ player.bankrupt ? '已破产' : player.jailTurns > 0 ? `在狱 · ${player.jailTurns} 回合` : `位置 ${player.position}` }} · 地契 {{ view.tiles.filter(tile => tile.owner === player.seat).length }} · 出狱卡 {{ player.jailCards.length }}</small></span>
              </button>
            </div>
          </section>
          <monopoly-deed v-if="selected" :view="view" :tile="selected" :seats="seats" :human-seat="humanSeat" :kinds="kinds" :disabled="locked" :readonly="readonly" @action="request" />
          <section class="mn-panel mn-assets" aria-label="个人和对手资产"><div class="mn-line"><h3>资产簿</h3><label>查看席位<select v-model.number="assetSeat" aria-label="资产归属"><option :value="-1">全部玩家</option><option v-for="player in view.players" :key="player.seat" :value="player.seat">{{ name(player.seat) }}</option></select></label></div><p v-if="!assets.length" class="mn-muted">尚未持有地契。现金与出狱卡见上方玩家卡片。</p><div class="mn-asset-chips"><button v-for="tile in assets" :key="tile.id" type="button" :data-group="tile.group" :aria-pressed="selectedId === tile.id" @click="select(tile)">{{ tile.name }}<small>{{ tile.mortgaged ? '抵押' : tile.level === 5 ? '酒店' : `${tile.level} 屋` }}</small></button></div></section>
          <section class="mn-panel mn-effects" aria-label="已确认城市动态"><h3>城市动态 · 已确认</h3><p v-if="!view.effects.length" class="mn-muted">尚无新事件，等待下一步决策。</p><ol v-else :key="effectRevision"><li v-for="(effect, index) in view.effects" :key="`${effectRevision}-${index}`">{{ effect.text }}<span v-if="effect.amount != null"> · {{ money(effect.amount) }}</span></li></ol></section>
        </aside>
      </div>

      <div v-if="decisionFocus" class="mn-modal-backdrop" @click="closeDecision" />
      <template v-if="tradeVisible">
        <div class="mn-modal-backdrop mn-modal-backdrop--trade" @click="closeTrade" />
        <div ref="tradePanel" class="mn-trade-focus" role="dialog" aria-modal="true" aria-label="双边交易" tabindex="-1">
          <monopoly-trade :view="view" :seats="seats" :human-seat="humanSeat" :disabled="locked" :readonly="readonly" :kinds="kinds" @action="request" @close="closeTrade" />
        </div>
      </template>
      <template v-if="diceFocus">
        <div class="mn-modal-backdrop mn-modal-backdrop--dice" @click="closeDice()" />
        <section ref="dicePanel" class="mn-dice-focus" role="dialog" aria-modal="true" aria-label="掷骰" tabindex="-1">
          <header class="mn-line"><div><span class="mn-kicker">服务端确认点数</span><h3>{{ dicePending ? '正在掷骰' : diceConfirmed ? '骰子结果' : '等待掷骰' }}</h3></div><button type="button" data-modal-close="dice" @click="closeDice()">关闭</button></header>
          <monopoly-dice :values="view.dice.length ? view.dice : [1, 1]" :rolling="dicePending || diceAnimating" :reduced-motion="reducedMotion" size="modal" />
          <p v-if="dicePending" class="mn-muted" role="status">等待服务端确认…</p>
          <p v-else-if="diceConfirmed && view.dice.length" class="mn-dice-result" role="status">已确认 <strong>{{ view.dice.join(' + ') }} = {{ diceTotal(view.dice) }}</strong></p>
          <p v-else class="mn-muted" role="status">未收到确认，请关闭后同步状态再试。</p>
          <div class="mn-actions"><button type="button" class="mn-primary" data-modal-close="dice-continue" @click="closeDice()">继续</button></div>
        </section>
      </template>
    </template>
  </section>
</template>
