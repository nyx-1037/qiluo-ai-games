<script setup lang="ts">
// 必须在 n-message-provider / n-dialog-provider 后代组件中调用（inject 依赖 provider 上下文），
// 本组件空模板、无渲染输出，仅负责把全局 API 挂到 window 上供拦截器 / 路由守卫等非组件上下文使用
import { useDialog, useMessage } from 'naive-ui'

window.$message = useMessage()
window.$dialog = useDialog()
</script>

<template>
  <!-- 空渲染占位 -->
</template>
