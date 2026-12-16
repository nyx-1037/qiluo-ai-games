<script setup lang="ts">
import type { GameType } from '@/types/game'
defineProps<{ type: GameType }>()
const marks = [32, 64, 96, 128, 160, 192, 224]
const artworkNames: Record<GameType, string> = { GOMOKU: '五子棋棋盘', DOUDIZHU: '扑克牌', AEROPLANE: '飞行棋', MONOPOLY: '海湾城市', XIANGQI: '中国象棋', WEREWOLF: '狼人杀村庄', CHECKERS: '跳棋棋盘', GO: '围棋棋盘' }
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
    <g v-else-if="type === 'WEREWOLF'">
      <g transform="translate(44 22)">
        <circle cx="212" cy="42" r="34" fill="var(--ql-game-warm)" />
        <circle cx="226" cy="34" r="34" fill="var(--ql-game-soft)" />
        <circle v-for="point in [[38,28],[70,18],[118,34],[168,18],[248,78],[272,46]]" :key="point.join('-')" :cx="point[0]" :cy="point[1]" r="1.6" fill="var(--ql-warning)" />
        <path d="M10 168L48 118L76 146L110 96L146 144L178 112L210 150L246 122L284 168Z" fill="var(--ql-game-line)" opacity=".32" />
        <path d="M8 170H286" stroke="var(--ql-game-line)" />
        <g transform="translate(26 62)"><rect width="104" height="42" rx="10" fill="var(--ql-bg)" stroke="var(--ql-game-line)" /><text x="12" y="26" font-size="11" fill="var(--ql-text-secondary)" font-family="serif">今晚谁在说谎？</text><path d="M20 42L28 52L36 42Z" fill="var(--ql-bg)" stroke="var(--ql-game-line)" /></g>
        <g transform="translate(126 100)"><rect width="92" height="38" rx="10" fill="var(--ql-game-warm)" stroke="var(--ql-warning)" /><text x="11" y="23" font-size="11" fill="var(--ql-text)" font-family="serif">我是好人</text></g>
        <g transform="translate(202 144)" fill="var(--ql-warning)"><circle cx="8" cy="8" r="2.6" /><circle cx="24" cy="8" r="2.6" /><path d="M3 2L9 0L13 4M19 2L25 0L29 4" stroke="var(--ql-game-line)" stroke-width="2" fill="none" /></g>
      </g>
    </g>
    <g v-else-if="type === 'CHECKERS'" transform="translate(48 14)">
      <path d="M128 12L150 50H190L168 86L190 122H150L128 160L106 122H66L88 86L66 50H106Z" fill="var(--ql-game-board)" stroke="var(--ql-game-line)" stroke-width="2" stroke-linejoin="round" />
      <g fill="var(--ql-primary)">
        <circle cx="128" cy="34" r="8" /><circle cx="112" cy="44" r="8" /><circle cx="144" cy="44" r="8" />
        <circle cx="96" cy="54" r="8" /><circle cx="128" cy="54" r="8" /><circle cx="160" cy="54" r="8" />
      </g>
      <g fill="var(--ql-success)">
        <circle cx="128" cy="138" r="8" /><circle cx="112" cy="128" r="8" /><circle cx="144" cy="128" r="8" />
        <circle cx="96" cy="118" r="8" /><circle cx="128" cy="118" r="8" /><circle cx="160" cy="118" r="8" />
      </g>
      <g fill="var(--ql-game-line)" opacity=".55">
        <circle cx="128" cy="74" r="4" /><circle cx="112" cy="84" r="4" /><circle cx="144" cy="84" r="4" />
        <circle cx="96" cy="94" r="4" /><circle cx="128" cy="94" r="4" /><circle cx="160" cy="94" r="4" />
      </g>
      <g transform="translate(212 122) rotate(8)">
        <rect width="78" height="78" rx="6" fill="var(--ql-game-card)" stroke="var(--ql-game-line)" />
        <path d="M0 19.5H78M0 39H78M0 58.5H78M19.5 0V78M39 0V78M58.5 0V78" stroke="var(--ql-game-line)" />
        <circle cx="19.5" cy="19.5" r="7" fill="var(--ql-game-card-ink)" />
        <circle cx="58.5" cy="19.5" r="7" fill="var(--ql-game-red)" />
      </g>
    </g>
    <g v-else-if="type === 'GO'" transform="translate(54 12)">
      <rect x="0" y="0" width="214" height="204" rx="8" fill="var(--ql-game-board)" stroke="var(--ql-game-line)" />
      <g stroke="var(--ql-game-line)" stroke-width=".8">
        <path v-for="n in 9" :key="n" :d="`M25 ${25 + (n - 1) * 20}H185M${25 + (n - 1) * 20} 25V185`" />
      </g>
      <g fill="var(--ql-game-line)">
        <circle cx="65" cy="65" r="2.4" /><circle cx="105" cy="65" r="2.4" /><circle cx="145" cy="65" r="2.4" />
        <circle cx="65" cy="105" r="2.4" /><circle cx="105" cy="105" r="2.4" /><circle cx="145" cy="105" r="2.4" />
        <circle cx="65" cy="145" r="2.4" /><circle cx="105" cy="145" r="2.4" /><circle cx="145" cy="145" r="2.4" />
      </g>
      <circle cx="85" cy="85" r="10" fill="var(--ql-game-black)" />
      <circle cx="105" cy="105" r="10" fill="var(--ql-game-white)" stroke="var(--ql-game-line)" />
      <circle cx="125" cy="85" r="10" fill="var(--ql-game-black)" />
      <circle cx="85" cy="125" r="10" fill="var(--ql-game-white)" stroke="var(--ql-game-line)" />
      <circle cx="145" cy="125" r="10" fill="var(--ql-game-black)" />
      <circle cx="105" cy="105" r="2.4" fill="var(--ql-primary)" />
      <g transform="translate(196 128) rotate(18)">
        <path d="M0 0H54L40 30H14Z" fill="var(--ql-game-warm)" stroke="var(--ql-game-line)" />
        <path d="M14 30L8 58M40 30L46 58" stroke="var(--ql-game-line)" />
      </g>
      <g transform="translate(196 18)">
        <path d="M0 14C0 4 10 0 18 0S36 4 36 14V24H0Z" fill="var(--ql-bg)" stroke="var(--ql-game-line)" />
        <path d="M36 8C46 8 46 22 36 22" fill="none" stroke="var(--ql-game-line)" />
      </g>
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
