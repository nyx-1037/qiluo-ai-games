<script setup lang="ts">
import ChibiAvatar from './chibi/ChibiAvatar.vue'
withDefaults(defineProps<{ variant?: string; size?: number }>(), { variant: 'orbit', size: 48 })
</script>

<template>
  <!-- 统一入口：席位头像全部使用 Q 版绘制，未知 variant 由主题表兜底。 -->
  <chibi-avatar :variant="variant" :size="size" />
</template>
