<script setup lang="ts">
// 页面内刷新中转：挂载后立即 replace 回 query.to 指向的原地址，触发组件重建
const route = useRoute()
const router = useRouter()

onMounted(() => {
  const to = String(route.query.to || '/')
  router.replace(to)
})
</script>

<template>
  <div />
</template>
