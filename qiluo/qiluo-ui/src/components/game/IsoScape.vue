<script setup lang="ts">
// 纯装饰等距场景：颜色全部由 --ql-* 派生，对辅助技术隐藏且不拦截指针；父容器需要 position: relative。
import { computed, useId } from 'vue'

type IsoVariant = 'dawn' | 'dusk' | 'night'
interface Placement { x: number; y: number; s: number }

const VARIANTS: readonly IsoVariant[] = ['dawn', 'dusk', 'night']
const props = withDefaults(defineProps<{ variant?: IsoVariant; reducedMotion?: boolean }>(), { variant: 'dawn', reducedMotion: false })
const scene = computed<IsoVariant>(() => (VARIANTS.includes(props.variant) ? props.variant : 'dawn'))
const animated = computed(() => !props.reducedMotion)

const VIEW_W = 800
const VIEW_H = 520
const LATTICE_ANGLES = [0, 30, 150] as const
const LATTICE_GAP = 46

/** 等距网格：把三条方向的平行线裁进平台顶面。 */
function latticePath(angle: number, gap: number): string {
  const rad = (angle * Math.PI) / 180
  const dx = Math.cos(rad)
  const dy = Math.sin(rad)
  const nx = -dy
  const ny = dx
  const corners: [number, number][] = [[0, 0], [VIEW_W, 0], [VIEW_W, VIEW_H], [0, VIEW_H]]
  const projections = corners.map(([x, y]) => x * nx + y * ny)
  const min = Math.min(...projections)
  const max = Math.max(...projections)
  const reach = Math.hypot(VIEW_W, VIEW_H)
  const segments: string[] = []
  for (let offset = Math.ceil(min / gap) * gap; offset <= max; offset += gap) {
    const px = nx * offset
    const py = ny * offset
    segments.push(`M ${(px - dx * reach).toFixed(1)} ${(py - dy * reach).toFixed(1)} L ${(px + dx * reach).toFixed(1)} ${(py + dy * reach).toFixed(1)}`)
  }
  return segments.join(' ')
}

const lattice = LATTICE_ANGLES.map((angle) => latticePath(angle, LATTICE_GAP))
const clipId = `ql-iso-clip-${useId()}`

const houses: Placement[] = [{ x: 300, y: 252, s: 0.9 }, { x: 520, y: 292, s: 0.82 }]
const trees: Placement[] = [{ x: 184, y: 300, s: 0.86 }, { x: 620, y: 296, s: 0.8 }, { x: 402, y: 352, s: 0.7 }]
const stars = [
  { x: 300, y: 96, r: 2.6 },
  { x: 500, y: 78, r: 2 },
  { x: 652, y: 196, r: 3 },
  { x: 156, y: 208, r: 2.2 },
  { x: 400, y: 52, r: 2.4 },
  { x: 560, y: 150, r: 1.8 },
  { x: 236, y: 150, r: 2 },
]
</script>

