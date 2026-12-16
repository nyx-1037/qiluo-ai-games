<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import './Go.scss'

const GO_COLUMNS = 'ABCDEFGHJKLMNOPQRST'
const goColumn = (col: number) => GO_COLUMNS[col] ?? '?'
const goPointLabel = (row: number, col: number) => `${goColumn(col)}${row + 1}`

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

const size = computed(() => props.state.go?.size ?? 9)
const board = computed(() => props.state.board ?? [])
const legalPoints = computed(() => props.state.go?.legalPoints ?? [])
const legalSet = computed(() => new Set(legalPoints.value.map((point) => `${point.row},${point.col}`)))
const captures = computed(() => props.state.go?.captures ?? [0, 0])
const lastMove = computed(() => props.state.go?.lastMove)
const koPoint = computed(() => props.state.go?.koPoint)
const territory = computed(() => props.state.go?.territory)
const score = computed(() => props.state.go?.score)
const endReason = computed(() => props.state.go?.endReason ?? '')
const humanStone = computed(() => props.humanSeat === 0 ? 1 : 2)
const humanName = computed(() => props.humanSeat === 0 ? '黑棋' : '白棋')
const interactive = computed(() => !props.disabled && !props.busy && !props.readonly && !props.state.finished && props.state.turn === props.humanSeat)
const selected = ref<{ row: number; col: number }>()
const hovered = ref<{ row: number; col: number }>()
const cursor = ref({ row: Math.floor((size.value - 1) / 2), col: Math.floor((size.value - 1) / 2) })
const boardEl = ref<HTMLElement>()
const note = ref('')
const zoomed = ref(false)
const resignOpen = ref(false)
const cells = computed(() => Array.from({ length: size.value }, (_, row) =>
  Array.from({ length: size.value }, (_, col) => ({ row, col, key: `${row}-${col}` }))).flat())
const letters = computed(() => Array.from({ length: size.value }, (_, col) => goColumn(col)))
const hoshi = computed<[number, number][]>(() => {
  const current = size.value
  if (current === 9) return [[2, 2], [2, 6], [6, 2], [6, 6], [4, 4]]
  if (current === 13) return [[3, 3], [3, 9], [9, 3], [9, 9], [6, 6]]
  return [3, 9, 15].flatMap((row) => [3, 9, 15].map((col) => [row, col] as [number, number]))
})
const viewBox = computed(() => `0 0 ${(size.value + 1) * 40} ${(size.value + 1) * 40}`)
const inset = computed(() => `${100 / (size.value + 1)}%`)
const gridStyle = computed(() => ({
  inset: inset.value,
  gridTemplateColumns: `repeat(${size.value}, 1fr)`,
  gridTemplateRows: `repeat(${size.value}, 1fr)`,
}))
const preview = computed(() => selected.value ?? hovered.value)
const loupeCenter = computed(() => selected.value ?? hovered.value)
const showLoupe = computed(() => size.value >= 13 && !!loupeCenter.value)
const loupeCells = computed(() => {
  const center = loupeCenter.value
  if (!center) return []
  return [-1, 0, 1].flatMap((rowOffset) => [-1, 0, 1].map((colOffset) => ({
    row: center.row + rowOffset, col: center.col + colOffset,
  }))).filter((point) => point.row >= 0 && point.row < size.value && point.col >= 0 && point.col < size.value)
    .map((point) => ({ ...point, x: 48 + (point.col - center.col) * 22, y: 48 + (point.row - center.row) * 22, stone: valueAt(point.row, point.col) }))
})
const turnLabel = computed(() => props.state.finished ? '终局' : props.state.turn === 0 ? '黑棋行棋' : '白棋行棋')

const vanishing = ref<{ row: number; col: number; stone: number }[]>([])
const vanishingMap = computed(() => new Map(vanishing.value.map((item) => [`${item.row},${item.col}`, item.stone])))
let previousBoard: number[][] | undefined
let vanishTimer: ReturnType<typeof setTimeout> | undefined
let noteTimer: ReturnType<typeof setTimeout> | undefined

watch(() => props.state.board?.map((line) => line.join('')).join('|'), () => {
  const next = props.state.board
  if (!next) return
  if (previousBoard) {
    const removed: { row: number; col: number; stone: number }[] = []
    for (let row = 0; row < next.length; row += 1) {
      for (let col = 0; col < next.length; col += 1) {
        const before = previousBoard[row]?.[col] ?? 0
        const after = next[row]?.[col] ?? 0
        if (before !== 0 && after === 0) removed.push({ row, col, stone: before })
      }
    }
    if (removed.length) {
      clearTimeout(vanishTimer)
      if (props.reducedMotion) vanishing.value = []
      else {
        vanishing.value = removed
        vanishTimer = setTimeout(() => { vanishing.value = [] }, 220)
      }
    }
  }
  previousBoard = next.map((line) => [...line])
}, { immediate: true })

