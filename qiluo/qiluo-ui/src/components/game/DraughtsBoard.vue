<script setup lang="ts">
import { computed, ref } from 'vue'
import type { GameAction } from '@/types/game'
import { checkersPointLabel, displayPoint, isKing, pathPolyline, pieceColor, pointKey, samePoint,
  useCheckersInteraction, type CheckersPoint, type CheckersProps } from './checkersUi'
import './Checkers.scss'

/** 纯 UI：只展示服务端投影并发出已确认的意图，不访问 API、不实现吃子与升王规则。 */
const props = defineProps<CheckersProps>()
const emit = defineEmits<{ action: [value: GameAction] }>()
const { draft, cursor, view, size, flipped, ready, waiting, interactive, canConfirm, valueAt, isTarget,
  isDraftPoint, isSelected, clear, choose, confirm, navigate, status, selectionText } =
  useCheckersInteraction(props, (action) => emit('action', action))
const boardEl = ref<HTMLElement>()

/** 深浅格只做绘制；只有深色格渲染为可聚焦按钮。 */
const cells = computed(() => {
  const squares: { row: number; col: number; key: string; pk: string; displayRow: number; displayCol: number; dark: boolean }[] = []
  for (let row = 0; row < size.value; row += 1) {
    for (let col = 0; col < size.value; col += 1) {
      const display = displayPoint({ row, col }, size.value, flipped.value)
      squares.push({ row, col, key: `${row}-${col}`, pk: `${row},${col}`, displayRow: display.row,
        displayCol: display.col, dark: (row + col) % 2 === 1 })
    }
  }
  return squares
})
const columnLabels = computed(() => Array.from({ length: size.value }, (_, displayCol) => ({
  key: `c${displayCol}`, label: String.fromCharCode(65 + (flipped.value ? size.value - 1 - displayCol : displayCol)),
})))
const rowLabels = computed(() => Array.from({ length: size.value }, (_, displayRow) => ({
  key: `r${displayRow}`, label: String((flipped.value ? size.value - 1 - displayRow : displayRow) + 1),
})))
const lastPath = computed(() => view.value?.lastMove?.path ?? [])
const lastPolyline = computed(() => pathPolyline(lastPath.value, size.value, flipped.value))
const draftPolyline = computed(() => pathPolyline(draft.value, size.value, flipped.value))
const lastLanding = computed(() => lastPath.value[lastPath.value.length - 1])
const lastKeys = computed(() => new Set(lastPath.value.map(pointKey)))
/** 被吃格完全来自服务端 lastMove.captures，本地不按几何推导。 */
const captureKeys = computed(() => new Set((view.value?.lastMove?.captures ?? []).map(pointKey)))
const promotedKey = computed(() => (view.value?.lastMove?.promoted && lastLanding.value ? pointKey(lastLanding.value) : ''))
const kings = computed(() => view.value?.kings ?? [0, 0])
const captured = computed(() => view.value?.captured ?? [0, 0])
const myKings = computed(() => kings.value[props.humanSeat] ?? 0)
const rivalKings = computed(() => kings.value[1 - props.humanSeat] ?? 0)
const myCaptured = computed(() => captured.value[props.humanSeat] ?? 0)
const rivalCaptured = computed(() => captured.value[1 - props.humanSeat] ?? 0)
const rivalName = computed(() => props.seats.find((seat) => seat.seat === 1 - props.humanSeat)?.name || '对手')

const sideClass = (value: number) => (pieceColor(value) === 1 ? 'black' : 'white')
const targetShown = (cell: CheckersPoint) => draft.value.length > 0 && isTarget(cell)
function ariaLabel(cell: CheckersPoint) {
  const value = valueAt(cell)
  const stone = value ? `${pieceColor(value) === 1 ? '黑方' : '白方'}${isKing(value) ? '王棋' : '普通子'}` : '空格'
  const target = targetShown(cell) ? '，可落点' : ''
  const picked = isDraftPoint(cell) ? '，已选路径' : ''
  const taken = captureKeys.value.has(pointKey(cell)) ? '，上一步被吃' : ''
  return `${checkersPointLabel(cell)} ${stone}${target}${picked}${taken}`
}

/** 原生按钮负责 Enter/空格；方向键仅移动焦点，Escape 撤销本地草稿。 */
function keyboard(event: KeyboardEvent) {
  if (event.key === 'Escape' && draft.value.length && interactive.value) {
    event.preventDefault()
    event.stopPropagation()
    clear()
    return
  }
  const point = navigate(event.key)
  if (!point) return
  event.preventDefault()
  boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${point.row}-${point.col}"]`)?.focus()
}
</script>