<template>
  <div
    class="ql-iso-scape"
    :class="[`ql-iso-scape--${scene}`, { 'is-reduced': !animated }]"
    :data-variant="scene"
    aria-hidden="true"
    style="pointer-events: none"
  >
    <svg class="ql-iso-scape__svg" viewBox="0 0 800 520" preserveAspectRatio="xMidYMid slice" focusable="false">
      <defs>
        <clipPath :id="clipId">
          <path d="M 400 90 L 700 250 L 400 410 L 100 250 Z" />
        </clipPath>
      </defs>

      <circle v-if="scene === 'night'" class="ql-iso-scape__moon" cx="640" cy="104" r="34" />
      <circle v-else class="ql-iso-scape__sun" :cx="scene === 'dawn' ? 176 : 628" :cy="scene === 'dawn' ? 118 : 168" r="44" />
      <g :class="{ 'ql-iso-scape__drift': animated }">
        <path class="ql-iso-scape__cloud" d="M120 96h96a20 20 0 0 0 0-40a28 28 0 0 0-52-10a24 24 0 0 0-44 12a19 19 0 0 0 0 38Z" />
        <path class="ql-iso-scape__cloud" d="M548 232h72a15 15 0 0 0 0-30a21 21 0 0 0-39-8a18 18 0 0 0-33 9a14 14 0 0 0 0 29Z" />
      </g>
      <template v-if="scene === 'night'">
        <circle
          v-for="star in stars"
          :key="`${star.x}-${star.y}`"
          class="ql-iso-scape__star"
          :class="{ 'ql-iso-scape__twinkle': animated }"
          :cx="star.x"
          :cy="star.y"
          :r="star.r"
        />
      </template>

      <ellipse class="ql-iso-scape__shadow" cx="400" cy="446" rx="344" ry="46" />
      <path class="ql-iso-scape__side ql-iso-scape__side--left" d="M 100 250 L 400 410 L 400 441 L 100 281 Z" />
      <path class="ql-iso-scape__side" d="M 400 410 L 700 250 L 700 281 L 400 441 Z" />
      <path class="ql-iso-scape__top" d="M 400 90 L 700 250 L 400 410 L 100 250 Z" />
      <path class="ql-iso-scape__edge" d="M 400 90 L 700 250 L 400 410 L 100 250 Z" />

      <g :clip-path="`url(#${clipId})`">
        <path v-for="(line, index) in lattice" :key="`lattice-${index}`" class="ql-iso-scape__lattice" :d="line" />
        <path class="ql-iso-scape__road" d="M 168 278 L 400 396 L 632 282" />
        <path class="ql-iso-scape__road-line" d="M 168 278 L 400 396 L 632 282" />
      </g>

      <g class="ql-iso-scape__pool" transform="translate(352 330)">
        <ellipse class="ql-iso-scape__water" rx="52" ry="27" />
        <ellipse class="ql-iso-scape__water-inner" cy="-3" rx="37" ry="17" />
        <path class="ql-iso-scape__water-line" :class="{ 'ql-iso-scape__shimmer': animated }" d="M -22 -2 q 22 -10 44 0" />
      </g>

      <g
        v-for="(house, index) in houses"
        :key="`house-${index}`"
        class="ql-iso-scape__house"
        :transform="`translate(${house.x} ${house.y}) scale(${house.s})`"
      >
        <ellipse class="ql-iso-scape__shadow" cx="0" cy="2" rx="38" ry="12" />
        <path class="ql-iso-scape__wall" d="M -31 -68 L 0 -82 L 30 -68 L 30 -14 L 0 0 L -31 -14 Z" />
        <path class="ql-iso-scape__wall-side" d="M 0 -54 L 30 -68 L 30 -14 L 0 0 Z" />
        <path class="ql-iso-scape__roof" d="M -34 -68 L 0 -86 L 33 -68 L 0 -52 Z" />
        <path class="ql-iso-scape__roof-shade" d="M 0 -86 L 33 -68 L 0 -52 Z" />
        <path class="ql-iso-scape__window" d="M -22 -56 l 10 5 M -22 -46 l 10 5 M -22 -36 l 10 5" />
      </g>

      <g
        v-for="(tree, index) in trees"
        :key="`tree-${index}`"
        class="ql-iso-scape__tree"
        :transform="`translate(${tree.x} ${tree.y}) scale(${tree.s})`"
      >
        <ellipse class="ql-iso-scape__shadow" cy="6" rx="17" ry="6" />
        <path class="ql-iso-scape__trunk" d="M 0 6 L 0 -16" />
        <ellipse class="ql-iso-scape__leaf" cy="-24" rx="13" ry="18" />
        <path class="ql-iso-scape__leaf-shade" d="M 0 -42 a 13 18 0 0 1 0 36 Z" />
      </g>

      <g class="ql-iso-scape__tower" transform="translate(644 318) scale(0.8)">
        <ellipse class="ql-iso-scape__shadow" cx="0" cy="5" rx="22" ry="8" />
        <path class="ql-iso-scape__wall" d="M -10 0 L -7 -62 L 7 -62 L 10 0 Z" />
        <path class="ql-iso-scape__tower-stripe" d="M -9.6 -12 L 9.6 -12 M -8.6 -27 L 8.6 -27 M -7.6 -42 L 7.6 -42 M -7.2 -54 L 7.2 -54" />
        <path class="ql-iso-scape__roof" d="M -12 -62 L 0 -86 L 12 -62 Z" />
        <path class="ql-iso-scape__pole" d="M 0 -86 L 0 -98" />
        <path class="ql-iso-scape__flag" :class="{ 'ql-iso-scape__wave': animated }" d="M 0 -98 L 21 -91 L 0 -84 Z" />
      </g>
    </svg>
  </div>
