<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import {
  checkersHoles, checkersPointLabel, checkersZones,
  draftIsComplete, legalPaths, nextStepKeys, pointKey, samePoint,
  type CheckersPoint,
} from './checkersUi'
import './Checkers.scss'

const props = withDefaults(defineProps<{
  state: GameState
  humanSeat: number
  seats?: GameSeat[]
  disabled?: boolean
  busy?: boolean
  readonly?: boolean
  reducedMotion?: boolean
}>(), { seats: () => [], reducedMotion: false })
const emit = defineEmits<{ action: [value: GameAction] }>()

const holes = checkersHoles()
const holeSet = new Set(holes.map(pointKey))
const zones = checkersZones()
const startASet = new Set(zones.startA.map(pointKey))
const startBSet = new Set(zones.startB.map(pointKey))
const myStart = computed(() => props.humanSeat === 0 ? startASet : startBSet)
const myGoal = computed(() => props.humanSeat === 0 ? startBSet : startASet)
const cells = computed(() => Array.from({ length: 17 }, (_, row) =>
  Array.from({ length: 17 }, (_, col) => ({ row, col, key: `${row}-${col}`, pk: `${row},${col}`, valid: holeSet.has(`${row},${col}`) })),
).flat())
const details = computed(() => props.state.checkers)
const paths = computed(() => legalPaths(details.value?.legalMoves ?? []))
const interactive = computed(() => !props.disabled && !props.busy && !props.readonly && !props.state.finished && props.state.turn === props.humanSeat)
const humanColor = computed(() => props.humanSeat === 0 ? 1 : 2)
const progress = computed(() => details.value?.progress ?? [0, 0])
const humanProgress = computed(() => progress.value[props.humanSeat] ?? 0)
const opponentProgress = computed(() => progress.value[1 - props.humanSeat] ?? 0)
const selected = ref<CheckersPoint>()
const draft = ref<CheckersPoint[]>([])
const boardEl = ref<HTMLElement>()
const note = ref('')
const ghost = ref<CheckersPoint>()
const cursor = ref<CheckersPoint>(holes.find((point) => boardValue(point) === humanColor.value) ?? holes[0]!)
let noteTimer: ReturnType<typeof setTimeout> | undefined
let ghostTimer: ReturnType<typeof setTimeout> | undefined
let ghostKey = JSON.stringify(props.state.checkers?.lastMove?.path ?? [])

