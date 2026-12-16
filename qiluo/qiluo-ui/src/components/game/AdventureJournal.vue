<script setup lang="ts">
import type { AdventureMatch } from '@/types/adventure'
import ModelActivity from './ModelActivity.vue'
/** 只展示服务端已公开的行囊与地图，不推导未发现地点、谜底或关系。 */
defineProps<{ match: AdventureMatch; reducedMotion?: boolean; debug?: boolean; debugTarget?: HTMLElement | string }>()
</script>

<template>
  <aside class="adventure-journal" aria-label="冒险手记">
    <model-activity :job="match.job" :narrative="match.latestContent" :reduced-motion="reducedMotion" :debug="debug" :debug-target="debugTarget" />
    <section class="adventure-panel">
      <span class="adventure-kicker">TRAVELER / 旅人</span>
      <h2>{{ match.hero.name }}</h2>
      <p class="adventure-muted">{{ match.hero.role }}</p>
      <label class="adventure-meter">生命 <span>{{ match.hero.health }} / {{ match.hero.maxHealth }}</span>
        <meter :value="match.hero.health" :max="Math.max(1, match.hero.maxHealth)" min="0" aria-label="生命" />
      </label>
      <label class="adventure-meter">专注 <span>{{ match.hero.focus }} / {{ match.hero.maxFocus }}</span>
        <meter :value="match.hero.focus" :max="Math.max(1, match.hero.maxFocus)" min="0" aria-label="专注" />
      </label>
    </section>
    <section class="adventure-panel">
      <h2>随身行囊</h2>
      <p v-if="!match.inventory.length" class="adventure-empty">行囊暂空，发现的物品会记在这里。</p>
      <ul v-else class="adventure-list">
        <li v-for="item in match.inventory" :key="item.id">
          <svg class="adventure-item-icon" viewBox="0 0 40 40" aria-hidden="true"><path d="m5 14 15-8 15 8-15 9Z" /><path d="M5 14v15l15 8V23m15-9v15l-15 8" /><path d="m13 10 14 9v9" /></svg>
          <span>{{ item.name }}</span><strong>×{{ item.quantity }}</strong>
        </li>
      </ul>
    </section>
    <section class="adventure-panel">
      <h2>线索簿</h2>
      <p v-if="!match.clues.length" class="adventure-empty">尚未发现线索。未知的故事，留待你探索。</p>
      <ul v-else class="adventure-notes"><li v-for="clue in [...new Set(match.clues)]" :key="clue">{{ clue }}</li></ul>
    </section>
    <section class="adventure-panel">
      <h2>已发现地点</h2>
      <p v-if="!match.locations.some((place) => place.visited)" class="adventure-empty">未知，暂无已到访地点。</p>
      <ul class="adventure-list"><li v-for="place in match.locations.filter((item) => item.visited)" :key="place.id"><span>{{ place.name }}</span><small>已到访</small></li></ul>
      <p class="adventure-muted">未发现的地点保持未知。</p>
    </section>
    <section class="adventure-panel">
      <h2>旅途关系</h2>
      <p v-if="!match.relationships.length" class="adventure-empty">暂未结识同行者。</p>
      <ul v-else class="adventure-list"><li v-for="person in match.relationships" :key="person.id"><span>{{ person.name }}</span><small>信任 {{ person.trust }}</small></li></ul>
    </section>
  </aside>
</template>
