<script setup lang="ts">
/** 原创矢量纸景：纯 UI、无网络资源，可直接用于广场封面。 */
withDefaults(defineProps<{ scriptId?: string; cover?: boolean }>(), { scriptId: 'HARBOR', cover: false })
</script>

<template>
  <svg class="adventure-artwork" :class="{ 'is-cover': cover }" viewBox="0 0 360 220" aria-hidden="true" focusable="false">
    <ellipse class="art-halo" cx="180" cy="109" rx="145" ry="94" />
    <path class="art-orbit" d="M24 149Q170 215 339 126M47 60Q218 9 315 73" />
    <circle class="art-star" cx="72" cy="53" r="3" /><circle class="art-star" cx="297" cy="102" r="4" />
    <path class="art-star" d="M276 34v14m-7-7h14M38 112v10m-5-5h10" />
    <g v-if="scriptId === 'SPACE'">
      <ellipse class="art-base" cx="180" cy="159" rx="121" ry="31" />
      <path class="art-side" d="M61 150v14q119 65 238 0v-14L180 111Z" />
      <path class="art-top" d="m61 150 119-44 119 44-119 44Z" />
      <ellipse class="art-orbit" cx="177" cy="106" rx="100" ry="31" transform="rotate(-23 177 106)" />
      <path class="art-face" d="m160 60 31-12 24 17v88l-26 13-29-17Z" />
      <path class="art-side" d="m191 48 24 17v88l-26 13V77Z" />
      <path class="art-light" d="m166 82 17 10v18l-17-9Zm0 34 17 10v18l-17-9Z" />
      <path class="art-top" d="m221 134 23-63 23 50-11 31Z" />
      <path class="art-side" d="m244 71 23 50-11 31-7-36Z" />
      <circle class="art-light" cx="244" cy="109" r="5" />
      <path class="art-detail" d="m94 154 34-13 17 7-34 13Zm23 18 30-11m83-11 22-8" />
    </g>
    <g v-else-if="scriptId === 'MOUNTAIN'">
      <path class="art-base" d="m42 153 136-82 147 77-139 62Z" />
      <path class="art-side" d="m70 155 65-111 65 124-66 23Z" />
      <path class="art-face" d="m70 155 65-111-5 116-22 14Z" />
      <path class="art-top" d="m113 81 22-37 22 41-19-7-11 12Z" />
      <path class="art-side" d="m155 164 64-130 75 134-73 32Z" />
      <path class="art-face" d="m155 164 64-130-11 125-31 28Z" />
      <path class="art-top" d="m200 72 19-38 22 39-18-8-10 17Z" />
      <path class="art-path" d="M178 196q-35-18-19-31t49-23" />
      <path class="art-detail" d="M79 129v38m-9-25 9-19 11 23M278 132v41m-10-26 10-23 12 26" />
      <path class="art-light" d="m172 153 11-6 11 6v19l-11 6-11-6Z" />
    </g>
    <g v-else-if="scriptId === 'FOREST'">
      <ellipse class="art-base" cx="180" cy="165" rx="127" ry="35" />
      <path class="art-side" d="m89 113 7 66 12 3-4-69m140-2-5 62 12 2 8-63" />
      <path class="art-face" d="M54 126 97 33l41 100-41 18Zm153 0 45-96 43 104-43 16Z" />
      <path class="art-side" d="m97 33 41 100-41 18Zm155-3 43 104-43 16Z" />
      <path class="art-top" d="m130 130 50-42 49 44-48 19Z" />
      <path class="art-face" d="m140 133 41 15v46l-41-20Z" />
      <path class="art-side" d="m181 148 40-14v40l-40 20Z" />
      <path class="art-light" d="m152 147 15 6v20l-15-6Zm40 9 15-6v14l-15 6Z" />
      <path class="art-path" d="M173 197q-29-5-54-1" />
      <circle class="art-star" cx="144" cy="68" r="4" /><circle class="art-star" cx="214" cy="52" r="3" />
    </g>
    <g v-else-if="scriptId === 'CUSTOM'">
      <path class="art-base" d="m66 161 115-64 118 64-118 52Z" />
      <path class="art-face" d="m89 117 82-19 11 19v66l-93-36Z" />
      <path class="art-side" d="m182 117 16-18 74 18v30l-90 36Z" />
      <path class="art-top" d="m89 117 72-36 21 30 20-30 70 36-73 29-17-10-16 10Z" />
      <path class="art-detail" d="m112 114 45-18m-31 30 33-14m49-10 37 13m-40 2 28 10" />
      <path class="art-light" d="m182 33 10 23 24 9-24 10-10 25-9-25-25-10 25-9Z" />
    </g>
    <g v-else>
      <ellipse class="art-base" cx="180" cy="164" rx="125" ry="30" />
      <path class="art-side" d="m97 153 76-37 88 35-6 20-84 26-76-26Z" />
      <path class="art-top" d="m97 153 76-37 88 35-84 32Z" />
      <path class="art-face" d="m150 158 11-84 30-13 19 94-31 19Z" />
      <path class="art-side" d="m179 83 12-22 19 94-31 19Z" />
      <path class="art-light" d="m148 64 30-15 25 14v25l-26 13-29-14Z" />
      <path class="art-roof" d="m141 65 36-38 34 36-34 16Z" />
      <path class="art-detail" d="M157 70v17m21-8v17m16-26v17m-25 42 10 4v19l-12-4Z" />
      <path class="art-beam" d="m150 70-93-31v54l93-10Zm52 0 110-31v54L202 83Z" />
      <path class="art-orbit" d="M40 168q21 13 44 0m156 21q33 10 70-8M57 189q29 10 52 0" />
      <path class="art-face" d="m215 134 27-9 16 10-27 11Z" /><path class="art-detail" d="m218 135 12 3 10-9" />
    </g>
  </svg>
