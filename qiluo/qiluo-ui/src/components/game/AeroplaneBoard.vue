<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import MonopolyDice from './MonopolyDice.vue'
import { DICE_ROLL_MS } from './diceMotion'
import { assignSeatThemes, seatMood, seatThinking } from './chibi/chibiThemes'
const props = defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; disabled?: boolean; busy?: boolean; readonly?: boolean; reducedMotion?: boolean }>()
const emit = defineEmits<{ action: [value: GameAction] }>()
const selected = ref<number>()
// 每象限十三个独立航点；旋转后的下一象限不能重复前一象限的末点。
const quadrant: [number, number][] = [[0,6],[1,6],[2,6],[3,6],[4,6],[5,6],[6,5],[6,4],[6,3],[6,2],[6,1],[6,0],[7,0]]
function rotate(point: [number, number], turns: number): [number, number] {
  let [x, y] = point
  for (let turn = 0; turn < turns; turn += 1) [x, y] = [14 - y, x]
  return [x, y]
}
const route = Array.from({ length: 52 }, (_, index) => {
  const point = rotate(quadrant[index % 13]!, Math.floor(index / 13))
  return { index, x: 24 + point[0] * 24, y: 24 + point[1] * 24 }
})
const airports = [[60, 72], [288, 72], [288, 300], [60, 300]] as const
const teams = ['A', 'B', 'C', 'D']
const colors = ['var(--ql-game-team-0)', 'var(--ql-game-team-1)', 'var(--ql-game-team-2)', 'var(--ql-game-team-3)']
const seatThemes = computed(() => assignSeatThemes(props.seats, props.humanSeat))
const themeFor = (seat: number) => seatThemes.value[seat] ?? 'ocean'
const moodFor = (seat: number) => seatMood(props.state, seat)
const thinkingFor = (seat: number) => seatThinking(props.state, seat, props.humanSeat, !!props.readonly)
function position(seat: number, piece: number, progress: number) {
  if (progress < 0) { const airport = airports[seat % 4]!; return { x: airport[0] + (piece % 2) * 28, y: airport[1] + Math.floor(piece / 2) * 28 } }
  if (progress >= 52) {
    const point = rotate([Math.min(6, progress - 51), 7], seat)
    return { x: 24 + point[0] * 24, y: 24 + point[1] * 24 }
  }
  return route[(progress + seat * 13) % 52]!
}
// 仅投影展示路线，不生成随机数、判定碰撞或修改权威局面。
function progressPath(progress: number, dice: number) {
  if (!Number.isInteger(dice) || dice < 1 || dice > 6 || progress >= 57) return [progress]
  if (progress < 0) return dice === 6 ? [-1, 0] : [-1]
  const path = [progress]
  let direction = 1
  for (let step = 0; step < dice; step += 1) {
    if (progress === 57) direction = -1
    progress += direction
    path.push(progress)
  }
  if (progress < 52 && progress % 4 === 3 && progress + 4 < 52) { progress += 4; path.push(progress) }
  if (progress === 18) path.push(30)
  return path
}
const planes = computed(() => props.seats.flatMap((seat) => (props.state.pieces?.[seat.seat] ?? []).map((progress, piece) => ({ seat: seat.seat, piece, progress, key: `${seat.seat}-${piece}`, ...position(seat.seat, piece, progress) }))))
const myPlanes = computed(() => planes.value.filter((plane) => plane.seat === props.humanSeat))
const rollPhase = (state: GameState) => ['ROLL', 'ROLLING'].includes(state.phase.toUpperCase())
const rolling = computed(() => rollPhase(props.state))
const movable = (piece: number) => !props.disabled && !props.busy && !props.readonly && !props.state.finished && !rolling.value && (props.state.movablePieces ?? []).includes(piece)
const selectedPlane = computed(() => myPlanes.value.find((plane) => plane.piece === selected.value))
const previewSteps = computed(() => selectedPlane.value ? progressPath(selectedPlane.value.progress, props.state.dice ?? 0) : [])
const previewPath = computed(() => {
  const plane = selectedPlane.value
  return plane ? previewSteps.value.map((step) => position(plane.seat, plane.piece, step)).map((point) => `${point.x},${point.y}`).join(' ') : ''
})
const previewLabel = computed(() => {
  const plane = selectedPlane.value
  if (!plane) return rolling.value ? '掷出 6 点可以起飞' : '选择高亮飞机，再确认移动'
  const end = previewSteps.value.at(-1) ?? plane.progress
  const special = previewSteps.value.some((step, index, list) => index > 0 && Math.abs(step - list[index - 1]!) > 1)
  const bounce = previewSteps.value.some((step, index, list) => index > 0 && step < list[index - 1]!)
  return `${plane.piece + 1} 号预览：${plane.progress < 0 ? '机场起飞' : `航程 ${plane.progress}`} → ${end === 57 ? '终点' : `航程 ${end}`}${special ? '（含跳跃 / 捷径）' : bounce ? '（终点反弹）' : ''}，以服务端确认为准`
})
const displayPositions = ref<Record<string, { x: number; y: number }>>({})
const feedback = ref('')
const diceAnimating = ref(false)
const rollPending = ref(false)
const diceLabel = computed(() => rollPending.value || diceAnimating.value
  ? '骰子翻滚中，等待服务端确认'
  : props.state.dice ? `服务端骰子结果 ${props.state.dice} 点` : '等待掷骰')
