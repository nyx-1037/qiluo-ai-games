<script setup lang="ts">
defineProps<{ seat: number }>()
</script>

<template>
  <span class="mn-piece" :data-seat="seat" aria-hidden="true" />
</template>
