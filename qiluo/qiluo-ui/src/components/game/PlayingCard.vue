<script setup lang="ts">
import { computed } from 'vue'
// 牌面展示适配：0–51 按点数 3–2 分组，52/53 分别为小王和大王。
const props = defineProps<{ card?: number; back?: boolean }>()
const rank = computed(() => props.card == null ? '' : props.card === 52 ? '小王' : props.card === 53 ? '大王' : ['3', '4', '5', '6', '7', '8', '9', '10', 'J', 'Q', 'K', 'A', '2'][Math.floor(props.card / 4)] ?? '?')
const suit = computed(() => (props.card ?? 0) % 4)
const red = computed(() => props.card === 53 || ((props.card ?? 0) < 52 && [1, 2].includes(suit.value)))
const paths = [
  'M12 2C9 7 1 10 3 15C4 19 9 20 11 16L9 23H15L13 16C16 20 20 19 21 15C23 10 15 7 12 2Z',
  'M12 22L2 11C-3 2 8 -2 12 6C16 -2 27 2 22 11Z',
  'M12 1L23 12L12 23L1 12Z',
  'M12 2C4 2 6 10 9 11C1 6 -2 18 5 18C8 18 10 16 11 15L8 23H16L13 15C16 20 24 19 24 13C24 7 17 8 15 11C19 7 19 2 12 2Z',
]
</script>

<template>
  <svg viewBox="0 0 68 96" class="ql-playing-card" :class="{ red }" role="img" :aria-label="back ? '隐藏手牌' : `${rank}${card != null && card < 52 ? ['黑桃', '红桃', '方块', '梅花'][suit] : ''}`">
    <rect x="1" y="1" width="66" height="94" rx="6" fill="var(--ql-game-card)" stroke="var(--ql-game-line)" />
    <g v-if="back"><rect x="6" y="6" width="56" height="84" rx="3" fill="var(--ql-game-soft)" stroke="var(--ql-primary)" /><path d="M10 14L58 82M10 38L44 86M24 10L58 58M10 82L58 14M10 58L44 10M24 86L58 38" stroke="var(--ql-primary)" opacity=".4" /><path d="M34 34L45 48L34 62L23 48Z" fill="var(--ql-primary)" /></g>
    <g v-else fill="currentColor"><text x="7" y="22" :font-size="card != null && card >= 52 ? 11 : 19" font-weight="600" font-family="Georgia,serif">{{ rank }}</text><g v-if="card != null && card < 52"><path :d="paths[suit]" transform="translate(7 27) scale(.48)" /><path :d="paths[suit]" transform="translate(23 40) scale(1.15)" /><text x="46" y="85" font-size="16" font-family="Georgia,serif">{{ rank }}</text></g><g v-else><path d="M18 52L23 38L34 48L45 38L50 52L46 69H22Z" fill="none" stroke="currentColor" stroke-width="2" /><circle cx="28" cy="59" r="2" /><circle cx="40" cy="59" r="2" /><path d="M29 65Q34 68 39 65" fill="none" stroke="currentColor" /></g></g>
  </svg>
</template>
