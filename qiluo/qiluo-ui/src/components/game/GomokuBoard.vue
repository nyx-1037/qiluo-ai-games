<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameState } from '@/types/game'
const props = defineProps<{ state: GameState; humanSeat: number; disabled?: boolean; busy?: boolean; readonly?: boolean }>()
const emit = defineEmits<{ action: [value: GameAction] }>()
const selected = ref<{ row: number; col: number }>()
const hovered = ref<{ row: number; col: number }>()
const cursor = ref({ row: 7, col: 7 })
const boardEl = ref<HTMLElement>()
const coordinates = Array.from({ length: 15 }, (_, index) => index)
const cells = coordinates.flatMap((row) => coordinates.map((col) => ({ row, col, key: `${row}-${col}` })))
const valueAt = (row: number, col: number) => props.state.board?.[row]?.[col] ?? 0
const preview = computed(() => selected.value ?? hovered.value)
const line = computed(() => props.state.winningLine?.map((point) => `${24 + point.col * 28},${24 + point.row * 28}`).join(' '))
const interactive = computed(() => !props.disabled && !props.busy && !props.readonly && !props.state.finished)
const neighbors = computed(() => selected.value ? [-1, 0, 1].flatMap((row) => [-1, 0, 1].map((col) => ({ row: selected.value!.row + row, col: selected.value!.col + col, x: 18 + (col + 1) * 24, y: 18 + (row + 1) * 24, key: `${row}:${col}` }))).filter((cell) => cell.row >= 0 && cell.row < 15 && cell.col >= 0 && cell.col < 15) : [])
function choose(row: number, col: number) {
  cursor.value = { row, col }
  if (interactive.value && valueAt(row, col) === 0) selected.value = { row, col }
}
function keyboard(event: KeyboardEvent) {
  const offsets: Record<string, [number, number]> = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }
  const offset = offsets[event.key]
  if (!offset) return
  event.preventDefault()
  const row = Math.min(14, Math.max(0, cursor.value.row + offset[0]))
  const col = Math.min(14, Math.max(0, cursor.value.col + offset[1]))
  cursor.value = { row, col }
  boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${row}-${col}"]`)?.focus()
}
function confirm() { if (selected.value && interactive.value && valueAt(selected.value.row, selected.value.col) === 0) emit('action', { type: 'PLACE', ...selected.value }) }
watch(() => JSON.stringify([props.state.board, props.state.turn, props.state.finished]), () => { selected.value = undefined; hovered.value = undefined })
</script>

<template>
  <section class="ql-gomoku" aria-label="五子棋棋盘">
    <div class="ql-board-caption"><span>{{ readonly ? '回放棋盘' : `你执${humanSeat === 0 ? '黑' : '白'}棋` }}</span><span>15 × 15 · 自由规则</span></div>
    <div ref="boardEl" class="ql-gomoku-surface" @keydown="keyboard">
      <svg viewBox="0 0 440 440" aria-hidden="true" class="ql-gomoku-svg"><rect x="1" y="1" width="438" height="438" rx="8" fill="var(--ql-game-board)" stroke="var(--ql-game-line)" /><g stroke="var(--ql-game-line)" stroke-width=".8"><path v-for="n in coordinates" :key="n" :d="`M24 ${24 + n * 28}H416M${24 + n * 28} 24V416`" /></g><circle v-for="point in [[3,3],[3,11],[7,7],[11,3],[11,11]]" :key="point.join('-')" :cx="24 + point[1]! * 28" :cy="24 + point[0]! * 28" r="3" fill="var(--ql-game-line)" /><g font-size="8" fill="var(--ql-text-secondary)" text-anchor="middle"><text v-for="n in coordinates" :key="`c${n}`" :x="24 + n * 28" y="12">{{ String.fromCharCode(65 + n) }}</text><text v-for="n in coordinates" :key="`r${n}`" x="11" :y="27 + n * 28">{{ n + 1 }}</text></g><polyline v-if="line" :points="line" stroke="var(--ql-primary)" stroke-width="7" opacity=".6" fill="none" stroke-linecap="round" /></svg>
      <div class="ql-gomoku-grid" role="group" aria-label="方向键移动，空格选点，点击确认落子">
        <button v-for="cell in cells" :key="cell.key" type="button" class="ql-intersection" :data-cell="cell.key" :tabindex="cursor.row === cell.row && cursor.col === cell.col ? 0 : -1" :aria-label="`${String.fromCharCode(65 + cell.col)}${cell.row + 1}，${valueAt(cell.row, cell.col) === 0 ? '空位' : valueAt(cell.row, cell.col) === 1 ? '黑棋' : '白棋'}`" :aria-disabled="!interactive || valueAt(cell.row, cell.col) !== 0" :aria-pressed="selected?.row === cell.row && selected?.col === cell.col" @click="choose(cell.row, cell.col)" @focus="cursor = { row: cell.row, col: cell.col }" @pointerenter="hovered = { row: cell.row, col: cell.col }" @pointerleave="hovered = undefined">
          <span v-if="valueAt(cell.row, cell.col)" class="ql-stone" :class="valueAt(cell.row, cell.col) === 1 ? 'black' : 'white'"><span v-if="state.lastMove?.row === cell.row && state.lastMove?.col === cell.col" class="ql-last-move" /></span>
          <span v-else-if="interactive && preview?.row === cell.row && preview?.col === cell.col" class="ql-stone preview" :class="humanSeat === 0 ? 'black' : 'white'" />
          <span v-if="selected?.row === cell.row && selected?.col === cell.col" class="ql-crosshair" />
        </button>
      </div>
    </div>
    <div v-if="!readonly" class="ql-board-controls"><div class="ql-point-preview"><svg v-if="selected" viewBox="0 0 84 84" class="ql-point-loupe" role="img" :aria-label="`预选点 ${String.fromCharCode(65 + selected.col)}${selected.row + 1} 周围放大图`"><rect width="84" height="84" rx="8" fill="var(--ql-game-board)" /><g v-for="cell in neighbors" :key="cell.key"><path :d="`M${cell.x - 10} ${cell.y}h20M${cell.x} ${cell.y - 10}v20`" stroke="var(--ql-game-line)" /><circle v-if="valueAt(cell.row, cell.col)" :cx="cell.x" :cy="cell.y" r="9" :fill="valueAt(cell.row, cell.col) === 1 ? 'var(--ql-game-black)' : 'var(--ql-game-white)'" stroke="var(--ql-game-line)" /></g><rect x="31" y="31" width="22" height="22" rx="3" fill="none" stroke="var(--ql-primary)" stroke-width="2" /></svg><div aria-live="polite"><strong>{{ selected ? `${String.fromCharCode(65 + selected.col)}${selected.row + 1} · 已预选` : '请选择落点' }}</strong><p class="ql-muted">先选点，再确认；方向键可移动焦点。</p></div></div><div class="ql-actions"><n-button v-if="selected" :disabled="busy" @click="selected = undefined">取消</n-button><n-button type="primary" :disabled="!interactive || !selected" :loading="busy" @click="confirm">确认落子</n-button></div></div>
  </section>
</template>
