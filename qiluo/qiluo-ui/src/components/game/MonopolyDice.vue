<script setup lang="ts">
import { computed } from 'vue'
import './MonopolyDice.scss'

/** 立方体只旋转到服务端确认的面；rolling 仅负责翻滚动画，不生成新点数。 */
const props = withDefaults(defineProps<{
  values?: number[]
  rolling?: boolean
  reducedMotion?: boolean
  size?: 'stage' | 'modal' | 'compact'
  label?: string
}>(), {
  values: () => [1, 1],
  rolling: false,
  reducedMotion: false,
  size: 'stage',
  label: '',
})

const clamp = (value: number) => Math.min(6, Math.max(1, Math.trunc(value) || 1))
const dice = computed(() => {
  const count = Math.max(1, Math.min(2, props.values.length))
  return Array.from({ length: count }, (_, index) => clamp(props.values[index] ?? 1))
})
const label = computed(() => props.label || `服务端已确认骰子 ${dice.value.join(' + ')} 点`)
const rotations = ['', 'rotateX(0deg) rotateY(0deg)', 'rotateY(180deg)', 'rotateY(-90deg)', 'rotateY(90deg)', 'rotateX(-90deg)', 'rotateX(90deg)']
const pipLayouts: Record<number, number[]> = {
  1: [4],
  2: [0, 8],
  3: [0, 4, 8],
  4: [0, 2, 6, 8],
  5: [0, 2, 4, 6, 8],
  6: [0, 2, 3, 5, 6, 8],
}
const styleFor = (value: number) => ({ '--die-rotation': rotations[clamp(value)] })
const pipsFor = (face: number) => {
  const on = new Set(pipLayouts[clamp(face)])
  return Array.from({ length: 9 }, (_, index) => on.has(index))
}
</script>

<template>
  <div
    class="mn-dice3d"
    :class="[`mn-dice3d--${size}`, { 'is-rolling': rolling && !reducedMotion, 'is-reduced': reducedMotion }]"
    role="img"
    :aria-label="label"
  >
    <div v-for="(value, index) in dice" :key="index" class="mn-dice3d__die" :style="styleFor(value)">
      <div class="mn-dice3d__tumble">
        <div class="mn-dice3d__cube">
          <div v-for="face in 6" :key="face" class="mn-dice3d__face" :class="`mn-dice3d__face--${face}`">
            <span
              v-for="(on, cell) in pipsFor(face)"
              :key="cell"
              class="mn-dice3d__cell"
              :class="{ 'is-on': on }"
            />
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
