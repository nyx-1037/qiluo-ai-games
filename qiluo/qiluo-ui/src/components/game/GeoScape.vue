<script setup lang="ts">
// 几何美学背景：按场景输出确定性的抽象几何构图（同心圆弧、菱形、轨迹、色带），
// 替代旧版等距村落场景；全部颜色取自 --bt-* 或站点语义 token，不依赖位图与随机数。
import { computed, useId } from 'vue'

export type GeoScapeVariant =
  | 'plaza' | 'gomoku' | 'xiangqi' | 'go' | 'checkers' | 'draughts'
  | 'aeroplane' | 'doudizhu' | 'monopoly' | 'werewolf' | 'adventure' | 'history'

const props = withDefaults(defineProps<{ variant?: GeoScapeVariant }>(), { variant: 'plaza' })

/** 广场横幅为宽扁比例使用独立画布，其余棋盘背景共用 800×520 画布。 */
const viewBox = computed(() => props.variant === 'plaza' ? '0 0 1200 200' : '0 0 800 520')
const uid = useId()
const moonMask = `${uid}-moon`

/** 点阵生成：用于背景中的细小几何点缀，坐标固定可复现。 */
function gridDots(x0: number, y0: number, cols: number, rows: number, gap: number) {
  return Array.from({ length: cols * rows }, (_, index) => ({
    x: x0 + (index % cols) * gap,
    y: y0 + Math.floor(index / cols) * gap,
  }))
}

const plazaDots = gridDots(566, 34, 4, 2, 22)
const gomokuDots = gridDots(606, 296, 3, 3, 22)
const xiangqiDots = gridDots(92, 356, 3, 2, 22)
const doudizhuDots = gridDots(92, 250, 3, 3, 22)
const monopolyDots = gridDots(82, 286, 4, 2, 22)

/** 围棋散落棋子：深浅两色圆片，围绕中心环分布。 */
const goStones = [
  { x: 132, y: 132, r: 16, dark: true }, { x: 176, y: 158, r: 11, dark: false },
  { x: 642, y: 122, r: 14, dark: true }, { x: 678, y: 154, r: 10, dark: false },
  { x: 652, y: 420, r: 15, dark: false }, { x: 610, y: 446, r: 11, dark: true },
  { x: 148, y: 392, r: 14, dark: false }, { x: 108, y: 360, r: 10, dark: true },
  { x: 542, y: 76, r: 10, dark: true }, { x: 252, y: 448, r: 9, dark: false },
]

/** 中国跳棋星盘外/内轮廓：十二点星形。 */
function starPoints(cx: number, cy: number, radius: number) {
  return Array.from({ length: 12 }, (_, index) => {
    const angle = (-90 + index * 30) * Math.PI / 180
    const r = index % 2 === 0 ? radius : radius * 0.46
    return `${(cx + Math.cos(angle) * r).toFixed(1)},${(cy + Math.sin(angle) * r).toFixed(1)}`
  }).join(' ')
}
const checkersStarOuter = computed(() => starPoints(400, 260, 190))
const checkersStarInner = computed(() => starPoints(400, 260, 118))
const checkersMarbles = [
  { x: 400, y: 70, alt: false }, { x: 564, y: 165, alt: true }, { x: 564, y: 355, alt: false },
  { x: 400, y: 450, alt: true }, { x: 236, y: 355, alt: false }, { x: 236, y: 165, alt: true },
]

/** 国际跳棋：左下角棋盘格的菱形几何切片。 */
const draughtsSquares = Array.from({ length: 10 }, (_, index) => {
  const col = index % 5
  const row = Math.floor(index / 5)
  return { x: 92 + col * 58 + (row % 2 === 0 ? 0 : 29), y: 342 + row * 58 }
})

