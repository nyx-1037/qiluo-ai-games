<script setup lang="ts">
import type { GameType } from '@/types/game'
defineProps<{ type: GameType }>()
const marks = [32, 64, 96, 128, 160, 192, 224]
const artworkNames: Record<GameType, string> = { GOMOKU: '五子棋棋盘', DOUDIZHU: '扑克牌', AEROPLANE: '飞行棋', MONOPOLY: '海湾城市', XIANGQI: '中国象棋', GO: '围棋棋盘', CHECKERS: '跳棋棋盘', WEREWOLF: '狼人杀村庄' }
</script>

<template>
  <svg viewBox="0 0 360 220" fill="none" class="ql-artwork" role="img" :aria-label="`原创${artworkNames[type]}插画`">
    <rect width="360" height="220" fill="var(--ql-game-soft)" />
    <circle cx="292" cy="30" r="76" stroke="var(--ql-game-line)" />
    <circle cx="292" cy="30" r="96" stroke="var(--ql-game-line)" />
    <path d="M18 188H74M46 160V216M308 182H340M324 166V198" stroke="var(--ql-game-line)" />
    <g v-if="type === 'GOMOKU'" transform="translate(64 -14) rotate(-12 128 128)">
      <rect x="15" y="15" width="226" height="226" rx="8" fill="var(--ql-game-board)" stroke="var(--ql-game-line)" />
      <path v-for="n in marks" :key="n" :d="`M32 ${n}H224M${n} 32V224`" stroke="var(--ql-game-line)" />
      <circle v-for="point in [[96,96],[128,128],[160,160],[192,192]]" :key="point.join('-')" :cx="point[0]" :cy="point[1]" r="13" fill="var(--ql-game-black)" />
      <circle v-for="point in [[128,96],[160,128],[96,128]]" :key="point.join('-')" :cx="point[0]" :cy="point[1]" r="13" fill="var(--ql-game-white)" stroke="var(--ql-game-line)" />
      <rect x="188" y="188" width="8" height="8" rx="1" fill="var(--ql-primary)" />
      <circle cx="64" cy="64" r="3" fill="var(--ql-game-line)" />
    </g>
    <g v-else-if="type === 'DOUDIZHU'">
      <g transform="translate(72 42) rotate(-17 56 72)"><rect width="104" height="145" rx="8" fill="var(--ql-bg)" stroke="var(--ql-game-line)" /><rect x="9" y="9" width="86" height="127" rx="4" fill="var(--ql-game-soft)" stroke="var(--ql-primary)" /><path d="M20 23L84 122M20 57L67 128M37 18L84 89M20 122L84 23M20 89L67 18M37 128L84 57" stroke="var(--ql-primary)" opacity=".35" /></g>
      <g transform="translate(128 29)"><rect width="104" height="151" rx="8" fill="var(--ql-game-card)" stroke="var(--ql-game-line)" /><text x="12" y="30" font-size="24" font-family="Georgia,serif" fill="var(--ql-game-card-ink)">A</text><path d="M52 48C45 60 26 68 31 81C34 90 45 91 50 83L45 100H59L54 83C60 91 71 90 74 81C79 68 60 60 52 48Z" fill="var(--ql-game-card-ink)" /><text x="74" y="139" font-size="24" fill="var(--ql-game-card-ink)">A</text></g>
      <g transform="translate(197 51) rotate(17 52 72)"><rect width="104" height="145" rx="8" fill="var(--ql-game-card)" stroke="var(--ql-game-line)" /><text x="12" y="29" font-size="24" font-family="Georgia,serif" fill="var(--ql-game-red)">K</text><path d="M52 98L27 71C13 51 39 39 52 58C65 39 91 51 77 71Z" fill="var(--ql-game-red)" /><path d="M75 117L86 127L75 138L64 127Z" fill="var(--ql-game-red)" /></g>
    </g>
    <g v-else-if="type === 'XIANGQI'" transform="translate(60 18)">
      <rect x="14" y="8" width="216" height="184" rx="8" fill="var(--ql-game-warm)" stroke="var(--ql-game-line)" />
      <path v-for="n in 7" :key="n" :d="`M36 ${28 + n * 18}H210M${36 + n * 23} 28V100M${36 + n * 23} 118V172`" stroke="var(--ql-game-line)" />
      <path d="M105 28L151 64M151 28L105 64M105 136L151 172M151 136L105 172" stroke="var(--ql-game-line)" />
      <rect x="36" y="97" width="174" height="24" fill="var(--ql-game-warm)" /><text x="66" y="113" font-size="13" fill="var(--ql-text-secondary)" font-family="serif">楚 河</text><text x="155" y="113" font-size="13" fill="var(--ql-text-secondary)" font-family="serif">汉 界</text>
      <g v-for="(piece, index) in ['车', '马', '炮', '帅']" :key="piece" :transform="`translate(${55 + index * 46}, ${index === 2 ? 88 : 154})`">
        <ellipse cy="4" rx="20" ry="20" fill="var(--ql-game-line)" /><circle r="20" fill="var(--ql-bg)" stroke="var(--ql-game-line)" /><circle r="16" stroke="var(--ql-game-red)" /><text y="7" text-anchor="middle" font-family="serif" font-size="23" fill="var(--ql-game-red)">{{ piece }}</text>
      </g>
      <g transform="translate(128 40)"><ellipse cy="4" rx="20" ry="20" fill="var(--ql-game-line)" /><circle r="20" fill="var(--ql-bg)" stroke="var(--ql-game-line)" /><circle r="16" stroke="var(--ql-text)" /><text y="7" text-anchor="middle" font-family="serif" font-size="23" fill="var(--ql-text)">将</text></g>
    </g>
    <g v-else transform="translate(80 14)">
      <rect x="0" y="0" width="198" height="192" rx="8" fill="var(--ql-bg)" stroke="var(--ql-game-line)" />
      <path d="M48 36H160V154H38V76H120V114H80" stroke="var(--ql-game-line)" stroke-width="20" stroke-linejoin="round" />
      <path d="M48 36H160V154H38V76H120V114H80" stroke="var(--ql-bg)" stroke-width="16" stroke-dasharray="2 20" />
      <rect x="9" y="8" width="56" height="52" rx="8" fill="var(--ql-game-soft)" />
      <rect x="133" y="134" width="56" height="49" rx="8" fill="var(--ql-game-warm)" />
      <path d="M86 63L95 87L128 105L128 115L97 104L96 130L108 138V145L91 140L74 145V138L86 130L85 104L54 115V105L86 87Z" fill="var(--ql-primary)" stroke="var(--ql-bg)" stroke-width="3" />
      <circle cx="36" cy="33" r="11" fill="var(--ql-success)" /><path d="M31 33H41M36 28V38" stroke="var(--ql-bg)" stroke-width="2" />
      <g transform="translate(144 142) rotate(10 16 16)"><rect width="32" height="32" rx="6" fill="var(--ql-game-card)" stroke="var(--ql-game-line)" /><circle v-for="p in [[8,8],[24,8],[16,16],[8,24],[24,24]]" :key="p.join('-')" :cx="p[0]" :cy="p[1]" r="2" fill="var(--ql-game-card-ink)" /></g>
    </g>
  </svg>
</template>