</template>

<style scoped>
.ql-iso-scape {
  --ql-iso-ground: color-mix(in srgb, var(--ql-warning) 22%, var(--ql-bg));
  --ql-iso-side: color-mix(in srgb, var(--ql-warning) 36%, var(--ql-bg));
  --ql-iso-line: var(--ql-text-secondary);
  --ql-iso-depth: var(--ql-text);
  --ql-iso-wall: color-mix(in srgb, var(--ql-bg) 86%, var(--ql-text));
  --ql-iso-roof: color-mix(in srgb, var(--ql-primary) 78%, var(--ql-text));
  --ql-iso-leaf: color-mix(in srgb, var(--ql-success) 72%, var(--ql-text));
  --ql-iso-trunk: color-mix(in srgb, var(--ql-warning) 52%, var(--ql-text));
  --ql-iso-water: color-mix(in srgb, var(--ql-primary) 36%, var(--ql-bg));
  --ql-iso-sun: color-mix(in srgb, var(--ql-warning) 72%, var(--ql-bg));
  --ql-iso-cloud: color-mix(in srgb, var(--ql-bg) 82%, var(--ql-text));
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  user-select: none;
}

.ql-iso-scape--dusk {
  --ql-iso-ground: color-mix(in srgb, var(--ql-danger) 16%, var(--ql-bg));
  --ql-iso-side: color-mix(in srgb, var(--ql-danger) 30%, var(--ql-bg));
  --ql-iso-roof: color-mix(in srgb, var(--ql-danger) 70%, var(--ql-text));
  --ql-iso-sun: color-mix(in srgb, var(--ql-danger) 45%, var(--ql-warning));
}

.ql-iso-scape--night {
  --ql-iso-ground: color-mix(in srgb, var(--ql-primary) 20%, var(--ql-bg));
  --ql-iso-side: color-mix(in srgb, var(--ql-primary) 34%, var(--ql-bg));
  --ql-iso-wall: color-mix(in srgb, var(--ql-bg) 74%, var(--ql-text));
  --ql-iso-leaf: color-mix(in srgb, var(--ql-primary) 50%, var(--ql-text));
  --ql-iso-water: color-mix(in srgb, var(--ql-primary) 48%, var(--ql-bg));
}

html.dark .ql-iso-scape {
  --ql-iso-wall: color-mix(in srgb, var(--ql-text) 24%, var(--ql-bg));
  --ql-iso-cloud: color-mix(in srgb, var(--ql-text) 30%, var(--ql-bg));
}

