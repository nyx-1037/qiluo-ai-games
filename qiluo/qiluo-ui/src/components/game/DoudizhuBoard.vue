<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import GeoScape from './GeoScape.vue'
import { assignSeatThemes, seatMood, seatThinking } from './chibi/chibiThemes'
import { flipDelta, measurable, measureFlipBox, type FlipBox } from './handFlip'
import PlayingCard from './PlayingCard.vue'

const props = defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; selected: number[]; selectionLabel: string; hintMessage?: string; disabled?: boolean; busy?: boolean; readonly?: boolean; reducedMotion?: boolean }>()
const emit = defineEmits<{ action: [value: GameAction]; 'update:selected': [value: number[]]; hint: [] }>()
const expanded = ref(false)
const handAlignment = ref<'left' | 'center' | 'right'>('center')
const alignmentOptions = [
  { value: 'left', label: '左对齐' },
  { value: 'center', label: '居中' },
  { value: 'right', label: '右对齐' },
] as const
const hand = computed(() => [...(props.state.hands?.[props.humanSeat] ?? [])].sort((a, b) => b - a))
const handSignature = computed(() => hand.value.join(','))
const FLIP_MS = 340
const scrollEl = ref<HTMLElement>()
const handEl = ref<HTMLElement>()
let flipToken = 0
let flipFrame = 0
let flipTimer: ReturnType<typeof setTimeout> | undefined

interface CardEntry {
  el: HTMLElement
  box: FlipBox
}

function measureCards() {
  const result = new Map<number, CardEntry>()
  handEl.value?.querySelectorAll<HTMLElement>('.ql-hand-card[data-card]').forEach((el) => {
    const card = Number(el.dataset.card)
    if (Number.isFinite(card)) result.set(card, { el, box: measureFlipBox(el) })
  })
  return result
}

function clearFlip() {
  if (flipTimer) {
    clearTimeout(flipTimer)
    flipTimer = undefined
  }
  if (flipFrame) {
    cancelAnimationFrame(flipFrame)
    flipFrame = 0
  }
  flipToken += 1
  const scroll = scrollEl.value
  if (scroll) {
    scroll.classList.remove('is-flipping', 'is-flip-prep', 'is-expanding')
    scroll.style.height = ''
  }
  handEl.value?.querySelectorAll<HTMLElement>('.ql-hand-card').forEach((el) => {
    el.style.removeProperty('--ql-flip-x')
    el.style.removeProperty('--ql-flip-y')
    el.style.removeProperty('--ql-flip-scale')
  })
}

function animateHand(mutate: () => void) {
  const scroll = scrollEl.value
  const priorCards = scroll && handEl.value ? measureCards() : new Map<number, CardEntry>()
  const priorHeight = scroll?.getBoundingClientRect().height ?? 0
  clearFlip()
  if (props.reducedMotion || !scroll || !handEl.value) {
    mutate()
    return
  }
  const first = priorCards.size ? priorCards : measureCards()
  const fromHeight = priorHeight > 0 ? priorHeight : scroll.getBoundingClientRect().height
  const valid = fromHeight > 0 && first.size > 0 && [...first.values()].every((entry) => measurable(entry.box, fromHeight))
  if (!valid) {
    mutate()
    return
  }
  const token = flipToken
  const expanding = !expanded.value
  scroll.style.height = `${fromHeight}px`
  scroll.classList.add('is-flipping', 'is-flip-prep')
  scroll.classList.toggle('is-expanding', expanding)
  mutate()
  void nextTick().then(() => {
    if (token !== flipToken) return
    const last = measureCards()
    if (last.size !== first.size) {
      clearFlip()
      return
    }
    scroll.style.height = ''
    const targetHeight = scroll.getBoundingClientRect().height
    scroll.style.height = `${fromHeight}px`
    last.forEach((entry, card) => {
      const start = first.get(card)
      if (!start) return
      const delta = flipDelta(start.box, entry.box)
      entry.el.style.setProperty('--ql-flip-x', `${delta.x.toFixed(2)}px`)
      entry.el.style.setProperty('--ql-flip-y', `${delta.y.toFixed(2)}px`)
      entry.el.style.setProperty('--ql-flip-scale', delta.scale.toFixed(4))
    })
    void scroll.offsetHeight
    flipFrame = requestAnimationFrame(() => {
      flipFrame = 0
      if (token !== flipToken) return
      scroll.classList.remove('is-flip-prep')
      last.forEach((entry) => {
        entry.el.style.setProperty('--ql-flip-x', '0px')
        entry.el.style.setProperty('--ql-flip-y', '0px')
        entry.el.style.setProperty('--ql-flip-scale', '1')
      })
      scroll.style.height = `${targetHeight}px`
      flipTimer = setTimeout(() => {
        if (token === flipToken) clearFlip()
      }, FLIP_MS + 80)
    })
  })
}

