<script setup lang="ts">
import type { GameAction, GameSeat, GameState } from '@/types/game'
import ChineseCheckersBoard from './ChineseCheckersBoard.vue'
import DraughtsBoard from './DraughtsBoard.vue'

defineProps<{
  state: GameState
  humanSeat: number
  seats?: GameSeat[]
  disabled?: boolean
  busy?: boolean
  readonly?: boolean
  reducedMotion?: boolean
}>()
const emit = defineEmits<{ action: [value: GameAction] }>()
</script>

<template>
  <chinese-checkers-board v-if="state.checkers?.variant !== 'INTL'" v-bind="$props" @action="emit('action', $event)" />
  <draughts-board v-else v-bind="$props" @action="emit('action', $event)" />
</template>