/** 飞行棋：罗盘外圈刻度。 */
const compassTicks = Array.from({ length: 24 }, (_, index) => {
  const angle = (index * 15 * Math.PI) / 180
  const inner = index % 2 === 0 ? 154 : 160
  return {
    x1: (400 + Math.cos(angle) * inner).toFixed(1),
    y1: (260 + Math.sin(angle) * inner).toFixed(1),
    x2: (400 + Math.cos(angle) * 172).toFixed(1),
    y2: (260 + Math.sin(angle) * 172).toFixed(1),
  }
})

/** 斗地主：扇形展开的牌背轮廓角度。 */
const fanCards = [-32, -16, 0, 16, 32].map((angle) => ({ angle }))

/** 大富翁：抽象城市街区色块。 */
const cityBlocks = [
  { x: 92, y: 356, w: 44, h: 54, r: 10, tone: 'geo-primary' },
  { x: 144, y: 372, w: 34, h: 38, r: 8, tone: 'geo-success' },
  { x: 186, y: 342, w: 40, h: 68, r: 10, tone: 'geo-warning' },
  { x: 234, y: 366, w: 34, h: 44, r: 8, tone: 'geo-primary' },
  { x: 628, y: 268, w: 52, h: 46, r: 10, tone: 'geo-success' },
  { x: 170, y: 98, w: 46, h: 46, r: 10, tone: 'geo-warning' },
  { x: 690, y: 330, w: 38, h: 52, r: 8, tone: 'geo-primary' },
]

/** 狼人杀：夜间四角星点位。 */
const werewolfStars = [
  { x: 120, y: 84, s: 15, alt: false }, { x: 236, y: 178, s: 9, alt: true },
  { x: 320, y: 64, s: 11, alt: true }, { x: 474, y: 112, s: 8, alt: false },
  { x: 722, y: 66, s: 12, alt: true }, { x: 760, y: 244, s: 9, alt: false },
  { x: 258, y: 300, s: 8, alt: false }, { x: 534, y: 268, s: 7, alt: true },
]

/** 历史回放：时间弧线上的节点。 */
const historyNodes = [
  { x: 112, y: 384, alt: false }, { x: 196, y: 344, alt: true },
  { x: 280, y: 286, alt: false }, { x: 362, y: 212, alt: true },
  { x: 450, y: 154, alt: false },
]
</script>