function toggleExpanded() {
  animateHand(() => { expanded.value = !expanded.value })
}

function setAlignment(value: 'left' | 'center' | 'right') {
  if (handAlignment.value === value) return
  if (expanded.value) {
    handAlignment.value = value
    return
  }
  animateHand(() => { handAlignment.value = value })
}
const phaseSignature = computed(() => `${props.state.phase.toUpperCase()}:${props.state.finished}`)
const dealSignature = ref(handSignature.value)
const dealVersion = ref(0)
const dealing = ref(hand.value.length > 0)
watch([handSignature, phaseSignature], ([nextHand, nextPhase], [previousHand, previousPhase]) => {
  const previousBidding = ['BID', 'BIDDING'].includes(previousPhase.split(':')[0]!)
  const nextBidding = ['BID', 'BIDDING'].includes(nextPhase.split(':')[0]!)
  const replacedBiddingHand = previousBidding && nextBidding && nextHand !== previousHand
  const redeal = !!nextHand && (!previousHand || replacedBiddingHand || (previousPhase.endsWith(':true') && nextBidding))
  if (redeal) {
    dealSignature.value = nextHand
    dealVersion.value += 1
    dealing.value = true
  } else {
    if (nextHand !== previousHand) dealing.value = false
    if (!nextHand) dealSignature.value = ''
  }
})
const opponents = computed(() => props.seats.filter((seat) => seat.seat !== props.humanSeat))
const seatThemes = computed(() => assignSeatThemes(props.seats, props.humanSeat))
const human = computed(() => props.seats.find((seat) => seat.seat === props.humanSeat))
const humanName = computed(() => human.value?.name || '我')
const themeFor = (seat: number) => seatThemes.value[seat] ?? 'ocean'
const moodFor = (seat: number) => seatMood(props.state, seat)
const thinkingFor = (seat: number) => seatThinking(props.state, seat, props.humanSeat, !!props.readonly)
const handCount = (seat: GameSeat) => Math.max(0, props.state.handCounts?.[seat.seat] ?? 0)
function backStyle(index: number, count: number) {
  const offset = index - (count - 1) / 2
  return { transform: `rotate(${(offset * 1.1).toFixed(2)}deg) translateY(${(offset * offset * 0.05).toFixed(2)}px)` }
}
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
watch([handSignature, dealVersion], clearFlip)
onDeactivated(cancel)
onDeactivated(clearFlip)
onBeforeUnmount(cancel)
onBeforeUnmount(clearFlip)
</script>