let stepTimer: ReturnType<typeof setTimeout> | undefined
let diceTimer: ReturnType<typeof setTimeout> | undefined
let rollGuardTimer: ReturnType<typeof setTimeout> | undefined
let rollGeneration = 0
function clearAnimation() {
  clearTimeout(stepTimer)
  clearTimeout(diceTimer)
  clearTimeout(rollGuardTimer)
  stepTimer = undefined
  diceTimer = undefined
  rollGuardTimer = undefined
  displayPositions.value = {}
  diceAnimating.value = false
  rollPending.value = false
}
const skipMotion = () => props.reducedMotion || props.readonly || document.hidden
function roll() {
  if (props.disabled || props.busy || props.readonly || props.state.finished) return
  rollGeneration += 1
  if (!skipMotion()) {
    rollPending.value = true
    clearTimeout(rollGuardTimer)
    rollGuardTimer = setTimeout(() => { rollPending.value = false; rollGuardTimer = undefined }, 12_000)
  }
  emit('action', { type: 'ROLL' })
}
// 提交失败或取消时不会出现新骰子，短暂等待后收回翻滚态。
watch(() => props.busy, (busy) => {
  if (busy || !rollPending.value) return
  const generation = rollGeneration
  setTimeout(() => {
    if (generation !== rollGeneration || !rollPending.value || diceAnimating.value) return
    rollPending.value = false
    clearTimeout(rollGuardTimer)
    rollGuardTimer = undefined
  }, 500)
})
const visualState = (state: GameState) => JSON.stringify([state.pieces, state.turn, state.phase, state.dice, state.consecutiveSixes, state.movablePieces, state.finished])
watch(() => props.state, (next, previous) => {
  // 只更新任务或同步相同局面时保留尚未确认的预选。
  if (previous && visualState(next) === visualState(previous)) return
  selected.value = undefined
  clearAnimation()
  if (!previous) return
  // 仅确认的掷骰结果触发动画；MOVE 转 ROLL 不代表又掷了一次。
  const confirmedRoll = rollPhase(previous) && next.dice && (previous.phase !== next.phase || previous.dice !== next.dice || previous.consecutiveSixes !== next.consecutiveSixes || previous.turn !== next.turn)
  if (confirmedRoll) {
    rollPending.value = false
    clearTimeout(rollGuardTimer)
    rollGuardTimer = undefined
    if (!skipMotion()) {
      diceAnimating.value = true
      diceTimer = setTimeout(() => { diceAnimating.value = false; diceTimer = undefined }, DICE_ROLL_MS)
    }
  }
  const moved = planes.value.filter((plane) => previous.pieces?.[plane.seat]?.[plane.piece] !== plane.progress)
  if (!moved.length) {
    if (confirmedRoll) feedback.value = `${teams[previous.turn]} 阵营掷出 ${next.dice} 点；${next.turn !== previous.turn ? '本回合已结束' : '请选择可走飞机'}`
    return
  }
  const notices: string[] = []
  const tracks: { key: string; points: { x: number; y: number }[] }[] = []
  for (const plane of moved) {
    const from = previous.pieces?.[plane.seat]?.[plane.piece]
    if (from == null) continue
    if (plane.progress < 0) notices.push(`${teams[plane.seat]}${plane.piece + 1} 被撞回机场`)
    else if (plane.progress === 57) notices.push(`${teams[plane.seat]}${plane.piece + 1} 已抵达终点`)
    else if (from < 0) notices.push(`${teams[plane.seat]}${plane.piece + 1} 起飞成功`)
    else notices.push(`${teams[plane.seat]}${plane.piece + 1} 已移动至航程 ${plane.progress}`)
    const steps = progressPath(from, previous.dice ?? 0)
    // 重连可能跨越多个事件，仅对与已确认落点一致的一步移动播放动画。
    if (!rollPhase(previous) && plane.seat === previous.turn && steps.at(-1) === plane.progress && !skipMotion()) {
      tracks.push({ key: plane.key, points: steps.map((step) => position(plane.seat, plane.piece, step)) })
    }
  }
  feedback.value = notices.join('；')
  if (!tracks.length) return
  let step = 0
  const advance = () => {
    if (skipMotion()) { clearAnimation(); return }
    displayPositions.value = Object.fromEntries(tracks.map((track) => [track.key, track.points[Math.min(step, track.points.length - 1)]!]))
    step += 1
    if (tracks.some((track) => step < track.points.length)) stepTimer = setTimeout(advance, 115)
    else stepTimer = setTimeout(() => { displayPositions.value = {}; stepTimer = undefined }, 130)
  }
  advance()
})
function transform(plane: (typeof planes.value)[number]) {
  const point = displayPositions.value[plane.key] ?? plane
  // 叠放飞机仅在视觉上错开，身份始终使用席位与飞机编号。
  const stack = planes.value.filter((item) => item.x === plane.x && item.y === plane.y)
  const offset = stack.length > 1 && !displayPositions.value[plane.key] ? (stack.findIndex((item) => item.key === plane.key) - (stack.length - 1) / 2) * 7 : 0
  return `translate(${point.x + offset}px, ${point.y + offset}px)`
}
function confirmMove() { if (selected.value != null && movable(selected.value)) emit('action', { type: 'MOVE', piece: selected.value }) }
const visibility = () => { if (document.hidden) clearAnimation() }
watch(() => props.reducedMotion, (value) => { if (value) clearAnimation() })
onMounted(() => { document.addEventListener('visibilitychange', visibility) })
onDeactivated(clearAnimation)
onBeforeUnmount(() => { clearAnimation(); document.removeEventListener('visibilitychange', visibility) })
</script>

