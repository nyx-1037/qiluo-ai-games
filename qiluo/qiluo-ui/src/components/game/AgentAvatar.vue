<script setup lang="ts">
withDefaults(defineProps<{ variant?: string; size?: number }>(), { variant: 'orbit', size: 48 })
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 64 64" fill="none" aria-hidden="true" class="ql-avatar" :class="`ql-avatar--${variant}`">
    <rect x="1" y="1" width="62" height="62" rx="8" fill="var(--ql-game-soft)" stroke="var(--ql-border)" />
    <path d="M32 12V18M28 11H36" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    <path d="M15 30H11V39H15M49 30H53V39H49" stroke="var(--ql-primary)" stroke-width="2" />
    <rect x="16" y="20" width="32" height="28" rx="8" fill="var(--ql-bg)" stroke="var(--ql-primary)" stroke-width="2" />
    <path v-if="variant === 'spark'" d="M23 30L27 33L23 36M41 30L37 33L41 36" stroke="var(--ql-primary)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
    <g v-else><rect x="23" y="29" width="5" height="7" rx="2.5" fill="var(--ql-primary)" /><rect x="36" y="29" width="5" height="7" rx="2.5" fill="var(--ql-primary)" /></g>
    <path :d="variant === 'calm' ? 'M27 41H37' : 'M27 40Q32 45 37 40'" stroke="var(--ql-primary)" stroke-width="2" stroke-linecap="round" />
    <path d="M21 53H43" stroke="var(--ql-border)" stroke-width="2" stroke-linecap="round" />
  </svg>
</template>
