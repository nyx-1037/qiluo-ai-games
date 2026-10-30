<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import AgentAvatar from './AgentAvatar.vue'
import PlayingCard from './PlayingCard.vue'

const props = defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; selected: number[]; selectionLabel: string; hintMessage?: string; disabled?: boolean; busy?: boolean; readonly?: boolean }>()
const emit = defineEmits<{ action: [value: GameAction]; 'update:selected': [value: number[]]; hint: [] }>()
const expanded = ref(false)
const hand = computed(() => [...(props.state.hands?.[props.humanSeat] ?? [])].sort((a, b) => b - a))
const opponents = computed(() => props.seats.filter((seat) => seat.seat !== props.humanSeat))
const bidding = computed(() => ['BID', 'BIDDING'].includes(props.state.phase.toUpperCase()))
const mayPass = computed(() => !bidding.value && !!props.state.lastCards?.length && props.state.lastSeat !== props.humanSeat)
const interactive = computed(() => !props.disabled && !props.readonly && !props.busy && !bidding.value && !props.state.finished)
let pointer: number | undefined
let suppressClick = false
let dragValue = true
let visited = new Set<number>()
let dragSelection = new Set<number>()
function toggle(card: number) {
  if (!interactive.value) return
  emit('update:selected', props.selected.includes(card) ? props.selected.filter((value) => value !== card) : [...props.selected, card])
}
function begin(event: PointerEvent, card: number) {
  cancel()
  if (event.pointerType !== 'mouse' || event.button !== 0 || !interactive.value) return
  event.preventDefault()
  ;(event.currentTarget as HTMLElement).focus({ preventScroll: true })
  pointer = event.pointerId
  suppressClick = true
  visited = new Set([card])
  dragSelection = new Set(props.selected)
  dragValue = !dragSelection.has(card)
  if (dragValue) dragSelection.add(card)
  else dragSelection.delete(card)
  emit('update:selected', [...dragSelection])
  window.addEventListener('pointerup', release)
  window.addEventListener('pointercancel', cancel)
  window.addEventListener('blur', cancel)
  document.addEventListener('visibilitychange', visibility)
}
function enter(event: PointerEvent, card: number) {
  if (pointer !== event.pointerId || visited.has(card) || !interactive.value) return
  if (!(event.buttons & 1)) { cancel(); return }
  visited.add(card)
  if (dragValue) dragSelection.add(card)
  else dragSelection.delete(card)
  emit('update:selected', [...dragSelection])
}
function click(event: MouseEvent, card: number) {
  // 抬起指针后还有 click；旧浏览器可能只提供不含 pointerType 的 MouseEvent。
  const alreadySelected = suppressClick && event.detail !== 0
  suppressClick = false
  if (!alreadySelected) toggle(card)
}
function end() {
  pointer = undefined
  visited.clear()
  dragSelection.clear()
  window.removeEventListener('pointerup', release)
  window.removeEventListener('pointercancel', cancel)
  window.removeEventListener('blur', cancel)
  document.removeEventListener('visibilitychange', visibility)
}
function release(event: PointerEvent) { if (event.pointerId === pointer) end() }
function cancel() { end(); suppressClick = false }
function visibility() { if (document.hidden) cancel() }
watch([interactive, () => props.state], cancel, { flush: 'sync' })
onDeactivated(cancel)
onBeforeUnmount(cancel)
</script>

<template>
  <section class="ql-card-table" aria-label="斗地主牌桌">
    <div class="ql-table-opponents"><div v-for="seat in opponents" :key="seat.seat" class="ql-table-seat" :class="{ current: state.turn === seat.seat && !state.finished }"><agent-avatar :variant="seat.avatar" :size="40" /><div><strong>{{ seat.name }}</strong><p>{{ state.landlord === seat.seat ? '地主' : bidding ? '待定身份' : '农民' }} · {{ state.handCounts?.[seat.seat] ?? '—' }} 张</p></div><span v-if="state.turn === seat.seat && !state.finished" class="ql-seat-turn">行动中</span></div></div>
    <div class="ql-table-center"><div class="ql-bottom-cards"><span class="ql-muted">底牌</span><div class="ql-mini-hand"><template v-if="state.bottom?.length"><playing-card v-for="card in state.bottom" :key="card" :card="card" /></template><template v-else><playing-card v-for="slot in [1,2,3]" :key="slot" back /></template></div><span class="ql-chip">× {{ state.multiplier ?? 1 }}</span></div><div class="ql-played-area" aria-live="polite"><template v-if="state.lastCards?.length"><p class="ql-muted">{{ seats.find(seat => seat.seat === state.lastSeat)?.name }} 的出牌</p><div :key="`${state.lastSeat}:${state.lastCards.join(',')}`" class="ql-played-cards"><playing-card v-for="card in state.lastCards" :key="card" :card="card" /></div></template><template v-else><div class="ql-table-emblem" aria-hidden="true">Q</div><p>{{ bidding ? `叫分阶段 · 当前最高 ${state.highestBid ?? 0} 分` : state.finished ? '本局已结束' : '等待首轮出牌' }}</p></template></div></div>
    <div class="ql-hand-heading"><strong>{{ readonly ? '玩家手牌' : '我的手牌' }} <span class="ql-count">{{ hand.length }}</span></strong><span>{{ state.landlord === humanSeat ? '地主' : bidding ? '待定身份' : '农民' }}</span><n-button v-if="!readonly" size="small" :aria-expanded="expanded" @click="expanded = !expanded">{{ expanded ? '收起选牌面板' : '展开选牌面板' }}</n-button></div>
    <div class="ql-hand-scroll" :class="{ expanded }"><div class="ql-hand" :style="{ '--ql-hand-count': Math.max(hand.length, 1) }" role="group" aria-label="点击或鼠标拖选手牌"><button v-for="card in hand" :key="card" type="button" class="ql-hand-card" :class="{ selected: selected.includes(card) }" :aria-pressed="selected.includes(card)" :disabled="!interactive" @pointerdown="begin($event, card)" @pointerenter="enter($event, card)" @click="click($event, card)"><playing-card :card="card" /><span class="ql-card-check" aria-hidden="true">✓</span></button></div></div>
    <template v-if="!readonly"><div class="ql-selection-note" aria-live="polite"><span>{{ hintMessage || (selected.length ? `${selectionLabel} · 已选 ${selected.length} 张` : '点击选牌；鼠标可拖选，手机可展开手牌') }}</span></div><div class="ql-card-actions"><template v-if="bidding"><n-button v-for="score in [0,1,2,3]" :key="score" :type="score === 3 ? 'primary' : 'default'" :disabled="disabled || busy || state.finished || (score > 0 && score <= (state.highestBid ?? 0))" :loading="busy" @click="emit('action', { type: 'BID', score })">{{ score === 0 ? '不叫' : `叫 ${score} 分` }}</n-button></template><template v-else><n-button :disabled="!interactive" @click="emit('hint')">提示</n-button><n-button :disabled="!interactive || !selected.length" @click="emit('update:selected', [])">清空</n-button><n-button :disabled="!interactive || !mayPass" :loading="busy" @click="emit('action', { type: 'PASS' })">不出</n-button><n-button type="primary" :disabled="!interactive || !selected.length" :loading="busy" @click="emit('action', { type: 'PLAY', cards: [...selected] })">出牌</n-button></template></div></template>
  </section>
</template>