<template>
  <div class="ql-board-scape ql-geo-scape" :data-geo="variant" aria-hidden="true">
    <svg class="ql-geo-svg" :viewBox="viewBox" preserveAspectRatio="xMidYMid slice" focusable="false">
      <!-- 游戏广场横幅：右侧同心圆弧、斜切色带与移动轨迹 -->
      <template v-if="variant === 'plaza'">
        <g>
          <path class="geo-primary" d="M 640 200 L 742 0 H 792 L 690 200 Z" />
          <path class="geo-warning" d="M 716 200 L 818 0 H 842 L 740 200 Z" />
          <path class="geo-success" d="M 772 200 L 874 0 H 888 L 786 200 Z" />
        </g>
        <circle class="geo-line-primary" cx="1012" cy="100" r="146" />
        <circle class="geo-line-warning" cx="1012" cy="100" r="112" />
        <circle class="geo-line-primary" cx="1012" cy="100" r="82" />
        <circle class="geo-accent" cx="1012" cy="100" r="52" />
        <circle class="geo-paper" cx="1012" cy="100" r="32" />
        <rect class="geo-line-accent" x="782" y="34" width="62" height="62" rx="12" transform="rotate(45 813 65)" />
        <rect class="geo-warning" x="1122" y="112" width="40" height="40" rx="9" transform="rotate(45 1142 132)" />
        <rect class="geo-primary" x="556" y="126" width="26" height="26" rx="6" transform="rotate(45 569 139)" />
        <polyline class="geo-dash-primary" points="572,164 628,116 686,134 752,78 834,96 892,56" />
        <circle class="geo-dot-primary" cx="572" cy="164" r="5" />
        <circle class="geo-dot-primary" cx="628" cy="116" r="5" />
        <circle class="geo-dot-warning" cx="686" cy="134" r="5" />
        <circle class="geo-dot-primary" cx="752" cy="78" r="5" />
        <circle class="geo-dot-accent" cx="834" cy="96" r="6" />
        <circle class="geo-dot-accent" cx="892" cy="56" r="5" />
        <circle v-for="dot in plazaDots" :key="`pd-${dot.x}-${dot.y}`" class="geo-dot-ink" :cx="dot.x" :cy="dot.y" r="2.2" />
        <path class="geo-success" d="M 930 178 L 962 132 L 994 178 Z" />
        <path class="geo-line-ink" d="M 1104 46 L 1142 46 L 1123 12 Z" />
        <circle class="geo-line-ink" cx="1188" cy="166" r="22" />
      </template>

      <!-- 五子棋：斜向五连珠与同心圆弧 -->
      <template v-else-if="variant === 'gomoku'">
        <circle class="geo-line-warning" cx="720" cy="70" r="132" />
        <circle class="geo-line-primary" cx="720" cy="70" r="96" />
        <circle class="geo-line-ink" cx="720" cy="70" r="62" />
        <circle class="geo-accent" cx="720" cy="70" r="30" />
        <g>
          <circle class="geo-line-accent" cx="96" cy="440" r="22" />
          <circle class="geo-line-primary" cx="144" cy="404" r="22" />
          <circle class="geo-line-accent" cx="192" cy="368" r="22" />
          <circle class="geo-line-primary" cx="240" cy="332" r="22" />
          <circle class="geo-line-accent" cx="288" cy="296" r="22" />
        </g>
        <circle class="geo-ink" cx="96" cy="440" r="13" />
        <circle class="geo-primary" cx="144" cy="404" r="13" />
        <circle class="geo-ink" cx="192" cy="368" r="13" />
        <circle class="geo-primary" cx="240" cy="332" r="13" />
        <circle class="geo-ink" cx="288" cy="296" r="13" />
        <rect class="geo-warning" x="676" y="424" width="44" height="44" rx="10" transform="rotate(45 698 446)" />
        <rect class="geo-line-ink" x="78" y="86" width="54" height="54" rx="12" transform="rotate(45 105 113)" />
        <path class="geo-dash-ink" d="M 40 220 H 130 M 40 244 H 104" />
        <circle v-for="dot in gomokuDots" :key="`gd-${dot.x}-${dot.y}`" class="geo-dot-ink" :cx="dot.x" :cy="dot.y" r="2.4" />
        <path class="geo-success" d="M 652 188 L 682 136 L 712 188 Z" />
        <circle class="geo-line-success" cx="110" cy="200" r="34" />
      </template>

      <!-- 中国象棋：九宫菱形、双环与河界波浪线 -->
      <template v-else-if="variant === 'xiangqi'">
        <rect class="geo-line-danger" x="320" y="180" width="160" height="160" rx="18" transform="rotate(45 400 260)" />
        <rect class="geo-line-ink" x="352" y="212" width="96" height="96" rx="12" transform="rotate(45 400 260)" />
        <circle class="geo-line-primary" cx="176" cy="150" r="92" />
        <circle class="geo-line-ink" cx="176" cy="150" r="56" />
        <circle class="geo-warning" cx="176" cy="150" r="22" />
        <circle class="geo-line-danger" cx="646" cy="372" r="108" />
        <circle class="geo-line-ink" cx="646" cy="372" r="66" />
        <circle class="geo-primary" cx="646" cy="372" r="26" />
        <path class="geo-dash-ink" d="M 26 286 C 150 236 250 336 400 286 S 650 236 774 286" />
        <path class="geo-line-ink" d="M 26 312 C 150 262 250 362 400 312 S 650 262 774 312" />
        <path class="geo-line-danger" d="M 44 400 V 452 H 112 M 44 424 H 84" />
        <path class="geo-line-ink" d="M 756 108 V 56 H 688 M 756 84 H 716" />
        <rect class="geo-danger" x="84" y="72" width="34" height="34" rx="8" transform="rotate(45 101 89)" />
        <circle v-for="dot in xiangqiDots" :key="`xd-${dot.x}-${dot.y}`" class="geo-dot-ink" :cx="dot.x" :cy="dot.y" r="2.4" />
      </template>

      <!-- 围棋：星轨同心圆与黑白棋子 -->
      <template v-else-if="variant === 'go'">
        <circle class="geo-line-ink" cx="400" cy="260" r="228" />
        <circle class="geo-line-primary" cx="400" cy="260" r="176" />
        <circle class="geo-line-ink" cx="400" cy="260" r="128" />
        <circle class="geo-line-accent" cx="400" cy="260" r="84" />
        <circle class="geo-accent" cx="400" cy="260" r="40" />
        <circle v-for="(stone, index) in goStones" :key="`gs-${index}`" :class="stone.dark ? 'geo-stone-black' : 'geo-stone-white'" :cx="stone.x" :cy="stone.y" :r="stone.r" />
        <path class="geo-dash-ink" d="M 110 420 L 400 260 L 690 420 M 400 260 L 400 40" />
        <circle class="geo-dot-accent" cx="400" cy="260" r="6" />
        <circle class="geo-dot-ink" cx="110" cy="420" r="5" />
        <circle class="geo-dot-ink" cx="690" cy="420" r="5" />
        <circle class="geo-dot-ink" cx="400" cy="40" r="5" />
      </template>

      <!-- 中国跳棋：十二点星盘与六枚弹珠方位 -->
      <template v-else-if="variant === 'checkers'">
        <polygon class="geo-line-accent" :points="checkersStarOuter" />
        <polygon class="geo-line-primary" :points="checkersStarInner" />
        <circle class="geo-line-ink" cx="400" cy="260" r="46" />
        <circle class="geo-accent" cx="400" cy="260" r="18" />
        <path class="geo-dash-ink" d="M 120 260 H 250 M 550 260 H 680 M 400 30 V 110 M 400 410 V 490" />
        <g v-for="(marble, index) in checkersMarbles" :key="`cm-${index}`">
          <circle :class="marble.alt ? 'geo-line-success' : 'geo-line-primary'" :cx="marble.x" :cy="marble.y" r="15" />
          <circle :class="marble.alt ? 'geo-dot-success' : 'geo-dot-primary'" :cx="marble.x" :cy="marble.y" r="6" />
        </g>
        <rect class="geo-warning" x="674" y="72" width="38" height="38" rx="9" transform="rotate(45 693 91)" />
        <rect class="geo-line-ink" x="88" y="392" width="60" height="60" rx="14" transform="rotate(45 118 422)" />
      </template>

      <!-- 国际跳棋：菱形棋盘切片与王冠折线 -->
      <template v-else-if="variant === 'draughts'">
        <rect v-for="(square, index) in draughtsSquares" :key="`ds-${index}`" :class="index % 2 === 0 ? 'geo-primary' : 'geo-warning'" :x="square.x" :y="square.y" width="46" height="46" rx="10" :transform="`rotate(45 ${square.x + 23} ${square.y + 23})`" />
        <path class="geo-line-accent" d="M 250 150 L 300 320 L 400 230 L 500 320 L 550 150" />
        <path class="geo-line-ink" d="M 268 180 H 532" />
        <circle class="geo-line-primary" cx="640" cy="112" r="70" />
        <circle class="geo-line-ink" cx="640" cy="112" r="40" />
        <circle class="geo-accent" cx="640" cy="112" r="18" />
        <circle class="geo-line-success" cx="150" cy="404" r="58" />
        <circle class="geo-ink" cx="150" cy="404" r="24" />
      </template>

      <!-- 飞行棋：罗盘刻度与交叉航线 -->
      <template v-else-if="variant === 'aeroplane'">
        <circle class="geo-line-primary" cx="400" cy="260" r="178" />
        <circle class="geo-line-ink" cx="400" cy="260" r="140" />
        <circle class="geo-line-warning" cx="400" cy="260" r="100" />
        <path v-for="(tick, index) in compassTicks" :key="`tick-${index}`" class="geo-line-ink" :d="`M${tick.x1} ${tick.y1}L${tick.x2} ${tick.y2}`" />
        <circle class="geo-accent" cx="400" cy="260" r="26" />
        <path class="geo-dash-primary" d="M 90 400 C 220 160 580 160 710 400" />
        <path class="geo-dash-ink" d="M 120 130 C 300 360 520 360 690 120" />
        <path class="geo-line-primary" d="M 400 260 L 610 110 L 640 138 Z" />
        <path class="geo-warning" d="M 112 420 L 146 392 L 134 436 Z" />
        <circle class="geo-dot-accent" cx="610" cy="110" r="6" />
        <circle class="geo-dot-warning" cx="112" cy="420" r="6" />
        <circle class="geo-dot-ink" cx="118" cy="128" r="5" />
        <circle class="geo-dot-ink" cx="686" cy="402" r="5" />
        <rect class="geo-success" x="662" y="410" width="46" height="46" rx="10" transform="rotate(45 685 433)" />
      </template>

      <!-- 斗地主：扇形牌背轮廓与几何花色 -->
      <template v-else-if="variant === 'doudizhu'">
        <circle class="geo-line-primary" cx="400" cy="260" r="210" />
        <circle class="geo-line-ink" cx="400" cy="260" r="150" />
        <rect v-for="(card, index) in fanCards" :key="`fan-${index}`" class="geo-line-ink" x="338" y="316" width="124" height="170" rx="14" :transform="`rotate(${card.angle} 400 486)`" />
        <rect class="geo-danger" x="604" y="96" width="76" height="76" rx="16" transform="rotate(45 642 134)" />
        <circle class="geo-line-danger" cx="176" cy="150" r="58" />
        <circle class="geo-danger" cx="176" cy="150" r="26" />
        <path class="geo-line-ink" d="M 104 414 L 150 334 L 196 414 Z" />
        <rect class="geo-line-ink" x="656" y="352" width="58" height="58" rx="14" transform="rotate(14 685 381)" />
        <circle v-for="dot in doudizhuDots" :key="`dd-${dot.x}-${dot.y}`" class="geo-dot-ink" :cx="dot.x" :cy="dot.y" r="2.4" />
      </template>

      <!-- 大富翁：抽象街区色块与环形干道 -->
      <template v-else-if="variant === 'monopoly'">
        <circle class="geo-line-warning" cx="130" cy="120" r="96" />
        <circle class="geo-line-primary" cx="130" cy="120" r="62" />
        <circle class="geo-warning" cx="130" cy="120" r="26" />
        <path class="geo-dash-primary" d="M 60 430 C 200 300 420 360 520 250 S 700 100 770 140" />
        <rect v-for="(block, index) in cityBlocks" :key="`block-${index}`" :class="block.tone" :x="block.x" :y="block.y" :width="block.w" :height="block.h" :rx="block.r" />
        <circle class="geo-line-ink" cx="668" cy="390" r="58" />
        <circle class="geo-accent" cx="668" cy="390" r="24" />
        <circle v-for="dot in monopolyDots" :key="`md-${dot.x}-${dot.y}`" class="geo-dot-ink" :cx="dot.x" :cy="dot.y" r="2.4" />
      </template>

      <!-- 狼人杀：月牙、四角星与山形剪影 -->
      <template v-else-if="variant === 'werewolf'">
        <defs>
          <mask :id="moonMask">
            <rect x="0" y="0" width="800" height="520" fill="#fff" />
            <circle cx="642" cy="128" r="56" fill="#000" />
          </mask>
        </defs>
        <circle class="geo-line-ink" cx="604" cy="146" r="128" />
        <circle class="geo-line-primary" cx="604" cy="146" r="88" />
        <circle class="geo-warning" cx="604" cy="146" r="62" :mask="`url(#${moonMask})`" />
        <g v-for="(star, index) in werewolfStars" :key="`star-${index}`" :transform="`translate(${star.x} ${star.y}) rotate(45)`">
          <rect :class="star.alt ? 'geo-dot-accent' : 'geo-dot-ink'" :x="-star.s" :y="-star.s / 2" :width="star.s * 2" :height="star.s" :rx="star.s / 3" />
          <rect :class="star.alt ? 'geo-dot-accent' : 'geo-dot-ink'" :x="-star.s / 2" :y="-star.s" :width="star.s" :height="star.s * 2" :rx="star.s / 3" />
        </g>
        <path class="geo-primary" d="M 20 520 L 140 350 L 240 460 L 360 300 L 470 440 L 590 330 L 700 450 L 780 380 V 520 Z" />
        <path class="geo-line-ink" d="M 20 520 L 140 350 L 240 460 L 360 300 L 470 440 L 590 330 L 700 450 L 780 380" />
        <circle class="geo-line-accent" cx="140" cy="140" r="62" />
        <circle class="geo-line-ink" cx="140" cy="140" r="34" />
        <path class="geo-dash-ink" d="M 90 250 C 220 200 300 320 450 260 S 690 220 760 280" />
      </template>

      <!-- 文字冒险：太阳、远山、水波与罗盘 -->
      <template v-else-if="variant === 'adventure'">
        <circle class="geo-line-warning" cx="620" cy="130" r="104" />
        <circle class="geo-line-primary" cx="620" cy="130" r="72" />
        <circle class="geo-warning" cx="620" cy="130" r="34" />
        <path class="geo-dash-primary" d="M 86 340 C 180 280 250 320 320 262 S 470 220 520 168" />
        <path class="geo-primary" d="M 40 450 L 190 262 L 300 388 L 420 226 L 560 406 L 670 306 L 770 450 Z" />
        <path class="geo-success" d="M 170 450 L 300 330 L 420 450 Z" opacity=".6" />
        <path class="geo-line-ink" d="M 40 450 L 190 262 L 300 388 L 420 226 L 560 406 L 670 306 L 770 450" />
        <path class="geo-line-ink" d="M 92 478 q 28 -12 56 0 t 56 0 M 480 486 q 28 -12 56 0 t 56 0" />
        <circle class="geo-line-accent" cx="152" cy="150" r="44" />
        <path class="geo-line-accent" d="M 152 86 L 166 136 L 216 150 L 166 164 L 152 214 L 138 164 L 88 150 L 138 136 Z" />
        <circle class="geo-dot-accent" cx="152" cy="150" r="6" />
        <circle class="geo-dot-ink" cx="86" cy="340" r="5" />
        <circle class="geo-dot-ink" cx="320" cy="262" r="5" />
        <circle class="geo-dot-ink" cx="520" cy="168" r="5" />
      </template>

      <!-- 历史回放：时间弧线、节点与回溯箭头 -->
      <template v-else-if="variant === 'history'">
        <circle class="geo-line-primary" cx="606" cy="264" r="150" />
        <circle class="geo-line-ink" cx="606" cy="264" r="108" />
        <circle class="geo-line-accent" cx="606" cy="264" r="64" />
        <circle class="geo-accent" cx="606" cy="264" r="26" />
        <path class="geo-dash-ink" d="M 96 390 C 220 320 300 200 430 150" />
        <g v-for="(node, index) in historyNodes" :key="`node-${index}`">
          <circle :class="node.alt ? 'geo-line-accent' : 'geo-line-primary'" :cx="node.x" :cy="node.y" r="15" />
          <circle :class="node.alt ? 'geo-dot-accent' : 'geo-dot-primary'" :cx="node.x" :cy="node.y" r="5" />
        </g>
        <path class="geo-line-ink" d="M 150 120 L 86 166 L 150 212" />
        <path class="geo-line-ink" d="M 196 120 L 132 166 L 196 212" />
        <rect class="geo-warning" x="690" y="80" width="46" height="46" rx="10" transform="rotate(45 713 103)" />
        <path class="geo-success" d="M 84 430 L 118 374 L 152 430 Z" />
      </template>
    </svg>
  </div>
