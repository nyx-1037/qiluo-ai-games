<script setup lang="ts">
import { computed } from 'vue'
import { diceFace, diceMotionDuration, diceRotation } from './diceMotion'
import './MonopolyDice.scss'

/** 立方体只旋转到 props 已确认的点数；rolling 仅播放翻滚动画，不生成新点数。 */
const props = withDefaults(defineProps<{
  values: number[]
  rolling?: boolean
  reducedMotion?: boolean
  size?: number
}>(), {
  rolling: false,
  reducedMotion: false,
  size: 64,
})

const PIPS: Record<number, number[]> = {
  1: [4],
  2: [0, 8],
  3: [0, 4, 8],
  4: [0, 2, 6, 8],
  5: [0, 2, 4, 6, 8],
  6: [0, 2, 3, 5, 6, 8],
}

const faces = computed(() => props.values.map(diceFace))
const rolling = computed(() => props.rolling && !props.reducedMotion)
const label = computed(() => (faces.value.length ? `骰子 ${faces.value.join(' + ')} 点` : '尚未掷骰'))
const rootStyle = computed(() => ({
  '--ql-dice-size': `${Math.max(24, Math.trunc(props.size) || 64)}px`,
  '--ql-dice-duration': `${diceMotionDuration(props.reducedMotion)}ms`,
}))
const dieStyle = (face: number) => {
  const rotation = diceRotation(face)
  return { transform: `rotateX(${rotation.x}deg) rotateY(${rotation.y}deg)` }
}
const pips = (face: number) => {
  const on = new Set(PIPS[face] ?? [])
  return Array.from({ length: 9 }, (_, cell) => on.has(cell))
}
</script>

<template>
  <div
    class="ql-dice3d"
    :class="{ 'is-rolling': rolling, 'is-reduced': reducedMotion }"
    :style="rootStyle"
    :data-rolling="rolling ? 'on' : 'off'"
    role="img"
    :aria-label="label"
  >
    <div v-for="(face, index) in faces" :key="index" class="ql-dice3d__die" :data-value="face" :style="dieStyle(face)">
      <div class="ql-dice3d__tumble">
        <div class="ql-dice3d__cube">
          <div v-for="side in 6" :key="side" class="ql-dice3d__face" :class="`ql-dice3d__face--${side}`">
            <span v-for="(on, cell) in pips(side)" :key="cell" class="ql-dice3d__cell" :class="{ 'is-on': on }" />
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