<template>
  <section class="ql-flight" aria-label="飞行棋棋盘">
    <div class="ql-board-caption"><span>七洛经典航线</span><span>{{ seats.length }} 个阵营 · 每方 4 架</span></div>
    <div class="ql-flight-frame ql-bt-lattice">
      <span class="ql-bt-stud ql-flight-stud ql-flight-stud--tl" aria-hidden="true" />
      <span class="ql-bt-stud ql-flight-stud ql-flight-stud--tr" aria-hidden="true" />
      <span class="ql-bt-stud ql-flight-stud ql-flight-stud--bl" aria-hidden="true" />
      <span class="ql-bt-stud ql-flight-stud ql-flight-stud--br" aria-hidden="true" />
      <span class="ql-bt-corner ql-bt-corner--tl" aria-hidden="true" />
      <span class="ql-bt-corner ql-bt-corner--tr" aria-hidden="true" />
      <span class="ql-bt-corner ql-bt-corner--bl" aria-hidden="true" />
      <span class="ql-bt-corner ql-bt-corner--br" aria-hidden="true" />
      <svg viewBox="0 0 384 384" class="ql-flight-map" role="img" aria-label="52 格公共航线，52 至 57 为私有终点航道；使用下方飞机按钮选择">
      <rect x="1" y="1" width="382" height="382" rx="8" fill="var(--bt-face-tinted, var(--bt-face))" stroke="var(--bt-line)" />
      <!-- 几何底纹：虚线内框、中心同心环与四角扇形 -->
      <rect x="10" y="10" width="364" height="364" rx="10" fill="none" stroke="var(--bt-line)" stroke-width=".7" stroke-dasharray="2 6" opacity=".55" />
      <circle class="ql-flight-ring" cx="192" cy="192" r="62" />
      <circle class="ql-flight-ring" cx="192" cy="192" r="44" />
      <path class="ql-flight-decor" d="M1 74 A73 73 0 0 0 74 1 L1 1 Z" />
      <path class="ql-flight-decor" d="M383 74 A73 73 0 0 1 310 1 L383 1 Z" />
      <path class="ql-flight-decor" d="M310 383 A73 73 0 0 1 383 310 L383 383 Z" />
      <path class="ql-flight-decor" d="M74 383 A73 73 0 0 0 1 310 L1 383 Z" />
      <g v-for="(airport, seat) in airports" :key="seat"><rect :x="airport[0] - 27" :y="airport[1] - 32" width="84" height="88" rx="12" :fill="colors[seat]" opacity=".1" :stroke="colors[seat]" stroke-opacity=".38" stroke-dasharray="4 3" /><text :x="airport[0] + 14" :y="airport[1] - 17" text-anchor="middle" font-size="9" :fill="colors[seat]">{{ teams[seat] }} / {{ seats.find(item => item.seat === seat)?.human ? '我的机场' : '机场' }}</text><circle v-for="piece in [0,1,2,3]" :key="piece" :cx="airport[0] + piece % 2 * 28" :cy="airport[1] + Math.floor(piece / 2) * 28" r="10" fill="var(--bt-white)" :stroke="colors[seat]" opacity=".7" /></g>
      <g v-for="cell in route" :key="cell.index"><rect :x="cell.x - 10" :y="cell.y - 10" width="20" height="20" rx="5" :fill="colors[(cell.index + 1) % 4]" opacity=".17" /><text :x="cell.x" :y="cell.y + 3" text-anchor="middle" font-size="8" :fill="colors[(cell.index + 1) % 4]">{{ teams[(cell.index + 1) % 4] }}</text></g>
      <g v-for="seat in [0,1,2,3]" :key="`lane-${seat}`"><rect v-for="step in [52,53,54,55,56,57]" :key="step" :x="position(seat, 0, step).x - 8" :y="position(seat, 0, step).y - 8" width="16" height="16" rx="4" :fill="colors[seat]" opacity=".35" /><circle :cx="position(seat, 0, 0).x" :cy="position(seat, 0, 0).y" r="11" fill="none" :stroke="colors[seat]" stroke-width="2" /><circle :cx="position(seat, 0, 0).x" :cy="position(seat, 0, 0).y" r="15" fill="none" :stroke="colors[seat]" stroke-width=".7" stroke-dasharray="2 2" opacity=".6" /><text :x="position(seat, 0, 0).x" :y="position(seat, 0, 0).y - 13" text-anchor="middle" font-size="8" :fill="colors[seat]">{{ teams[seat] }} 起点</text><path :d="`M${position(seat,0,18).x} ${position(seat,0,18).y}L${position(seat,0,30).x} ${position(seat,0,30).y}`" :stroke="colors[seat]" opacity=".25" stroke-dasharray="2 5" /></g>
      <g class="ql-flight-goal" transform="translate(192 192)">
        <circle r="18" fill="var(--bt-white)" stroke="var(--bt-line)" />
        <circle r="11" fill="none" stroke="var(--bt-line)" stroke-width=".7" stroke-dasharray="2 2" />
        <text y="3" text-anchor="middle" font-size="8" fill="var(--ql-text-secondary)">终点</text>
      </g>
      <polyline v-if="previewPath" :points="previewPath" fill="none" :stroke="colors[humanSeat]" stroke-width="4" stroke-dasharray="3 5" />
      <g v-for="plane in planes" :key="plane.key" class="ql-plane" :style="{ transform: transform(plane) }" @click="movable(plane.piece) && plane.seat === humanSeat ? selected = plane.piece : undefined"><title>{{ teams[plane.seat] }} 阵营 {{ plane.piece + 1 }} 号飞机 · {{ plane.progress < 0 ? '机场' : `航程 ${plane.progress}` }}</title><circle v-if="movable(plane.piece) && plane.seat === humanSeat" r="13" fill="var(--bt-white)" :stroke="colors[plane.seat]" stroke-width="2" :stroke-dasharray="selected === plane.piece ? undefined : '3 2'" /><path d="M0 -11L3 -3L10 2V5L3 2V8L6 10V12L0 10L-6 12V10L-3 8V2L-10 5V2L-3 -3Z" :fill="colors[plane.seat]" stroke="var(--bt-white)" stroke-width="1" /><text x="7" y="-7" font-size="8" font-weight="700" fill="var(--ql-text)">{{ teams[plane.seat] }}{{ plane.piece + 1 }}</text></g>
      </svg>
      <span class="ql-bt-plaque ql-flight-plaque" aria-hidden="true">七洛 · 飞行棋</span>
    </div>
    <div class="ql-flight-legend" aria-label="阵营席位">
      <div v-for="seat in seats" :key="seat.seat" class="ql-flight-seat" :class="{ current: state.turn === seat.seat && !state.finished }">
        <chibi-avatar :theme="themeFor(seat.seat)" :mood="moodFor(seat.seat)" :thinking="thinkingFor(seat.seat)" :interactive="!readonly" :reduced-motion="reducedMotion" :label="`戳一戳${seat.name}`" />
        <span class="ql-flight-seat-meta"><strong><i :style="{ background: colors[seat.seat] }" />{{ teams[seat.seat] }} · {{ seat.human ? '我' : seat.name }}</strong><small>{{ seat.personality || 'AI 阵营' }}</small></span>
      </div>
    </div>
    <p v-if="feedback" class="ql-flight-feedback" role="status">{{ feedback }}</p>
    <div class="ql-flight-status"><monopoly-dice :values="state.dice ? [state.dice] : [1]" size="compact" :rolling="rollPending || diceAnimating" :reduced-motion="reducedMotion" :label="diceLabel" /><div><strong>{{ state.finished ? '本局航程结束' : rollPending ? '骰子翻滚中' : rolling ? '准备掷骰' : state.dice ? `已掷出 ${state.dice} 点` : '等待回合' }}</strong><p class="ql-muted">{{ state.consecutiveSixes ? `连续 ${state.consecutiveSixes} 次六点` : '骰子与落点以服务端结果为准' }}</p></div><n-button v-if="!readonly && rolling" type="primary" :disabled="disabled || busy || state.finished" :loading="busy" @click="roll">掷骰子</n-button></div>
    <div v-if="!readonly" class="ql-flight-selection"><div class="ql-plane-options"><button v-for="plane in myPlanes" :key="plane.key" class="ql-plane-option" type="button" :class="{ selected: selected === plane.piece }" :disabled="!movable(plane.piece)" :aria-pressed="selected === plane.piece" @click="selected = plane.piece"><strong>{{ plane.piece + 1 }} 号飞机</strong><span>{{ plane.progress < 0 ? '待起飞' : plane.progress === 57 ? '已抵达' : `航程 ${plane.progress}` }}</span></button></div><div class="ql-board-controls"><p class="ql-muted" aria-live="polite">{{ previewLabel }}</p><div class="ql-actions"><n-button v-if="selected != null" :disabled="busy" @click="selected = undefined">取消</n-button><n-button type="primary" :disabled="selected == null || !movable(selected)" :loading="busy" @click="confirmMove">确认移动</n-button></div></div></div>
  </section>
</template>
