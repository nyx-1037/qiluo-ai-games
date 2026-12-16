<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import GomokuBoard from '@/components/game/GomokuBoard.vue'
import DoudizhuBoard from '@/components/game/DoudizhuBoard.vue'
import AeroplaneBoard from '@/components/game/AeroplaneBoard.vue'
import MonopolyBoard from '@/components/game/MonopolyBoard.vue'
import XiangqiBoard from '@/components/game/XiangqiBoard.vue'
import GoBoard from '@/components/game/GoBoard.vue'
import CheckersBoard from '@/components/game/CheckersBoard.vue'
import WerewolfChat from '@/components/game/WerewolfChat.vue'
import type { BoardThemeKey } from '@/components/game/boardThemes'
import { DEFAULT_BOARD_THEME } from '@/components/game/boardThemes'
import { cardPattern, suggestCards } from './cardHints'
const props = withDefaults(defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; disabled?: boolean; busy?: boolean; readonly?: boolean; reducedMotion?: boolean; theme?: BoardThemeKey }>(), { theme: DEFAULT_BOARD_THEME })
const emit = defineEmits<{ action: [action: GameAction] }>()
const selected = ref<number[]>([])
const hintMessage = ref('')
const label = computed(() => cardPattern(selected.value)?.name ?? '组合待服务端校验')
function hint() {
  if (props.disabled || props.busy || props.readonly || props.state.finished) return
  const hand = props.state.hands?.[props.humanSeat] ?? []
  const last = props.state.lastSeat === props.humanSeat ? [] : props.state.lastCards ?? []
  selected.value = suggestCards(hand, last)
  hintMessage.value = selected.value.length ? '已选出一组本地建议，确认后出牌' : '本地提示未找到可压过的牌，可选择不出'
}
// 相同局面的同步不丢弃玩家尚未提交的选牌。
watch(() => JSON.stringify([props.state.type, props.state.turn, props.state.phase, props.state.hands?.[props.humanSeat], props.state.lastCards, props.state.lastSeat]), () => { selected.value = []; hintMessage.value = '' })
watch(selected, () => { hintMessage.value = '' }, { flush: 'sync' })
</script>

<template>
  <div class="ql-board-skin" :data-board-theme="theme" :data-game="state.type">
    <gomoku-board v-if="state.type === 'GOMOKU'" v-bind="props" @action="emit('action', $event)" />
    <doudizhu-board v-else-if="state.type === 'DOUDIZHU'" v-bind="props" v-model:selected="selected" :selection-label="label" :hint-message="hintMessage" @action="emit('action', $event)" @hint="hint" />
    <aeroplane-board v-else-if="state.type === 'AEROPLANE'" v-bind="props" @action="emit('action', $event)" />
    <monopoly-board v-else-if="state.type === 'MONOPOLY'" v-bind="props" @action="emit('action', $event)"><template #activity><slot name="activity" /></template></monopoly-board>
    <xiangqi-board v-else-if="state.type === 'XIANGQI'" v-bind="props" @action="emit('action', $event)" />
    <go-board v-else-if="state.type === 'GO'" v-bind="props" @action="emit('action', $event)" />
    <checkers-board v-else-if="state.type === 'CHECKERS'" v-bind="props" @action="emit('action', $event)" />
    <werewolf-chat v-else-if="state.type === 'WEREWOLF'" v-bind="props" @action="emit('action', $event)" />
  </div>
</template>
