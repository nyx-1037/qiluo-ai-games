<script setup lang="ts">
import { computed, ref } from 'vue'
import type { GameAction } from '@/types/game'
import { checkersPointLabel, pathPolyline, pieceColor, pointKey, samePoint, useCheckersInteraction,
  type CheckersPoint, type CheckersProps } from './checkersUi'
import './Checkers.scss'

/** 纯 UI：只展示服务端投影并发出已确认的意图，不访问 API、不缓存几何、不实现跳棋规则。 */
const props = defineProps<CheckersProps>()
const emit = defineEmits<{ action: [value: GameAction] }>()
const { draft, cursor, view, size, ready, waiting, interactive, canConfirm, valueAt, isOwn, isTarget,
  isDraftPoint, isSelected, clear, choose, confirm, navigate, status, selectionText } =
  useCheckersInteraction(props, (action) => emit('action', action))
const boardEl = ref<HTMLElement>()

/** 有效洞位完全来自服务端棋盘：-1 为无效洞，其余才渲染为可聚焦按钮。 */
const cells = computed(() => {
  const board = props.state.board ?? []
  const holes: { row: number; col: number; key: string; pk: string }[] = []
  for (let row = 0; row < board.length; row += 1) {
    const line = board[row] ?? []
    for (let col = 0; col < line.length; col += 1) {
      if (line[col] !== -1) holes.push({ row, col, key: `${row}-${col}`, pk: `${row},${col}` })
    }
  }
  return holes
})
const zoneA = computed(() => new Set((view.value?.zones?.startA ?? []).map(pointKey)))
const zoneB = computed(() => new Set((view.value?.zones?.startB ?? []).map(pointKey)))
const myStart = computed(() => (props.humanSeat === 0 ? zoneA.value : zoneB.value))
const myGoal = computed(() => (props.humanSeat === 0 ? zoneB.value : zoneA.value))
const progress = computed(() => view.value?.progress ?? [0, 0])
const myProgress = computed(() => progress.value[props.humanSeat] ?? 0)
const rivalProgress = computed(() => progress.value[1 - props.humanSeat] ?? 0)
const rivalName = computed(() => props.seats.find((seat) => seat.seat === 1 - props.humanSeat)?.name || '对手')
const lastPath = computed(() => view.value?.lastMove?.path ?? [])
const lastPolyline = computed(() => pathPolyline(lastPath.value, size.value))
const draftPolyline = computed(() => pathPolyline(draft.value, size.value))
const lastLanding = computed(() => lastPath.value[lastPath.value.length - 1])
const lastKeys = computed(() => new Set(lastPath.value.map(pointKey)))
const starPoints = Array.from({ length: 12 }, (_, index) => {
  const angle = ((-90 + index * 30) * Math.PI) / 180
  const radius = index % 2 === 0 ? 47 : 26
  return `${50 + Math.cos(angle) * radius},${50 + Math.sin(angle) * radius}`
}).join(' ')

const marbleClass = (cell: CheckersPoint) => (pieceColor(valueAt(cell)) === 1 ? 'side-a' : 'side-b')
const zoneClass = (cell: CheckersPoint) => (myGoal.value.has(pointKey(cell)) ? 'zone-goal'
  : myStart.value.has(pointKey(cell)) ? 'zone-start' : '')