<template>
  <section class="ql-card-table" :class="{ 'ql-reduced-motion': reducedMotion }" aria-label="斗地主牌桌">
    <geo-scape variant="doudizhu" />
    <div class="ql-table-opponents">
      <div v-for="seat in opponents" :key="seat.seat" class="ql-table-seat" :class="{ current: state.turn === seat.seat && !state.finished }">
        <div class="ql-seat-head">
          <chibi-avatar
            :theme="themeFor(seat.seat)"
            :mood="moodFor(seat.seat)"
            :thinking="thinkingFor(seat.seat)"
            :interactive="!readonly"
            :reduced-motion="reducedMotion"
            :label="`戳一戳${seat.name}`"
          />
          <div class="ql-seat-meta"><strong>{{ seat.name }}</strong><p>{{ state.landlord === seat.seat ? '地主' : bidding ? '待定身份' : '农民' }} · {{ state.handCounts?.[seat.seat] ?? '—' }} 张</p></div>
          <span v-if="state.turn === seat.seat && !state.finished" class="ql-seat-turn">行动中</span>
        </div>
        <div v-if="handCount(seat)" class="ql-seat-hand" :data-seat="seat.seat" aria-hidden="true">
          <playing-card v-for="index in handCount(seat)" :key="index" back :style="backStyle(index - 1, handCount(seat))" />
        </div>
      </div>
    </div>
    <div class="ql-table-center"><div class="ql-bottom-cards"><span class="ql-muted">底牌</span><div class="ql-mini-hand"><template v-if="state.bottom?.length"><playing-card v-for="card in state.bottom" :key="card" :card="card" /></template><template v-else><playing-card v-for="slot in [1,2,3]" :key="slot" back /></template></div><span class="ql-chip">× {{ state.multiplier ?? 1 }}</span></div><div class="ql-played-area" aria-live="polite"><template v-if="state.lastCards?.length"><p class="ql-muted">{{ seats.find(seat => seat.seat === state.lastSeat)?.name }} 的出牌</p><div :key="`${state.lastSeat}:${state.lastCards.join(',')}`" class="ql-played-cards"><playing-card v-for="card in state.lastCards" :key="card" :card="card" /></div></template><template v-else><div class="ql-table-emblem" aria-hidden="true">Q</div><p>{{ bidding ? `叫分阶段 · 当前最高 ${state.highestBid ?? 0} 分` : state.finished ? '本局已结束' : '等待首轮出牌' }}</p></template></div></div>
    <div class="ql-hand-heading">
      <div class="ql-player-seat" :class="{ current: state.turn === humanSeat && !state.finished }">
        <chibi-avatar
          :theme="themeFor(humanSeat)"
          :mood="moodFor(humanSeat)"
          :thinking="thinkingFor(humanSeat)"
          :interactive="!readonly"
          :reduced-motion="reducedMotion"
          :label="`戳一戳${humanName}`"
        />
        <span class="ql-player-meta"><strong>{{ humanName }}</strong><small>{{ state.landlord === humanSeat ? '地主' : bidding ? '待定身份' : '农民' }} · 我</small></span>
      </div>
      <strong>{{ readonly ? '玩家手牌' : '我的手牌' }} <span class="ql-count">{{ hand.length }}</span></strong>
      <div class="ql-hand-alignment" role="group" aria-label="手牌对齐方式"><button v-for="option in alignmentOptions" :key="option.value" type="button" :data-hand-align="option.value" :aria-pressed="handAlignment === option.value" @click="setAlignment(option.value)">{{ option.label }}</button></div>
      <n-button v-if="!readonly" size="small" :aria-expanded="expanded" @click="toggleExpanded">{{ expanded ? '收起选牌面板' : '展开选牌面板' }}</n-button>
    </div>
    <div ref="scrollEl" class="ql-hand-scroll" :class="{ expanded }"><div ref="handEl" :key="dealVersion" class="ql-hand" :class="[`ql-hand--${handAlignment}`, { dealing }]" :data-alignment="handAlignment" :data-deal-signature="dealSignature" role="group" aria-label="点击或鼠标拖选手牌"><button v-for="(card, index) in hand" :key="card" type="button" class="ql-hand-card" :data-card="card" :class="{ selected: selected.includes(card) }" :style="{ '--ql-deal-index': index }" :aria-pressed="selected.includes(card)" :disabled="!interactive" @pointerdown="begin($event, card)" @pointerenter="enter($event, card)" @click="click($event, card)"><playing-card :card="card" /><span class="ql-card-check" aria-hidden="true">✓</span></button></div></div>
    <template v-if="!readonly"><div class="ql-selection-note" aria-live="polite"><span>{{ hintMessage || (selected.length ? `${selectionLabel} · 已选 ${selected.length} 张` : '点击选牌；鼠标可拖选，手机可展开手牌') }}</span></div><div class="ql-card-actions"><template v-if="bidding"><n-button v-for="score in [0,1,2,3]" :key="score" :type="score === 3 ? 'primary' : 'default'" :disabled="disabled || busy || state.finished || (score > 0 && score <= (state.highestBid ?? 0))" :loading="busy" @click="emit('action', { type: 'BID', score })">{{ score === 0 ? '不叫' : `叫 ${score} 分` }}</n-button></template><template v-else><n-button :disabled="!interactive" @click="emit('hint')">提示</n-button><n-button :disabled="!interactive || !selected.length" @click="emit('update:selected', [])">清空</n-button><n-button :disabled="!interactive || !mayPass" :loading="busy" @click="emit('action', { type: 'PASS' })">不出</n-button><n-button type="primary" :disabled="!interactive || !selected.length" :loading="busy" @click="emit('action', { type: 'PLAY', cards: [...selected] })">出牌</n-button></template></div></template>
  </section>
</template>
