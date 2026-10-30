<script setup lang="ts">
import './Monopoly.scss'
/** 城市插画为原创静态 SVG，广场与棋盘共享材料色，不依赖全局 symbol/渐变 ID。 */
defineProps<{ cover?: boolean }>()
const trees = [{ x: 157, y: 146 }, { x: 316, y: 110 }, { x: 237, y: 67 }]
</script>

<template>
  <svg class="ql-monopoly-skin ql-monopoly-city" :class="{ 'ql-artwork': cover }" viewBox="0 0 420 260" role="img" aria-label="原创海湾微缩城市：灯塔、港口、花园与街区">
    <ellipse cx="211" cy="165" rx="187" ry="77" fill="var(--mn-water)" />
    <ellipse cx="213" cy="168" rx="148" ry="59" fill="var(--mn-shadow)" />
    <path d="m48 118 165-70 161 72v21l-162 77-164-74Z" fill="var(--mn-side)" />
    <path d="m48 118 165-70 161 72-162 72Z" fill="var(--mn-land)" />
    <path d="m86 128 126 55 126-57M133 86l162 74M170 70l162 73M109 145l153-72" fill="none" stroke="var(--mn-paper)" stroke-width="12" />
    <path d="m83 129 129 56 128-57" fill="none" stroke="var(--mn-side)" stroke-width="1.5" stroke-dasharray="3 6" />
    <g>
      <path d="m166 65 31-14 30 14v54l-30 14-31-14Z" fill="var(--mn-face)" />
      <path d="m197 79 30-14v54l-30 14Z" fill="var(--mn-side)" />
      <path d="m163 65 34-18 33 18-33 16Z" fill="var(--mn-roof)" />
      <path d="m197 47 33 18-33 16Z" fill="var(--mn-depth)" opacity=".12" />
      <path d="m174 85 13 6m-13 10 13 6m19-18 13-6m-13 22 13-6" stroke="var(--mn-green)" stroke-width="5" />
    </g>
    <g>
      <path d="m235 94 32-15 29 14v41l-29 15-32-15Z" fill="var(--mn-face)" />
      <path d="m267 107 29-14v41l-29 15Z" fill="var(--mn-side)" />
      <path d="m232 94 35-20 32 19-32 16Z" fill="var(--mn-green)" />
      <path d="m242 112 15 7m17-4 13-6m-45 17 15 7" stroke="var(--mn-roof)" stroke-width="5" />
    </g>
    <g>
      <path d="m109 95 24-12 22 12v27l-21 12-25-13Z" fill="var(--mn-face)" />
      <path d="m134 106 21-11v27l-21 12Z" fill="var(--mn-side)" />
      <path d="m103 96 27-28 31 28-27 14Z" fill="var(--mn-roof)" />
      <path d="m130 68 31 28-27 14Z" fill="var(--mn-depth)" opacity=".15" />
      <path d="m121 112 8 4" stroke="var(--mn-green)" stroke-width="8" />
    </g>
    <g>
      <path d="m270 62 21-10 22 11v18l-21 10-22-10Z" fill="var(--mn-face)" />
      <path d="m292 73 21-10v18l-21 10Z" fill="var(--mn-side)" />
      <path d="m265 64 23-26 31 26-27 13Z" fill="var(--mn-roof)" />
    </g>
    <g v-for="tree in trees" :key="tree.x" :transform="`translate(${tree.x} ${tree.y})`">
      <ellipse cy="7" rx="16" ry="6" fill="var(--mn-shadow)" /><path d="M0 7v-22" stroke="var(--mn-roof)" stroke-width="4" />
      <ellipse cy="-22" rx="12" ry="17" fill="var(--mn-green)" /><path d="M0-39a12 17 0 0 1 0 34Z" fill="var(--mn-depth)" opacity=".12" />
    </g>
    <ellipse cx="218" cy="153" rx="23" ry="11" fill="var(--mn-water)" /><ellipse cx="218" cy="150" rx="16" ry="7" fill="var(--mn-face)" />
    <path d="M218 148v-23m-9 10q9-18 18 0" stroke="var(--mn-water-ink)" fill="none" stroke-width="3" />
    <path d="m103 191 29-14 43 19-30 15Z" fill="var(--mn-roof)" />
    <path d="m110 187 31 14m-19-19 31 14m-19-19 31 14" stroke="var(--mn-sand)" stroke-width="2" />
    <path d="m77 193 16 6 14-7-12-2Z" fill="var(--mn-face)" /><path d="M94 191v-23l-15 20Z" fill="var(--mn-roof)" />
    <path d="M333 178v-45l-8-4-8 4v45Z" fill="var(--mn-face)" />
    <path d="M317 146h16m-16 15h16" stroke="var(--mn-roof)" stroke-width="6" />
    <path d="m313 134 12-17 12 17Z" fill="var(--mn-green)" />
    <path d="M37 175q16-8 30 0m278 17q18-8 32 0m-205 47q18-8 35 0" stroke="var(--mn-face)" stroke-width="2" fill="none" />
  </svg>
</template>