</template>

<style scoped>
.adventure-artwork { display: block; width: 100%; max-height: 230px; overflow: visible; --art-accent: var(--ql-primary); }
.is-cover { height: 100%; max-height: none; }
.art-halo { fill: color-mix(in srgb, var(--ql-primary) 7%, var(--ql-bg)); }
.art-base { fill: color-mix(in srgb, var(--ql-primary) 12%, var(--ql-bg-muted)); }
.art-side { fill: color-mix(in srgb, var(--ql-primary) 66%, var(--ql-text)); }
.art-face { fill: color-mix(in srgb, var(--ql-primary) 48%, var(--ql-bg)); }
.art-top { fill: color-mix(in srgb, var(--ql-primary) 18%, var(--ql-bg)); stroke: var(--ql-primary); stroke-width: .6; }
.art-light, .art-star { fill: var(--ql-warning); stroke: var(--ql-warning); stroke-linecap: round; }
.art-roof { fill: var(--ql-primary); }
.art-detail { fill: none; stroke: var(--ql-text-secondary); stroke-width: 2; stroke-linejoin: round; }
.art-path { fill: none; stroke: var(--ql-warning); stroke-width: 5; stroke-linecap: round; }
.art-orbit { fill: none; stroke: var(--ql-primary); opacity: .3; stroke-width: 1.5; }
.art-beam { fill: var(--ql-warning); opacity: .15; }
/* 棋盘主题作用域内，插画主色跟随 --bt-*，与木纹 / 石质 / 夜空三套材质协调。 */
.ql-board-skin .art-halo { fill: color-mix(in srgb, var(--bt-accent) 10%, var(--bt-face)); }
.ql-board-skin .art-base { fill: color-mix(in srgb, var(--bt-accent) 16%, var(--bt-face)); }
.ql-board-skin .art-face { fill: color-mix(in srgb, var(--bt-accent) 22%, var(--bt-face)); }
.ql-board-skin .art-side { fill: color-mix(in srgb, var(--bt-metal) 42%, var(--bt-face)); }
.ql-board-skin .art-top { fill: color-mix(in srgb, var(--bt-accent) 26%, var(--bt-face)); stroke: var(--bt-accent); }
.ql-board-skin .art-light, .ql-board-skin .art-star { fill: var(--bt-metal); stroke: var(--bt-metal); }
.ql-board-skin .art-roof { fill: var(--bt-accent); }
.ql-board-skin .art-path { stroke: var(--bt-metal); }
.ql-board-skin .art-beam { fill: var(--bt-metal); }
</style>
