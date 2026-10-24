<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()
</script>

<template>
  <div class="not-found">
    <n-result status="404" title="404" description="页面不存在或已被移除">
      <template #footer>
        <n-button type="primary" @click="router.replace('/')">返回首页</n-button>
      </template>
    </n-result>
  </div>
</template>

<style lang="scss" scoped>
.not-found {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}
</style>
