<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import {
  capturesOf, checkersPointLabel, draftIsComplete, legalPaths, nextStepKeys, pointKey, samePoint,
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

const details = computed(() => props.state.checkers)
const board = computed(() => props.state.board ?? [])
const paths = computed(() => legalPaths(details.value?.legalMoves ?? []))
const interactive = computed(() => !props.disabled && !props.busy && !props.readonly && !props.state.finished && props.state.turn === props.humanSeat)
const humanColor = computed(() => props.humanSeat + 1)
const flipped = computed(() => props.humanSeat === 0)
const selected = ref<CheckersPoint>()
const draft = ref<CheckersPoint[]>([])
const cursor = ref<CheckersPoint>(findHumanCell())
const boardEl = ref<HTMLElement>()
const note = ref('')
const ghost = ref<CheckersPoint>()
let noteTimer: ReturnType<typeof setTimeout> | undefined
let ghostTimer: ReturnType<typeof setTimeout> | undefined
let ghostKey = JSON.stringify(props.state.checkers?.lastMove?.path ?? [])

const cells = computed(() => Array.from({ length: 8 }, (_, row) => Array.from({ length: 8 }, (_, col) => {
  const displayRow = flipped.value ? 7 - row : row
  const displayCol = flipped.value ? 7 - col : col
  return { row, col, key: `${row}-${col}`, pk: `${row},${col}`, displayRow, displayCol, dark: (row + col) % 2 === 1 }
})).flat())
const topLabels = computed(() => Array.from({ length: 8 }, (_, displayCol) => ({
  key: `c${displayCol}`, label: String.fromCharCode(65 + (flipped.value ? 7 - displayCol : displayCol)),
})))
const leftLabels = computed(() => Array.from({ length: 8 }, (_, displayRow) => ({
  key: `r${displayRow}`, label: String(flipped.value ? 8 - displayRow : displayRow + 1),
})))
const targets = computed(() => nextStepKeys(paths.value, draft.value))
const canConfirm = computed(() => draftIsComplete(paths.value, draft.value))
const draftKeys = computed(() => new Set(draft.value.map(pointKey)))
const draftCaptures = computed(() => new Set(capturesOf(draft.value).map(pointKey)))
const lastPath = computed(() => details.value?.lastMove?.path ?? [])
const lastPoints = computed(() => lastPath.value.map((point) => {
  const display = displayPoint(point)
  return `${display.col + 0.5},${display.row + 0.5}`
}).join(' '))
const draftPoints = computed(() => draft.value.map((point) => {
  const display = displayPoint(point)
  return `${display.col + 0.5},${display.row + 0.5}`
}).join(' '))
const ghostClass = computed(() => 1 - props.state.turn === 0 ? 'black' : 'white')
const ghostStyle = computed(() => {
  if (!ghost.value) return {}
  const display = displayPoint(ghost.value)
  return { left: `${((display.col + 0.5) / 8) * 100}%`, top: `${((display.row + 0.5) / 8) * 100}%` }
})
const humanKings = computed(() => details.value?.kings?.[props.humanSeat] ?? 0)
const opponentKings = computed(() => details.value?.kings?.[1 - props.humanSeat] ?? 0)
const humanCaptured = computed(() => details.value?.captured?.[props.humanSeat] ?? 0)
const opponentCaptured = computed(() => details.value?.captured?.[1 - props.humanSeat] ?? 0)
const promotedKey = computed(() => details.value?.lastMove?.promoted
  ? pointKey(details.value.lastMove.path[details.value.lastMove.path.length - 1]!)
  : '')

function boardValue(point: CheckersPoint) {
  return board.value[point.row]?.[point.col] ?? 0
}
function pieceColor(value: number) {
  return value > 2 ? value - 2 : value
}
function isKing(value: number) {
  return value > 2
}
function displayPoint(point: CheckersPoint) {
  return { row: flipped.value ? 7 - point.row : point.row, col: flipped.value ? 7 - point.col : point.col }
}
function findHumanCell(): CheckersPoint {
  for (let row = 0; row < 8; row += 1) {
    for (let col = 0; col < 8; col += 1) if ((row + col) % 2 === 1 && boardValue({ row, col }) === humanColor.value) return { row, col }
  }
  for (let row = 0; row < 8; row += 1) for (let col = 0; col < 8; col += 1) if ((row + col) % 2 === 1) return { row, col }
  return { row: 0, col: 1 }
}
function marbleClass(value: number) {
  return pieceColor(value) === 1 ? 'black' : 'white'
}
function ariaLabel(point: CheckersPoint) {
  const value = boardValue(point)
  const stone = value ? `${marbleClass(value) === 'black' ? '黑' : '白'}${isKing(value) ? '王' : '普通子'}` : '空位'
  const target = targets.value.has(pointKey(point)) ? '，可落点' : ''
  const capture = draftCaptures.value.has(pointKey(point)) ? '，将被吃' : ''
  return `国际跳棋 ${checkersPointLabel(point)}，${stone}${target}${capture}`
}
function showNote(message: string) {
  clearTimeout(noteTimer)
  note.value = message
  noteTimer = setTimeout(() => { note.value = '' }, 1600)
}
function choose(point: CheckersPoint) {
  cursor.value = point
  if (!interactive.value) return
  if (pieceColor(boardValue(point)) === humanColor.value && boardValue(point)) {
    if (!paths.value.some((path) => samePoint(path[0], point))) {
      clear()
      showNote('该棋子当前没有合法走法')
      return
    }
    const start = { row: point.row, col: point.col }
    selected.value = start
    draft.value = [start]
    note.value = ''
    return
  }
  if (!draft.value.length) { showNote('先选择你的棋子'); return }
  if (!targets.value.has(pointKey(point))) { showNote('请选择高亮落点，或完成当前连吃'); return }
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
  while (row >= 0 && row < 8 && col >= 0 && col < 8) {
    if ((row + col) % 2 === 1) {
      cursor.value = { row, col }
      boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${row}-${col}"]`)?.focus()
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
  <section class="ql-checkers ql-draughts" :class="{ 'is-reduced': reducedMotion }" aria-label="国际跳棋棋盘">
    <header class="ql-board-caption ql-checkers-caption">
      <div><strong>国际跳棋</strong><span>8×8 · 你执{{ humanSeat === 0 ? '黑' : '白' }} · 强制吃子与升王</span></div>
      <div class="ql-actions">
        <span v-if="details?.mustCapture" class="ql-dr-badge">必须吃子</span>
        <span class="ql-chip">{{ state.finished ? '终局' : state.turn === humanSeat ? '轮到你' : '对手行棋' }}</span>
      </div>
    </header>
    <div class="ql-dr-status">
      <span>你 · 王 <strong class="mono">{{ humanKings }}</strong> · 吃 <strong class="mono">{{ humanCaptured }}</strong></span>
      <span>对手 · 王 <strong class="mono">{{ opponentKings }}</strong> · 吃 <strong class="mono">{{ opponentCaptured }}</strong></span>
      <span v-if="details?.quietPlies" class="ql-muted">静着 {{ details.quietPlies }}/80</span>
    </div>
    <div class="ql-checkers-scroll">
      <div class="ql-dr-frame ql-board-material ql-checkers-frame ql-bt-lattice">
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--tl" />
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--tr" />
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--bl" />
        <span class="ql-brass-stud ql-checkers-stud ql-checkers-stud--br" />
        <span class="ql-bt-corner ql-bt-corner--tl" aria-hidden="true" />
        <span class="ql-bt-corner ql-bt-corner--tr" aria-hidden="true" />
        <span class="ql-bt-corner ql-bt-corner--bl" aria-hidden="true" />
        <span class="ql-bt-corner ql-bt-corner--br" aria-hidden="true" />
        <div class="ql-dr-board">
          <div class="ql-dr-top-labels" aria-hidden="true"><span v-for="label in topLabels" :key="label.key" class="ql-dr-coord">{{ label.label }}</span></div>
          <div class="ql-dr-middle">
            <div class="ql-dr-left-labels" aria-hidden="true"><span v-for="label in leftLabels" :key="label.key" class="ql-dr-coord">{{ label.label }}</span></div>
            <div ref="boardEl" class="ql-dr-surface" @keydown="keyboard">
              <div class="ql-dr-grid" role="group" aria-label="方向键移动，回车选子或落点，底部确认连吃">
                <div v-for="cell in cells" :key="cell.key" class="ql-dr-cell" :class="cell.dark ? 'dark' : 'light'" :style="{ gridRow: cell.displayRow + 1, gridColumn: cell.displayCol + 1 }">
                  <button v-if="cell.dark" type="button" class="ql-dr-playable" :data-cell="cell.key"
                    :tabindex="cursor.row === cell.row && cursor.col === cell.col ? 0 : -1"
                    :aria-label="ariaLabel(cell)" :aria-disabled="!interactive"
                    :aria-pressed="selected ? samePoint(selected, cell) : false"
                    @click="choose(cell)" @focus="cursor = { row: cell.row, col: cell.col }">
                    <span v-if="boardValue(cell)" class="ql-dr-piece" :class="[marbleClass(boardValue(cell)), { 'is-promoted': promotedKey === cell.pk }]">
                      <span v-if="isKing(boardValue(cell))" class="dr-crown" aria-hidden="true"><svg viewBox="0 0 24 18" fill="currentColor"><path d="M2 16L3 6L8 10L12 3L16 10L21 6L22 16Z" /></svg></span>
                    </span>
                    <span v-if="selected && samePoint(selected, cell)" class="ql-dr-selected" />
                    <span v-if="targets.has(cell.pk)" class="ql-dr-target" />
                    <span v-if="draftKeys.has(cell.pk) && !samePoint(draft[0], cell)" class="ql-dr-path-dot" />
                    <span v-if="draftCaptures.has(cell.pk)" class="ql-dr-capture" />
                  </button>
                </div>
              </div>
              <svg v-if="lastPoints" class="ql-dr-path-overlay" viewBox="0 0 8 8" aria-hidden="true"><polyline class="last" :points="lastPoints" /></svg>
              <svg v-if="draftPoints" class="ql-dr-path-overlay" viewBox="0 0 8 8" aria-hidden="true"><polyline :points="draftPoints" /></svg>
              <span v-if="ghost" class="ql-dr-ghost" :class="ghostClass" :style="ghostStyle" />
            </div>
          </div>
        </div>
        <span class="ql-board-plaque ql-checkers-plaque">七洛 · 国际跳棋</span>
      </div>
    </div>
    <p v-if="note" class="ql-checkers-note" role="alert">{{ note }}</p>
    <div v-if="!readonly && !state.finished" class="ql-board-controls ql-checkers-controls">
      <div class="ql-checkers-hint" aria-live="polite">
        <strong>{{ canConfirm ? `可确认：${draft.length - 1} 步` : draft.length ? '请继续选择落点' : '先选择你的棋子' }}</strong>
        <p class="ql-muted">有吃子时必须吃，连吃须走到不能再吃；普通子到达底线升王。</p>
      </div>
      <div class="ql-actions">
        <n-button v-if="draft.length" data-action="cancel" :disabled="!interactive || busy" @click="clear">取消</n-button>
        <n-button data-action="confirm" type="primary" :disabled="!interactive || !canConfirm || busy" :loading="busy" @click="confirm">确认落子</n-button>
      </div>
    </div>
  </section>
</template>
