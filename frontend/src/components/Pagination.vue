<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ page: number; size: number; total: number; loading: boolean; label: string }>()
const emit = defineEmits<{ pageChange: [page: number] }>()
const pages = computed(() => Math.max(1, Math.ceil(props.total / props.size)))
const canGoBack = computed(() => !props.loading && props.page > 0)
const canGoForward = computed(() => !props.loading && props.page + 1 < pages.value)
</script>

<template>
  <nav v-if="pages > 1 || page > 0" class="pagination" :aria-label="label">
    <button
      class="button"
      type="button"
      :aria-disabled="!canGoBack"
      @click="canGoBack && emit('pageChange', page - 1)"
    >← Zurück</button>
    <span aria-live="polite">Seite {{ page + 1 }} von {{ pages }}</span>
    <button
      class="button"
      type="button"
      :aria-disabled="!canGoForward"
      @click="canGoForward && emit('pageChange', page + 1)"
    >Weiter →</button>
  </nav>
</template>
