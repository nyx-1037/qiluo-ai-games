<script setup lang="ts">
import { computed } from 'vue'

/** 自包含原创微缩模型；外部只传类型与已确认骰子值，不拼接 SVG/HTML。 */
const props = withDefaults(defineProps<{ kind: string; level?: number; value?: number }>(), { level: 0, value: 0 })
const pips = computed(() => {
  const corners = [[19, 18], [45, 44], [45, 18], [19, 44]]
  if (props.value === 1) return [[32, 31]]
  if (props.value === 2) return corners.slice(0, 2)
  if (props.value === 3) return [...corners.slice(0, 2), [32, 31]]
  if (props.value === 4) return corners
  if (props.value === 5) return [...corners, [32, 31]]
  return props.value === 6 ? [...corners, [19, 31], [45, 31]] : []
})
</script>

<template>
  <svg class="ql-monopoly-icon" :data-kind="kind" viewBox="0 0 64 64" aria-hidden="true" focusable="false">
    <ellipse cx="32" cy="56" rx="25" ry="5" fill="var(--mn-shadow)" />
    <g v-if="!['dice', 'boat', 'fox'].includes(kind)">
      <path d="m6 46 26-12 26 12v5L32 63 6 51Z" fill="var(--mn-side)" />
      <path d="m6 46 26-12 26 12-26 12Z" fill="var(--mn-land)" />
    </g>
    <g v-if="kind === 'house' || kind === 'tower'">
      <path d="m14 28 18 9v19L14 47Z" fill="var(--mn-face)" />
      <path d="m32 37 19-9v19l-19 9Z" fill="var(--mn-side)" />
      <path d="m10 28 22-19 23 19-23 11Z" fill="var(--mn-district, var(--mn-roof))" />
      <path d="m32 9 23 19-23 11Z" fill="var(--mn-depth)" opacity=".16" />
      <path d="m20 36 6 3v9l-6-3m19-6 6-3v6l-6 3" fill="var(--mn-green)" />
      <g v-if="level > 0 || kind === 'tower'">
        <path d="m22 13 10 5v17l-10-5Z" fill="var(--mn-face)" />
        <path d="m32 18 12-5v17l-12 5Z" fill="var(--mn-side)" />
        <path d="m19 13 13-8 15 8-15 7Z" fill="var(--mn-district, var(--mn-roof))" />
        <path d="m26 22 3 1m7 0 4-2" stroke="var(--mn-green)" stroke-width="3" />
      </g>
      <path v-if="level === 5" d="M35 8V1h14v8Z" fill="var(--mn-gold)" />
    </g>
    <g v-else-if="kind === 'station' || kind === 'train'">
      <path d="m10 26 22-13 22 12v23L32 59 10 48Z" fill="var(--mn-side)" />
      <path d="M10 26h31v23H10Z" fill="var(--mn-face)" />
      <path d="m7 26 18-17 33 15-17 6Z" fill="var(--mn-green)" />
      <rect x="17" y="28" width="19" height="21" rx="5" fill="var(--mn-roof)" />
      <rect x="20" y="31" width="13" height="7" rx="2" fill="var(--mn-water)" />
      <path d="m17 56 6-10m13 10-5-10m-16 6h24" stroke="var(--mn-depth)" stroke-width="2" />
      <circle cx="22" cy="43" r="2" fill="var(--mn-face)" /><circle cx="31" cy="43" r="2" fill="var(--mn-face)" />
    </g>
    <g v-else-if="kind === 'chance' || kind === 'community'">
      <path d="m22 12 27 5 3 35-29 4Z" fill="var(--mn-side)" />
      <path d="m10 15 30-6 7 40-30 6Z" fill="var(--mn-face)" />
      <path d="m10 15 30-6 1 7-30 6Z" fill="var(--mn-gold)" />
      <g v-if="kind === 'chance'" fill="none" stroke="var(--mn-roof)" stroke-width="4" stroke-linecap="round">
        <path d="M23 30c-1-8 12-10 13-2 1 5-5 6-5 10" /><path d="M32 44h.1" />
      </g>
      <path v-else d="m18 35 12-12 13 8-4 2 2 12-18 3-2-13Z" fill="var(--mn-green)" />
    </g>
    <g v-else-if="kind === 'jail'">
      <path d="m12 27 20-10 22 10v23L32 60 12 49Z" fill="var(--mn-side)" />
      <path d="m12 27 20 10v23L12 49Z" fill="var(--mn-face)" />
      <path d="m9 25 23-14 25 14v7L32 44 9 32Z" fill="var(--mn-green)" />
      <path d="m18 37v14m8-10v14m12-12v11m8-16v12" stroke="var(--mn-depth)" stroke-width="3" />
    </g>
    <g v-else-if="kind === 'coins'">
      <path d="M10 36v11c0 9 27 9 27 0V36Z" fill="var(--mn-gold)" />
      <ellipse cx="23.5" cy="36" rx="13.5" ry="6" fill="var(--mn-sand)" />
      <path d="M29 23v22c0 9 27 9 27 0V23Z" fill="var(--mn-gold)" />
      <path d="M29 31c4 8 23 8 27 0m-27 8c4 8 23 8 27 0" fill="none" stroke="var(--mn-sand)" stroke-width="2" />
      <ellipse cx="42.5" cy="23" rx="13.5" ry="6" fill="var(--mn-sand)" />
      <path d="m37 23 5-3 6 3-6 3Z" fill="var(--mn-gold)" />
    </g>
    <g v-else-if="kind === 'dice'">
      <rect x="7" y="11" width="50" height="50" rx="10" fill="var(--mn-side)" />
      <rect x="7" y="5" width="50" height="50" rx="10" fill="var(--mn-face)" stroke="var(--mn-side)" />
      <circle v-for="point in pips" :key="`${point[0]}-${point[1]}`" :cx="point[0]" :cy="point[1]" r="4" fill="var(--mn-depth)" />
    </g>
    <g v-else-if="kind === 'boat'">
      <path d="m5 43 27 6 27-10-10 15-21 7-16-8Z" fill="var(--mn-face)" />
      <path d="m28 61 21-7 10-15-27 10Z" fill="var(--mn-roof)" />
      <path d="M31 47V5" stroke="var(--mn-depth)" stroke-width="2.5" />
      <path d="M27 10 8 37l19 5Z" fill="var(--mn-face)" /><path d="M36 12v30l21-6Z" fill="var(--mn-roof)" />
    </g>
    <g v-else-if="kind === 'fox'">
      <path d="m12 40-3-30 21 13 23-13-2 31-19 18Z" fill="var(--mn-roof)" />
      <path d="m12 40 15-9 5 19 5-19 14 10-19 18Z" fill="var(--mn-face)" />
      <path d="m14 17 10 7-8 5m33-12-11 7 8 5" fill="var(--mn-side)" />
      <circle cx="23" cy="34" r="2.5" fill="var(--mn-depth)" /><circle cx="41" cy="34" r="2.5" fill="var(--mn-depth)" />
      <path d="m27 47 5 5 5-5Z" fill="var(--mn-depth)" />
    </g>
    <g v-else-if="kind === 'go'">
      <path d="M23 50V7" stroke="var(--mn-depth)" stroke-width="4" />
      <path d="M25 9c12-8 16 7 29 0v22c-13 6-17-8-29 0Z" fill="var(--mn-green)" />
      <path d="M31 19h14m-5-5 6 5-6 5" fill="none" stroke="var(--mn-face)" stroke-width="2.5" />
    </g>
    <g v-else-if="kind === 'park'">
      <path d="M24 25v27" stroke="var(--mn-roof)" stroke-width="5" /><ellipse cx="24" cy="24" rx="14" ry="18" fill="var(--mn-green)" />
      <path d="m39 38 16 7v7l-16-7Z" fill="var(--mn-roof)" /><path d="m39 47v8m13-3v9" stroke="var(--mn-depth)" stroke-width="3" />
    </g>
    <g v-else-if="kind === 'electric'">
      <path d="m14 29 18-10 19 10v20L32 60 14 49Z" fill="var(--mn-side)" />
      <path d="m14 29 18 10v21L14 49Z" fill="var(--mn-face)" />
      <path d="m10 29 22-14 24 14-23 11Z" fill="var(--mn-green)" />
      <path d="m32 15 24 14-23 11Z" fill="var(--mn-depth)" opacity=".14" />
      <path d="m24 40 6 3v9l-6-3m15-9 5-3v9l-5 3" fill="var(--mn-roof)" />
      <path d="m37 21-11 16 8-2-2 13 12-19-9 3Z" fill="var(--mn-gold)" />
    </g>
    <g v-else-if="kind === 'water'">
      <path d="m24 38 8-4 12 5v12l-12 6-8-4Z" fill="var(--mn-side)" />
      <path d="m32 34 12 5-12 6-8-4Z" fill="var(--mn-face)" />
      <path d="m26 18 6-3 9 4v15l-9 5-6-4Z" fill="var(--mn-face)" />
      <path d="m32 19 9 4v15l-9 5Z" fill="var(--mn-side)" />
      <path d="m23 18 9-6 12 6-12 5Z" fill="var(--mn-green)" />
      <path d="m23 22 12 5 12-5v3l-12 5-12-5Z" fill="var(--mn-water)" />
      <path d="m27 42-4 11m17-9 3 9m-13-7v9" stroke="var(--mn-roof)" stroke-width="2.5" />
      <path d="M44 27c3 4 4 6 0 8-4-2-3-4 0-8Z" fill="var(--mn-water-ink)" />
    </g>
    <g v-else-if="kind === 'gojail'">
      <path d="m10 36 23-12 23 11v10L34 58 10 46Z" fill="var(--mn-side)" />
      <path d="m10 36 24 12v10L10 46Z" fill="var(--mn-face)" />
      <path d="m10 36 23-12 23 11-23 13Z" fill="var(--mn-green)" />
      <path d="m26 19 13-6 13 7-13 7Z" fill="var(--mn-face)" />
      <path d="m39 13 13 7v7l-13 7Z" fill="var(--mn-side)" />
      <path d="m26 19 13 7v7l-13-6Z" fill="var(--mn-water)" />
      <path d="m29 38 10 4v5l-10-4Z" fill="var(--mn-water)" />
      <path d="m43 42 7-4v5l-7 4Z" fill="var(--mn-water)" />
      <path d="m16 40 8 4m21-1 9-4" stroke="var(--mn-depth)" stroke-width="2" />
      <circle cx="18" cy="51" r="4" fill="var(--mn-depth)" />
      <circle cx="47" cy="53" r="4" fill="var(--mn-depth)" />
      <path d="M35 8h10v4H35Z" fill="var(--mn-roof)" />
      <path d="M39 8V4h2v4" stroke="var(--mn-depth)" stroke-width="2" />
    </g>
    <g v-else>
      <path d="m14 22 20-12 18 10v31L32 61 14 51Z" fill="var(--mn-side)" />
      <path d="m14 22 18 9v30L14 51Z" fill="var(--mn-face)" /><path d="m14 22 20-12 18 10-20 11Z" fill="var(--mn-green)" />
      <path d="m36 23-13 19 10-2-2 14 14-23-10 3Z" fill="var(--mn-gold)" />
    </g>
  </svg>
</template>