<template>
  <section class="ql-checkers ql-dr" :class="{ 'ql-checkers-static': reducedMotion }" aria-label="国际跳棋棋盘" :aria-busy="waiting">
    <header class="ql-board-caption ql-checkers-caption">
      <div><strong>国际跳棋</strong><span>8 × 8 · 你执{{ humanSeat === 0 ? '黑' : '白' }} · 吃子与升王由服务端裁决</span></div>
      <div class="ql-actions">
        <span v-if="view?.mustCapture" class="ql-dr-badge">必须吃子</span>
        <span class="ql-chip">{{ state.finished ? '终局' : state.turn === humanSeat ? '轮到你' : '对手行棋' }}</span>
      </div>
    </header>
    <p class="ql-checkers-status" role="status">{{ status }}</p>
    <div v-if="ready" class="ql-dr-status">
      <span>你 · 王 <strong class="mono">{{ myKings }}</strong> · 吃 <strong class="mono">{{ myCaptured }}</strong></span>
      <span>{{ rivalName }} · 王 <strong class="mono">{{ rivalKings }}</strong> · 吃 <strong class="mono">{{ rivalCaptured }}</strong></span>
      <span v-if="view?.quietPlies" class="ql-muted">无吃子或升王 {{ view.quietPlies }} 手</span>
    </div>
    <div v-if="ready" class="ql-dr-frame">
      <div class="ql-dr-top-labels" aria-hidden="true">
        <span v-for="label in columnLabels" :key="label.key" class="ql-dr-coord">{{ label.label }}</span>
      </div>
      <div class="ql-dr-middle">
        <div class="ql-dr-left-labels" aria-hidden="true">
          <span v-for="label in rowLabels" :key="label.key" class="ql-dr-coord">{{ label.label }}</span>
        </div>
        <div ref="boardEl" class="ql-dr-surface" @keydown="keyboard">
          <div class="ql-dr-grid" role="group" aria-label="方向键移动，回车或空格选子与落点，底部确认走子">
            <div v-for="cell in cells" :key="cell.key" class="ql-dr-cell" :class="cell.dark ? 'dark' : 'light'"
              :style="{ gridRow: cell.displayRow + 1, gridColumn: cell.displayCol + 1 }">
              <button v-if="cell.dark" type="button" class="ql-dr-playable" :data-cell="cell.key"
                :tabindex="samePoint(cursor, cell) ? 0 : -1"
                :aria-label="ariaLabel(cell)" :aria-disabled="!interactive" :aria-pressed="isSelected(cell)"
                @click="choose(cell)" @focus="cursor = { row: cell.row, col: cell.col }">
                <span v-if="valueAt(cell)" class="ql-dr-piece" :class="[sideClass(valueAt(cell)), { 'is-promoted': promotedKey === cell.pk, 'ql-checkers-anim': !reducedMotion }]">
                  <svg v-if="isKing(valueAt(cell))" class="ql-dr-crown" viewBox="0 0 24 18" aria-hidden="true">
                    <path d="M2 16L3 6L8 10L12 3L16 10L21 6L22 16Z" />
                  </svg>
                </span>
                <span v-if="isSelected(cell)" class="ql-dr-selected" />
                <span v-if="targetShown(cell)" class="ql-dr-target" :class="{ 'ql-checkers-anim': !reducedMotion }" />
                <span v-if="isDraftPoint(cell) && !isSelected(cell)" class="ql-dr-path-dot" />
                <span v-if="lastKeys.has(cell.pk) && !samePoint(lastLanding, cell)" class="ql-dr-last-dot" />
                <span v-if="samePoint(lastLanding, cell)" class="ql-dr-last" />
                <span v-if="captureKeys.has(cell.pk)" class="ql-dr-captured" />
              </button>
            </div>
          </div>
          <svg v-if="lastPolyline" class="ql-checkers-overlay" :viewBox="`0 0 ${size} ${size}`" aria-hidden="true">
            <polyline class="last" :points="lastPolyline" />
          </svg>
          <svg v-if="draftPolyline" class="ql-checkers-overlay" :viewBox="`0 0 ${size} ${size}`" aria-hidden="true">
            <polyline class="draft" :points="draftPolyline" />
          </svg>
        </div>
      </div>
    </div>
    <div v-if="ready" class="ql-checkers-record ql-panel">
      <p><strong>最近一步</strong> {{ view?.notation || '尚无行棋记录' }}</p>
      <p class="ql-muted">已行 {{ view?.ply ?? 0 }} 手<span v-if="state.finished && view?.endReason"> · {{ view.endReason }}</span></p>
    </div>
    <div v-if="!readonly && !state.finished" class="ql-board-controls ql-checkers-controls">
      <div class="ql-checkers-hint" aria-live="polite">
        <strong>{{ selectionText }}</strong>
        <p class="ql-muted">有吃子时必须吃，连吃须走到服务端给出的终点；本地不推导走法与吃子。</p>
      </div>
      <div class="ql-actions">
        <button type="button" class="ql-checkers-button" data-action="cancel" :disabled="!draft.length || !interactive" @click="clear">撤销选择</button>
        <button type="button" class="ql-checkers-button ql-checkers-primary" data-action="confirm" :disabled="!canConfirm" @click="confirm">{{ waiting ? '等待确认…' : '确认走子' }}</button>
      </div>
    </div>
  </section>
</template>
