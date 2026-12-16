<script setup lang="ts">
import type { GameCatalog } from '@/types/game'
import './GameRulesCard.scss'
defineProps<{ catalog: GameCatalog }>()
</script>

<template>
  <div class="ql-rules-card">
    <span class="ql-rules-eyebrow">游戏规则</span>
    <h2>{{ catalog.name }}</h2>
    <p class="ql-rules-lede">{{ catalog.description }}</p>
    <dl class="ql-rules-meta">
      <div><dt>人数</dt><dd>{{ catalog.players }}</dd></div>
      <div><dt>时长</dt><dd>{{ catalog.duration }}</dd></div>
    </dl>
    <ol>
      <li v-for="(rule, index) in catalog.rules" :key="rule">
        <span class="mono">{{ String(index + 1).padStart(2, '0') }}</span>
        <p>{{ rule }}</p>
      </li>
    </ol>
    <p class="ql-rules-version">规则版本 · {{ catalog.ruleVersion }}</p>
    <p class="ql-rules-note">无模型也能开局；没有可用模型、请求失败或额度不足时，本地策略会自动接管。</p>
  </div>
</template>