const targetShown = (cell: CheckersPoint) => draft.value.length > 0 && isTarget(cell)
function ariaLabel(cell: CheckersPoint) {
  const value = valueAt(cell)
  const key = pointKey(cell)
  const stone = value === 0 ? '空洞' : isOwn(value) ? '己方弹珠' : '对方弹珠'
  const zone = myGoal.value.has(key) ? '，你的目标阵地' : myStart.value.has(key) ? '，你的起点' : ''
  const target = targetShown(cell) ? '，可落点' : ''
  const picked = isDraftPoint(cell) ? '，已选路径' : ''
  return `${checkersPointLabel(cell)} ${stone}${zone}${target}${picked}`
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
  <section class="ql-checkers ql-cn" :class="{ 'ql-checkers-static': reducedMotion }" aria-label="中国跳棋棋盘" :aria-busy="waiting">
    <header class="ql-board-caption ql-checkers-caption">
      <div><strong>中国跳棋</strong><span>17 × 17 六角星盘 · 路径与胜负由服务端裁决</span></div>
      <span class="ql-chip">你 {{ myProgress }}/10 · {{ rivalName }} {{ rivalProgress }}/10</span>
    </header>
    <p class="ql-checkers-status" role="status">{{ status }}</p>
    <div v-if="ready" class="ql-checkers-progress" aria-label="弹珠进度">
      <div class="ql-checkers-bar">
        <div class="ql-checkers-bar-label"><span>你</span><strong class="mono">{{ myProgress }}/10</strong></div>
        <div class="ql-checkers-track"><div class="ql-checkers-fill" :style="{ width: `${myProgress * 10}%` }" /></div>
      </div>
      <div class="ql-checkers-bar">
        <div class="ql-checkers-bar-label"><span>{{ rivalName }}</span><strong class="mono">{{ rivalProgress }}/10</strong></div>
        <div class="ql-checkers-track"><div class="ql-checkers-fill rival" :style="{ width: `${rivalProgress * 10}%` }" /></div>
      </div>
    </div>
    <div v-if="ready" ref="boardEl" class="ql-cn-surface" @keydown="keyboard">
      <svg class="ql-cn-star" viewBox="0 0 100 100" aria-hidden="true"><polygon :points="starPoints" /></svg>
      <div class="ql-cn-grid" role="group" aria-label="方向键移动，回车或空格选子与落点，底部确认走子">
        <button v-for="cell in cells" :key="cell.key" type="button" class="ql-cn-hole" :data-cell="cell.key"
          :style="{ gridRow: cell.row + 1, gridColumn: cell.col + 1 }"
          :tabindex="samePoint(cursor, cell) ? 0 : -1"
          :aria-label="ariaLabel(cell)" :aria-disabled="!interactive" :aria-pressed="isSelected(cell)"
          @click="choose(cell)" @focus="cursor = { row: cell.row, col: cell.col }">
          <span class="ql-cn-face" :class="zoneClass(cell)">
            <span v-if="valueAt(cell)" class="ql-cn-marble" :class="[marbleClass(cell), { 'ql-checkers-anim': !reducedMotion }]" />
            <span v-if="isSelected(cell)" class="ql-cn-selected" />
            <span v-if="targetShown(cell)" class="ql-cn-target" :class="{ 'ql-checkers-anim': !reducedMotion }" />
            <span v-if="isDraftPoint(cell) && !isSelected(cell)" class="ql-cn-path-dot" />
            <span v-if="lastKeys.has(cell.pk) && !samePoint(lastLanding, cell)" class="ql-cn-last-dot" />
            <span v-if="samePoint(lastLanding, cell)" class="ql-cn-last" />
          </span>
        </button>
      </div>
      <svg v-if="lastPolyline" class="ql-checkers-overlay" :viewBox="`0 0 ${size} ${size}`" aria-hidden="true">
        <polyline class="last" :points="lastPolyline" />
      </svg>
      <svg v-if="draftPolyline" class="ql-checkers-overlay" :viewBox="`0 0 ${size} ${size}`" aria-hidden="true">
        <polyline class="draft" :points="draftPolyline" />
      </svg>
    </div>
    <div v-if="ready" class="ql-checkers-record ql-panel">
      <p><strong>最近一步</strong> {{ view?.notation || '尚无行棋记录' }}</p>
      <p class="ql-muted">已行 {{ view?.ply ?? 0 }} 手<span v-if="state.finished && view?.endReason"> · {{ view.endReason }}</span></p>
    </div>
    <div v-if="!readonly && !state.finished" class="ql-board-controls ql-checkers-controls">
      <div class="ql-checkers-hint" aria-live="polite">
        <strong>{{ selectionText }}</strong>
        <p class="ql-muted">连跳可停在服务端给出的任意一跳后；本地不推导走法与吃子。</p>
      </div>
      <div class="ql-actions">
        <button type="button" class="ql-checkers-button" data-action="cancel" :disabled="!draft.length || !interactive" @click="clear">撤销选择</button>
        <button type="button" class="ql-checkers-button ql-checkers-primary" data-action="confirm" :disabled="!canConfirm" @click="confirm">{{ waiting ? '等待确认…' : '确认走子' }}</button>
      </div>
    </div>
  </section>
</template>
