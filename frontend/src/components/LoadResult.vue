<script setup lang="ts">
defineProps<{ loading: boolean; error: string; loadingText: string }>()
defineEmits<{ retry: [] }>()
</script>

<template>
  <p v-if="loading" class="status" role="status">{{ loadingText }}</p>
  <div v-else-if="error" class="status error">
    <p role="alert">{{ error }}</p>
    <button class="button" type="button" @click="$emit('retry')">Erneut laden</button>
  </div>
  <slot v-else />
</template>