watch(() => JSON.stringify([props.state.go?.lastMove, props.state.turn, props.state.finished, props.state.go?.legalPoints.length]), () => {
  selected.value = undefined
  hovered.value = undefined
})
watch(size, () => { cursor.value = { row: Math.floor((size.value - 1) / 2), col: Math.floor((size.value - 1) / 2) } })
watch(() => props.state.finished, (finished) => { if (finished) resignOpen.value = false })

function valueAt(row: number, col: number) {
  return board.value[row]?.[col] ?? 0
}
function isLast(cell: { row: number; col: number }) {
  return lastMove.value?.row === cell.row && lastMove.value?.col === cell.col
}
function isKo(cell: { row: number; col: number }) {
  return valueAt(cell.row, cell.col) === 0 && koPoint.value?.row === cell.row && koPoint.value?.col === cell.col
}
function territoryAt(cell: { row: number; col: number }) {
  if (valueAt(cell.row, cell.col) !== 0) return 0
  return territory.value?.[cell.row]?.[cell.col] ?? 0
}
function previewAt(cell: { row: number; col: number }) {
  const point = preview.value
  const key = `${cell.row},${cell.col}`
  return !!point && point.row === cell.row && point.col === cell.col && valueAt(cell.row, cell.col) === 0 && legalSet.value.has(key)
}
function showLegal(cell: { row: number; col: number }) {
  if (!interactive.value || valueAt(cell.row, cell.col) !== 0 || !legalSet.value.has(`${cell.row},${cell.col}`)) return false
  if (size.value <= 9) return true
  if (selected.value && selected.value.row === cell.row && selected.value.col === cell.col) return true
  if (hovered.value) return Math.abs(hovered.value.row - cell.row) <= 1 && Math.abs(hovered.value.col - cell.col) <= 1
  return false
}
function ariaLabel(cell: { row: number; col: number }) {
  const value = valueAt(cell.row, cell.col)
  const stone = value === 1 ? '黑棋' : value === 2 ? '白棋' : '空位'
  const legal = legalSet.value.has(`${cell.row},${cell.col}`) ? '，合法落点' : ''
  const ko = isKo(cell) ? '，打劫禁着' : ''
  return `${goPointLabel(cell.row, cell.col)}，${stone}${legal}${ko}`
}
function choose(row: number, col: number) {
  cursor.value = { row, col }
  if (!interactive.value || valueAt(row, col) !== 0) return
  if (!legalSet.value.has(`${row},${col}`)) {
    clearTimeout(noteTimer)
    note.value = isKo({ row, col }) ? '该点正在打劫，不能立即回提。' : '该点不可落子：自杀或打劫禁着。'
    noteTimer = setTimeout(() => { note.value = '' }, 1800)
    return
  }
  selected.value = { row, col }
  note.value = ''
}
function confirm() {
  if (!interactive.value || !selected.value) return
  const point = selected.value
  if (!legalSet.value.has(`${point.row},${point.col}`)) return
  emit('action', { type: 'GO_PLACE', ...point })
}
function pass() {
  if (!interactive.value) return
  selected.value = undefined
  emit('action', { type: 'GO_PASS' })
}
function resign() {
  if (!interactive.value) return
  resignOpen.value = false
  emit('action', { type: 'GO_RESIGN' })
}
function keyboard(event: KeyboardEvent) {
  if (event.key === 'Escape') {
    selected.value = undefined
    return
  }
  const offsets: Record<string, [number, number]> = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }
  const offset = offsets[event.key]
  if (!offset) return
  event.preventDefault()
  const row = Math.min(size.value - 1, Math.max(0, cursor.value.row + offset[0]))
  const col = Math.min(size.value - 1, Math.max(0, cursor.value.col + offset[1]))
  cursor.value = { row, col }
  boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${row}-${col}"]`)?.focus()
}

onBeforeUnmount(() => {
  clearTimeout(vanishTimer)
  clearTimeout(noteTimer)
})
</script>