</template>

<style scoped>
.ql-geo-scape {
  --geo-a: var(--bt-accent, var(--ql-primary));
  --geo-b: var(--ql-primary);
  --geo-c: var(--ql-success);
  --geo-d: var(--ql-warning);
  --geo-e: var(--ql-danger);
  --geo-ink: var(--bt-line, var(--ql-text-secondary));
}
.ql-geo-svg { display: block; width: 100%; height: 100%; }

/* 填充类：低透明度语义色，叠在盘面或横幅底色上保持克制。 */
.geo-primary { fill: color-mix(in srgb, var(--geo-b) 18%, transparent); }
.geo-accent { fill: color-mix(in srgb, var(--geo-a) 24%, transparent); }
.geo-success { fill: color-mix(in srgb, var(--geo-c) 20%, transparent); }
.geo-warning { fill: color-mix(in srgb, var(--geo-d) 22%, transparent); }
.geo-danger { fill: color-mix(in srgb, var(--geo-e) 18%, transparent); }
.geo-ink { fill: color-mix(in srgb, var(--geo-ink) 14%, transparent); }
.geo-paper { fill: color-mix(in srgb, var(--ql-bg) 72%, transparent); }
.geo-stone-black { fill: color-mix(in srgb, var(--ql-text) 26%, transparent); }
.geo-stone-white { fill: color-mix(in srgb, var(--bt-white, var(--ql-bg)) 86%, var(--geo-ink)); stroke: color-mix(in srgb, var(--geo-ink) 34%, transparent); stroke-width: 1.5; }

