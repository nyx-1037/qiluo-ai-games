<script setup lang="ts">
import { NAlert, NButton, NEmpty, NSkeleton } from 'naive-ui'
defineProps<{ loading?: boolean; error?: string; empty?: boolean; emptyText?: string; success?: string }>()
defineEmits<{ retry: [] }>()
</script>

<template>
  <div v-if="error" class="ql-feedback" role="alert">
    <n-alert type="error" title="暂时无法完成操作"><p>{{ error }}</p><n-button :loading="loading" @click="$emit('retry')">重新加载</n-button></n-alert>
  </div>
  <n-alert v-if="success" class="ql-feedback" type="success" aria-live="polite">{{ success }}</n-alert>
  <div v-if="loading" class="ql-loading" role="status" aria-label="正在加载">
    <n-skeleton text :repeat="3" /><n-skeleton :height="180" :sharp="false" />
  </div>
  <n-empty v-else-if="empty && !error" class="ql-empty" :description="emptyText || '这里还没有记录'" />
  <!-- 空态下一步按钮（创建房间、清除筛选等）；不使用默认插槽时保持原样。 -->
  <slot v-if="empty && !error && !loading" />
</template>