const targets = computed(() => nextStepKeys(paths.value, draft.value))
const canConfirm = computed(() => draftIsComplete(paths.value, draft.value))
const draftKeys = computed(() => new Set(draft.value.map(pointKey)))
const lastPath = computed(() => details.value?.lastMove?.path ?? [])
const lastPoints = computed(() => lastPath.value.map((point) => `${point.col + 0.5},${point.row + 0.5}`).join(' '))
const draftPoints = computed(() => draft.value.map((point) => `${point.col + 0.5},${point.row + 0.5}`).join(' '))
const starPoints = computed(() => Array.from({ length: 12 }, (_, index) => {
  const angle = (-90 + index * 30) * Math.PI / 180
  const radius = index % 2 === 0 ? 46 : 24
  return `${50 + Math.cos(angle) * radius},${50 + Math.sin(angle) * radius}`
}).join(' '))
/** 几何星盘辐条：从中心指向六个内凹顶点，配合同心环强化六角星结构。 */
const starSpokes = Array.from({ length: 6 }, (_, index) => {
  const angle = (-60 + index * 60) * Math.PI / 180
  return { x: 50 + Math.cos(angle) * 24, y: 50 + Math.sin(angle) * 24 }
})
/** 凸包：把阵地洞位中心转换为 100×100 画布上的多边形顶点（单调链算法）。 */
function convexHull(points: { x: number; y: number }[]) {
  const sorted = [...points].sort((a, b) => a.x - b.x || a.y - b.y)
  const cross = (o: { x: number; y: number }, a: { x: number; y: number }, b: { x: number; y: number }) => (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
  const lower: { x: number; y: number }[] = []
  for (const point of sorted) {
    while (lower.length >= 2 && cross(lower[lower.length - 2]!, lower[lower.length - 1]!, point) <= 0) lower.pop()
    lower.push(point)
  }
  const upper: { x: number; y: number }[] = []
  for (let index = sorted.length - 1; index >= 0; index -= 1) {
    const point = sorted[index]!
    while (upper.length >= 2 && cross(upper[upper.length - 2]!, upper[upper.length - 1]!, point) <= 0) upper.pop()
    upper.push(point)
  }
  return [...lower.slice(0, -1), ...upper.slice(0, -1)]
}
/** 阵地中心 → 星盘 SVG 坐标；与 17×17 网格格子中心一一对应。 */
const zoneCenter = (point: CheckersPoint) => ({ x: (point.col + 0.5) * 100 / 17, y: (point.row + 0.5) * 100 / 17 })
const zonePoints = (points: CheckersPoint[]) => convexHull(points.map(zoneCenter)).map((point) => `${point.x.toFixed(1)},${point.y.toFixed(1)}`).join(' ')
const homeZoneA = zonePoints(zones.startA)
const homeZoneB = zonePoints(zones.startB)
const ghostClass = computed(() => 1 - props.state.turn === 0 ? 'p0' : 'p1')
const ghostStyle = computed(() => ghost.value ? {
  left: `${((ghost.value.col + 0.5) / 17) * 100}%`,
  top: `${((ghost.value.row + 0.5) / 17) * 100}%`,
} : {})

function boardValue(point: CheckersPoint) {
  return props.state.board?.[point.row]?.[point.col] ?? 0
}
function marbleClass(point: CheckersPoint) {
  return boardValue(point) === 1 ? 'p0' : 'p1'
}
function goalClass(point: CheckersPoint) {
  const key = pointKey(point)
  return startASet.has(key) ? 'goal-a' : startBSet.has(key) ? 'goal-b' : ''
}
function ariaLabel(point: CheckersPoint) {
  const value = boardValue(point)
  const stone = value === 1 ? '一号弹珠' : value === 2 ? '二号弹珠' : '空位'
  const key = pointKey(point)
  const zone = myGoal.value.has(key) ? '，你的目标阵地' : myStart.value.has(key) ? '，你的起点' : ''
  const target = targets.value.has(key) ? '，可落点' : ''
  return `中国跳棋 ${checkersPointLabel(point)}，${stone}${zone}${target}`
}
function showNote(message: string) {
  clearTimeout(noteTimer)
  note.value = message
  noteTimer = setTimeout(() => { note.value = '' }, 1600)
}
function choose(point: CheckersPoint) {
  cursor.value = point
  if (!interactive.value) return
  if (boardValue(point) === humanColor.value) {
    if (!paths.value.some((path) => samePoint(path[0], point))) {
      clear()
      showNote('该弹珠当前没有合法走法')
      return
    }
    const start = { row: point.row, col: point.col }
    selected.value = start
    draft.value = [start]
    note.value = ''
    return
  }
  if (!draft.value.length) { showNote('先选择你的弹珠'); return }
  if (!targets.value.has(pointKey(point))) { showNote('请选择高亮落点，或完成当前连跳'); return }
  draft.value = [...draft.value, { row: point.row, col: point.col }]
  note.value = ''
}
function clear() {
  selected.value = undefined
  draft.value = []
}
function confirm() {
  if (!interactive.value || !canConfirm.value) return
  emit('action', { type: 'CHECKERS_MOVE', path: draft.value.map((point) => ({ ...point })) })
}
function keyboard(event: KeyboardEvent) {
  if (event.key === 'Escape') { clear(); return }
  const offsets: Record<string, [number, number]> = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }
  const offset = offsets[event.key]
  if (!offset) return
  event.preventDefault()
  let row = cursor.value.row + offset[0]
  let col = cursor.value.col + offset[1]
  while (row >= 0 && row < 17 && col >= 0 && col < 17) {
    const key = `${row},${col}`
    if (holeSet.has(key)) {
      cursor.value = { row, col }
      boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${key}"]`)?.focus()
      return
    }
    row += offset[0]
    col += offset[1]
  }
}
function stepGhost(path: CheckersPoint[]) {
  let index = 0
  const step = () => {
    ghost.value = path[index]
    index += 1
    if (index < path.length) ghostTimer = setTimeout(step, 140)
    else ghostTimer = setTimeout(() => { ghost.value = undefined }, 160)
  }
  step()
}
watch(() => JSON.stringify(props.state.checkers?.lastMove?.path ?? []), (key) => {
  if (key === ghostKey) return
  ghostKey = key
  clearTimeout(ghostTimer)
  ghost.value = undefined
  if (!props.reducedMotion) stepGhost(props.state.checkers?.lastMove?.path ?? [])
}, { flush: 'post' })
watch(() => JSON.stringify([props.state.checkers?.lastMove?.path, props.state.turn, props.state.finished]), () => { clear() })
onBeforeUnmount(() => {
  clearTimeout(noteTimer)
  clearTimeout(ghostTimer)
})
</script>

