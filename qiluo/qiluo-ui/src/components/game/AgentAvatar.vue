<script setup lang="ts">
withDefaults(defineProps<{ variant?: string; size?: number }>(), { variant: 'orbit', size: 48 })
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 64 64" fill="none" aria-hidden="true" class="ql-avatar" :class="`ql-avatar--${variant}`">
    <rect x="1" y="1" width="62" height="62" rx="8" fill="var(--ql-game-soft)" stroke="var(--ql-border)" />
    <path d="M32 12V18M28 11H36" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    <path d="M15 30H11V39H15M49 30H53V39H49" stroke="var(--ql-primary)" stroke-width="2" />
    <rect x="16" y="20" width="32" height="28" rx="8" fill="var(--ql-bg)" stroke="var(--ql-primary)" stroke-width="2" />
    <g v-if="variant === 'spark'">
      <path d="M23 30L27 33L23 36M41 30L37 33L41 36" stroke="var(--ql-primary)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
      <path d="M27 40Q32 45 37 40" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    </g>
    <g v-else-if="variant === 'calm'">
      <rect x="23" y="31" width="5" height="2" rx="1" fill="var(--ql-primary)" /><rect x="36" y="31" width="5" height="2" rx="1" fill="var(--ql-primary)" />
      <path d="M27 41H37" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    </g>
    <g v-else-if="variant === 'stone'">
      <path d="M21 26L28 27M43 26L36 27" stroke="var(--ql-primary)" stroke-width="1.6" stroke-linecap="round" />
      <rect x="22" y="29" width="6" height="6" rx="1" fill="var(--ql-primary)" /><rect x="36" y="29" width="6" height="6" rx="1" fill="var(--ql-primary)" />
      <path d="M27 41H37" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    </g>
    <g v-else-if="variant === 'dew'">
      <path d="M22 31Q25 35 28 31M36 31Q39 35 42 31" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
      <path d="M28 41Q32 44 36 41" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
      <circle cx="21" cy="39" r="2" fill="var(--ql-primary)" opacity=".35" /><circle cx="43" cy="39" r="2" fill="var(--ql-primary)" opacity=".35" />
    </g>
    <g v-else-if="variant === 'ember'">
      <path d="M21 27L28 29M43 27L36 29" stroke="var(--ql-primary)" stroke-width="1.6" stroke-linecap="round" />
      <path d="M22 30L28 33M42 30L36 33" stroke="var(--ql-primary)" stroke-width="2.5" stroke-linecap="round" />
      <path d="M27 40Q32 47 37 40Z" fill="var(--ql-primary)" />
    </g>
    <g v-else-if="variant === 'tide'">
      <path d="M22 32Q25 29 28 32M36 32Q39 29 42 32" stroke="var(--ql-primary)" stroke-width="2.2" stroke-linecap="round" />
      <path d="M27 41Q29.5 38 32 41T37 41" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    </g>
    <g v-else-if="variant === 'nova'">
      <path d="M25 29L28 32L25 35L22 32ZM39 29L42 32L39 35L36 32Z" fill="var(--ql-primary)" />
      <path d="M27 40Q32 46 37 40" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    </g>
    <g v-else-if="variant === 'bloom'">
      <circle cx="25" cy="32" r="2.5" fill="var(--ql-primary)" /><circle cx="39" cy="32" r="2.5" fill="var(--ql-primary)" />
      <circle cx="32" cy="41" r="2.5" fill="none" stroke="var(--ql-primary)" stroke-width="1.8" />
    </g>
    <g v-else-if="variant === 'frost'">
      <path d="M22 32H28M36 32H42" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
      <path d="M28 41H36" stroke="var(--ql-primary)" stroke-width="1.6" stroke-linecap="round" />
    </g>
    <g v-else>
      <rect x="23" y="29" width="5" height="7" rx="2.5" fill="var(--ql-primary)" /><rect x="36" y="29" width="5" height="7" rx="2.5" fill="var(--ql-primary)" />
      <path d="M27 40Q32 45 37 40" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    </g>
    <path d="M21 53H43" stroke="var(--ql-border)" stroke-width="2" stroke-linecap="round" />
  </svg>
</template>