<template>
  <section class="ql-go" :class="{ 'is-reduced': reducedMotion, 'ql-go--19': size === 19, 'ql-go--13': size === 13, 'is-zoomed': zoomed }" aria-label="围棋棋盘">
    <header class="ql-board-caption ql-go-caption">
      <div><strong>围棋</strong><span>{{ readonly ? '回放视角' : `你执${humanName}` }} · {{ size }} 路 · 贴目 6.5</span></div>
      <div class="ql-actions">
        <span class="ql-chip">{{ turnLabel }}</span>
        <n-button v-if="!readonly && size >= 13" size="small" quaternary @click="zoomed = !zoomed">{{ zoomed ? '还原棋盘' : '放大棋盘' }}</n-button>
      </div>
    </header>
    <div class="ql-go-stage">
      <div class="ql-go-tray" aria-label="黑方提子">
        <svg viewBox="0 0 48 48" class="ql-go-bowl" aria-hidden="true">
          <circle cx="24" cy="24" r="21" fill="var(--bt-face-tinted, var(--bt-face))" stroke="var(--ql-game-line)" stroke-width="1.2" />
          <circle cx="24" cy="24" r="15" fill="none" stroke="var(--ql-game-line)" stroke-width=".8" stroke-dasharray="2 3" opacity=".7" />
          <circle cx="19" cy="21" r="4.4" fill="var(--ql-game-black)" />
          <circle cx="28" cy="20" r="4.4" fill="var(--ql-game-black)" />
          <circle cx="23.5" cy="28" r="4.4" fill="var(--ql-game-black)" />
        </svg>
        <span class="mono">{{ captures[0] }}</span>
        <span class="ql-go-tray-label">黑提</span>
      </div>
      <div class="ql-go-scroll">
        <div class="ql-go-frame ql-board-material ql-bt-lattice">
          <span class="ql-brass-stud ql-go-stud ql-go-stud--tl" aria-hidden="true" />
          <span class="ql-brass-stud ql-go-stud ql-go-stud--tr" aria-hidden="true" />
          <span class="ql-brass-stud ql-go-stud ql-go-stud--bl" aria-hidden="true" />
          <span class="ql-brass-stud ql-go-stud ql-go-stud--br" aria-hidden="true" />
          <span class="ql-go-corner ql-go-corner--tl" aria-hidden="true" />
          <span class="ql-go-corner ql-go-corner--tr" aria-hidden="true" />
          <span class="ql-go-corner ql-go-corner--bl" aria-hidden="true" />
          <span class="ql-go-corner ql-go-corner--br" aria-hidden="true" />
          <div ref="boardEl" class="ql-go-surface" @keydown="keyboard">
            <svg class="ql-go-svg" :viewBox="viewBox" aria-hidden="true">
              <g class="ql-go-lines">
                <path v-for="n in size" :key="`h${n}`" :d="`M40 ${40 + (n - 1) * 40}H${40 + (size - 1) * 40}`" />
                <path v-for="n in size" :key="`v${n}`" :d="`M${40 + (n - 1) * 40} 40V${40 + (size - 1) * 40}`" />
              </g>
              <g class="ql-go-hoshi">
                <circle v-for="point in hoshi" :key="point.join('-')" :cx="40 + point[1]! * 40" :cy="40 + point[0]! * 40" r="3" />
              </g>
              <g class="ql-go-coords">
                <text v-for="(letter, col) in letters" :key="`c${col}`" :x="40 + col * 40" y="18">{{ letter }}</text>
                <text v-for="n in size" :key="`r${n}`" x="16" :y="44 + (n - 1) * 40">{{ n }}</text>
              </g>
            </svg>
            <div class="ql-go-grid" :style="gridStyle" role="group" aria-label="方向键移动，回车选点，底部确认落子">
              <button v-for="cell in cells" :key="cell.key" type="button" class="ql-go-point" :data-cell="cell.key"
                :tabindex="cursor.row === cell.row && cursor.col === cell.col ? 0 : -1"
                :aria-label="ariaLabel(cell)" :aria-disabled="!interactive || valueAt(cell.row, cell.col) !== 0"
                :aria-pressed="selected?.row === cell.row && selected?.col === cell.col"
                @click="choose(cell.row, cell.col)" @focus="cursor = { row: cell.row, col: cell.col }"
                @pointerenter="hovered = { row: cell.row, col: cell.col }" @pointerleave="hovered = undefined">
                <span v-if="valueAt(cell.row, cell.col)" class="ql-go-stone" :class="[valueAt(cell.row, cell.col) === 1 ? 'black' : 'white', { 'is-last': isLast(cell) }]"><span v-if="isLast(cell)" class="ql-go-last" /></span>
                <span v-else-if="previewAt(cell)" class="ql-go-stone preview" :class="humanStone === 1 ? 'black' : 'white'" />
                <span v-if="vanishingMap.get(cell.key)" class="ql-go-stone is-vanishing" :class="vanishingMap.get(cell.key) === 1 ? 'black' : 'white'" />
                <span v-if="showLegal(cell)" class="ql-go-legal" />
                <span v-if="isKo(cell)" class="ql-go-ko" aria-hidden="true" />
                <span v-if="territoryAt(cell)" class="ql-go-territory" :class="territoryAt(cell) === 1 ? 'black' : 'white'" />
              </button>
            </div>
          </div>
          <span class="ql-board-plaque ql-go-plaque" aria-hidden="true">七洛 · 围棋</span>
        </div>
      </div>
      <div class="ql-go-tray ql-go-tray--white" aria-label="白方提子">
        <svg viewBox="0 0 48 48" class="ql-go-bowl" aria-hidden="true">
          <circle cx="24" cy="24" r="21" fill="var(--bt-face-tinted, var(--bt-face))" stroke="var(--ql-game-line)" stroke-width="1.2" />
          <circle cx="24" cy="24" r="15" fill="none" stroke="var(--ql-game-line)" stroke-width=".8" stroke-dasharray="2 3" opacity=".7" />
          <circle cx="19" cy="21" r="4.4" fill="var(--ql-game-white)" stroke="var(--ql-game-line)" stroke-width=".6" />
          <circle cx="28" cy="20" r="4.4" fill="var(--ql-game-white)" stroke="var(--ql-game-line)" stroke-width=".6" />
          <circle cx="23.5" cy="28" r="4.4" fill="var(--ql-game-white)" stroke="var(--ql-game-line)" stroke-width=".6" />
        </svg>
        <span class="mono">{{ captures[1] }}</span>
        <span class="ql-go-tray-label">白提</span>
      </div>
    </div>
    <div class="ql-go-meta">
      <span>提子 <strong class="mono">{{ captures[0] }}</strong> / <strong class="mono">{{ captures[1] }}</strong></span>
      <span>手数 <strong class="mono">{{ state.go?.moveNumber ?? 0 }}</strong></span>
      <span v-if="state.go?.passes">连续虚着 <strong class="mono">{{ state.go.passes }}</strong></span>
      <span v-if="endReason">终局 · {{ endReason }}</span>
      <span class="ql-muted">贴目 6.5 · 简化数子</span>
    </div>
    <div v-if="score" class="ql-go-score" role="status">
      <strong>黑 {{ score.black.toFixed(1) }}</strong>
      <span>白 {{ score.white.toFixed(1) }}</span>
      <span class="ql-muted">{{ score.result }}</span>
    </div>
    <p v-if="note" class="ql-go-note" role="alert">{{ note }}</p>
    <div v-if="!readonly && !state.finished" class="ql-board-controls ql-go-controls">
      <div class="ql-point-preview ql-go-preview">
        <svg v-if="showLoupe" viewBox="0 0 96 96" class="ql-point-loupe" role="img" :aria-label="loupeCenter ? `${goPointLabel(loupeCenter.row, loupeCenter.col)} 周围放大预览` : '放大预览'">
          <rect width="96" height="96" rx="8" fill="var(--ql-game-board)" />
          <g v-for="cell in loupeCells" :key="`${cell.row}-${cell.col}`">
            <path :d="`M${cell.x - 11} ${cell.y}h22M${cell.x} ${cell.y - 11}v22`" stroke="var(--ql-game-line)" />
            <circle v-if="cell.stone" :cx="cell.x" :cy="cell.y" r="9" :fill="cell.stone === 1 ? 'var(--ql-game-black)' : 'var(--ql-game-white)'" stroke="var(--ql-game-line)" />
          </g>
          <circle v-if="loupeCenter && valueAt(loupeCenter.row, loupeCenter.col) === 0" cx="48" cy="48" r="9" :fill="humanStone === 1 ? 'var(--ql-game-black)' : 'var(--ql-game-white)'" opacity=".5" />
          <rect x="35" y="35" width="26" height="26" rx="3" fill="none" stroke="var(--ql-primary)" stroke-width="2" />
        </svg>
        <div class="ql-go-hint" aria-live="polite">
          <strong>{{ selected ? `${goPointLabel(selected.row, selected.col)} · 已预选` : '请选择落点' }}</strong>
          <p class="ql-muted">{{ interactive ? '先选点，再确认；虚着或认输也由服务端裁决。' : '等待对手行棋…' }}</p>
        </div>
      </div>
      <div class="ql-actions">
        <n-button v-if="selected" data-action="cancel" :disabled="!interactive || busy" @click="selected = undefined">取消</n-button>
        <n-button data-action="pass" :disabled="!interactive || busy" @click="pass">虚着</n-button>
        <n-button data-action="resign" type="error" quaternary :disabled="!interactive || busy || resignOpen" @click="resignOpen = true">认输</n-button>
        <n-button data-action="confirm" type="primary" :disabled="!interactive || !selected || busy" :loading="busy" @click="confirm">确认落子</n-button>
      </div>
    </div>
    <div v-if="resignOpen" class="ql-go-resign" role="alertdialog" aria-label="确认认输">
      <p>确定认输吗？本局结果由服务端确认。</p>
      <div class="ql-actions">
        <n-button @click="resignOpen = false">继续对局</n-button>
        <n-button data-action="confirm-resign" type="error" :disabled="!interactive || busy" @click="resign">确认认输</n-button>
      </div>
    </div>
  </section>
</template>