<template>
  <section class="ql-checkers ql-cn" :class="{ 'is-reduced': reducedMotion }" aria-label="中国跳棋棋盘">
    <header class="ql-board-caption ql-checkers-caption">
      <div><strong>中国跳棋</strong><span>2 人 · 121 洞 · 先填满对方三角阵地者胜</span></div>
      <span class="ql-chip">你 {{ humanProgress }}/10 · 对手 {{ opponentProgress }}/10</span>
    </header>
    <div class="ql-checkers-progress" aria-label="弹珠进度">
      <div class="ql-checkers-bar">
        <div class="ql-checkers-bar-label"><span>你</span><strong class="mono">{{ humanProgress }}/10</strong></div>
        <div class="ql-checkers-track"><div class="ql-checkers-fill" :class="{ p1: humanSeat === 1 }" :style="{ width: `${humanProgress * 10}%` }" /></div>
      </div>
      <div class="ql-checkers-bar">
        <div class="ql-checkers-bar-label"><span>对手</span><strong class="mono">{{ opponentProgress }}/10</strong></div>
        <div class="ql-checkers-track"><div class="ql-checkers-fill" :class="{ p1: humanSeat === 0 }" :style="{ width: `${opponentProgress * 10}%` }" /></div>
      </div>
    </div>
    <div class="ql-checkers-scroll">
      <div class="ql-cn-frame ql-board-material ql-checkers-frame ql-bt-lattice">
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--tl" />
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--tr" />
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--bl" />
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--br" />
        <span class="ql-bt-corner ql-bt-corner--tl" aria-hidden="true" />
        <span class="ql-bt-corner ql-bt-corner--tr" aria-hidden="true" />
        <span class="ql-bt-corner ql-bt-corner--bl" aria-hidden="true" />
        <span class="ql-bt-corner ql-bt-corner--br" aria-hidden="true" />
        <div ref="boardEl" class="ql-cn-surface" @keydown="keyboard">
          <svg class="ql-cn-star" viewBox="0 0 100 100" aria-hidden="true">
            <polygon class="ql-cn-home ql-cn-home--a" :points="homeZoneA" />
            <polygon class="ql-cn-home ql-cn-home--b" :points="homeZoneB" />
            <polygon :points="starPoints" />
            <circle class="ql-cn-ring" cx="50" cy="50" r="38" />
            <circle class="ql-cn-ring" cx="50" cy="50" r="22" />
            <g class="ql-cn-spokes">
              <line v-for="(spoke, index) in starSpokes" :key="`spoke-${index}`" x1="50" y1="50" :x2="spoke.x.toFixed(2)" :y2="spoke.y.toFixed(2)" />
            </g>
            <circle cx="50" cy="50" r="3.2" />
          </svg>
          <div class="ql-cn-grid" role="group" aria-label="方向键移动，回车选子或落点，底部确认连跳">
            <div v-for="cell in cells" :key="cell.key" class="ql-cn-cell">
              <button v-if="cell.valid" type="button" class="ql-cn-hole" :data-cell="cell.key"
                :tabindex="cursor.row === cell.row && cursor.col === cell.col ? 0 : -1"
                :aria-label="ariaLabel(cell)" :aria-disabled="!interactive"
                :aria-pressed="selected ? samePoint(selected, cell) : false"
                @click="choose(cell)" @focus="cursor = { row: cell.row, col: cell.col }">
                <span class="ql-cn-face" :class="goalClass(cell)">
                  <span v-if="boardValue(cell)" class="ql-cn-marble" :class="marbleClass(cell)" />
                  <span v-if="selected && samePoint(selected, cell)" class="ql-cn-selected" />
                  <span v-if="targets.has(cell.pk)" class="ql-cn-target" :class="humanSeat === 1 ? 'p1' : ''" />
                  <span v-if="draftKeys.has(cell.pk) && !samePoint(draft[0], cell)" class="ql-cn-path-dot" />
                </span>
              </button>
            </div>
          </div>
          <svg v-if="lastPoints" class="ql-cn-path-overlay" viewBox="0 0 17 17" aria-hidden="true"><polyline class="last" :points="lastPoints" /></svg>
          <svg v-if="draftPoints" class="ql-cn-path-overlay" viewBox="0 0 17 17" aria-hidden="true"><polyline :points="draftPoints" /></svg>
          <span v-if="ghost" class="ql-cn-ghost" :class="ghostClass" :style="ghostStyle" />
        </div>
        <span class="ql-board-plaque ql-checkers-plaque">七洛 · 中国跳棋</span>
      </div>
    </div>
    <p v-if="note" class="ql-checkers-note" role="alert">{{ note }}</p>
    <div v-if="!readonly && !state.finished" class="ql-board-controls ql-checkers-controls">
      <div class="ql-checkers-hint" aria-live="polite">
        <strong>{{ canConfirm ? `可确认：${draft.length - 1} 跳` : draft.length ? '请继续选择落点' : '先选择你的弹珠' }}</strong>
        <p class="ql-muted">把 10 枚弹珠全部移入对方三角阵地；连跳可停在任意一跳后。</p>
      </div>
      <div class="ql-actions">
        <n-button v-if="draft.length" data-action="cancel" :disabled="!interactive || busy" @click="clear">取消</n-button>
        <n-button data-action="confirm" type="primary" :disabled="!interactive || !canConfirm || busy" :loading="busy" @click="confirm">确认落子</n-button>
      </div>
    </div>
  </section>
</template>