.ql-iso-scape__svg { display: block; width: 100%; height: 100%; pointer-events: none; }
.ql-iso-scape__top { fill: var(--ql-iso-ground); }
.ql-iso-scape__edge { fill: none; stroke: var(--ql-iso-line); stroke-width: 1.4; opacity: .5; }
.ql-iso-scape__side { fill: var(--ql-iso-side); }
.ql-iso-scape__side--left { fill: color-mix(in srgb, var(--ql-iso-side) 72%, var(--ql-iso-depth)); }
.ql-iso-scape__shadow { fill: var(--ql-iso-depth); opacity: .12; }
.ql-iso-scape__lattice { fill: none; stroke: var(--ql-iso-line); stroke-width: 1; opacity: .16; }
.ql-iso-scape__road { fill: none; stroke: var(--ql-iso-side); stroke-width: 18; stroke-linecap: round; stroke-linejoin: round; }
.ql-iso-scape__road-line { fill: none; stroke: var(--ql-iso-wall); stroke-width: 2.4; stroke-dasharray: 10 12; opacity: .7; }
.ql-iso-scape__wall { fill: var(--ql-iso-wall); }
.ql-iso-scape__wall-side { fill: color-mix(in srgb, var(--ql-iso-wall) 72%, var(--ql-iso-depth)); }
.ql-iso-scape__roof { fill: var(--ql-iso-roof); }
.ql-iso-scape__roof-shade { fill: color-mix(in srgb, var(--ql-iso-roof) 66%, var(--ql-iso-depth)); }
.ql-iso-scape__window { fill: none; stroke: var(--ql-iso-leaf); stroke-width: 4; stroke-linecap: round; }
.ql-iso-scape--night .ql-iso-scape__window { stroke: var(--ql-warning); }
.ql-iso-scape__trunk { fill: none; stroke: var(--ql-iso-trunk); stroke-width: 4; stroke-linecap: round; }
.ql-iso-scape__leaf { fill: var(--ql-iso-leaf); }
.ql-iso-scape__leaf-shade { fill: color-mix(in srgb, var(--ql-iso-leaf) 68%, var(--ql-iso-depth)); }
.ql-iso-scape__water { fill: var(--ql-iso-water); }
.ql-iso-scape__water-inner { fill: color-mix(in srgb, var(--ql-iso-water) 70%, var(--ql-iso-wall)); }
.ql-iso-scape__water-line { fill: none; stroke: var(--ql-iso-wall); stroke-width: 2; opacity: .6; }
.ql-iso-scape__tower-stripe { fill: none; stroke: var(--ql-iso-roof); stroke-width: 5; }
.ql-iso-scape__pole { fill: none; stroke: var(--ql-iso-trunk); stroke-width: 2.5; stroke-linecap: round; }
.ql-iso-scape__flag { fill: var(--ql-iso-leaf); }
.ql-iso-scape__sun { fill: var(--ql-iso-sun); }
.ql-iso-scape__moon { fill: var(--ql-iso-cloud); }
.ql-iso-scape__cloud { fill: var(--ql-iso-cloud); opacity: .8; }
.ql-iso-scape__star { fill: var(--ql-iso-sun); }

.ql-iso-scape__drift { animation: ql-iso-drift 18s ease-in-out infinite alternate; }
.ql-iso-scape__twinkle { animation: ql-iso-twinkle 2.6s ease-in-out infinite; }
.ql-iso-scape__shimmer { animation: ql-iso-shimmer 3.2s ease-in-out infinite; }
.ql-iso-scape__wave { transform-box: fill-box; transform-origin: 0 50%; animation: ql-iso-wave 2.4s ease-in-out infinite; }

.ql-iso-scape.is-reduced,
.ql-iso-scape.is-reduced * {
  animation: none !important;
  transition: none !important;
}

@media (prefers-reduced-motion: reduce) {
  .ql-iso-scape,
  .ql-iso-scape * {
    animation: none !important;
    transition: none !important;
  }
}

@keyframes ql-iso-drift {
  from { transform: translateX(-14px); }
  to { transform: translateX(18px); }
}

@keyframes ql-iso-twinkle {
  0%, 100% { opacity: .35; }
  50% { opacity: 1; }
}

@keyframes ql-iso-shimmer {
  0%, 100% { opacity: .35; }
  50% { opacity: .9; }
}

@keyframes ql-iso-wave {
  0%, 100% { transform: skewY(-4deg); }
  50% { transform: skewY(6deg); }
}
</style>