/* 描边与轨迹类 */
.geo-line-primary { fill: none; stroke: color-mix(in srgb, var(--geo-b) 36%, transparent); stroke-width: 1.6; }
.geo-line-accent { fill: none; stroke: color-mix(in srgb, var(--geo-a) 42%, transparent); stroke-width: 1.6; }
.geo-line-success { fill: none; stroke: color-mix(in srgb, var(--geo-c) 38%, transparent); stroke-width: 1.6; }
.geo-line-warning { fill: none; stroke: color-mix(in srgb, var(--geo-d) 40%, transparent); stroke-width: 1.6; }
.geo-line-danger { fill: none; stroke: color-mix(in srgb, var(--geo-e) 36%, transparent); stroke-width: 1.6; }
.geo-line-ink { fill: none; stroke: color-mix(in srgb, var(--geo-ink) 24%, transparent); stroke-width: 1.2; }
.geo-dash-primary { fill: none; stroke: color-mix(in srgb, var(--geo-b) 42%, transparent); stroke-width: 1.8; stroke-dasharray: 7 9; stroke-linecap: round; }
.geo-dash-ink { fill: none; stroke: color-mix(in srgb, var(--geo-ink) 30%, transparent); stroke-width: 1.4; stroke-dasharray: 5 7; stroke-linecap: round; }

/* 点状类 */
.geo-dot-primary { fill: color-mix(in srgb, var(--geo-b) 38%, transparent); }
.geo-dot-accent { fill: color-mix(in srgb, var(--geo-a) 46%, transparent); }
.geo-dot-warning { fill: color-mix(in srgb, var(--geo-d) 46%, transparent); }
.geo-dot-success { fill: color-mix(in srgb, var(--geo-c) 40%, transparent); }
.geo-dot-ink { fill: color-mix(in srgb, var(--geo-ink) 30%, transparent); }
</style>
