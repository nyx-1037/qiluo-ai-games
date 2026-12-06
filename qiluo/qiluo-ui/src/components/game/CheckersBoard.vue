<script setup lang="ts">
import type { GameAction } from '@/types/game'
import ChineseCheckersBoard from './ChineseCheckersBoard.vue'
import DraughtsBoard from './DraughtsBoard.vue'
import type { CheckersProps } from './checkersUi'

/** 变体分发：只按服务端投影的 variant 选择绘制组件，规则与数据均不在本层产生。 */
const props = defineProps<CheckersProps>()
const emit = defineEmits<{ action: [value: GameAction] }>()
</script>

<template>
  <draughts-board v-if="state.checkers?.variant === 'INTL'" v-bind="props" @action="emit('action', $event)" />
  <chinese-checkers-board v-else v-bind="props" @action="emit('action', $event)" />
</template>
