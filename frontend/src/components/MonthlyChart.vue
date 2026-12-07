<script setup lang="ts">
import { computed, ref } from 'vue'
import type { Group } from '../api.ts'
import { formatMonth } from '../filters.ts'
import { formatAmount } from '../money.ts'
import { monthBreakdown } from '../month.ts'

const props = defineProps<{
  month: string
  items: Group[]
  expenses: string
  hidden: ReadonlySet<string | null>
  categoryName: (key: string | null) => string
}>()
const emit = defineEmits<{ toggle: [key: string | null] }>()
const breakdown = computed(() => monthBreakdown(props.items, props.expenses, props.hidden))
const pointerPercent = ref<number | null>(null)
const hovered = computed(() => {
  const position = pointerPercent.value
  if (position === null) return
  return breakdown.value.rows.find(row => row.endPercent !== null && position < row.endPercent)
})

function locateSegment(event: PointerEvent) {
  const bounds = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const x = event.clientX - bounds.left - bounds.width / 2
  const y = event.clientY - bounds.top - bounds.height / 2
  // CSS conic gradients start at twelve o’clock and advance clockwise.
  pointerPercent.value = (Math.atan2(x, -y) / (2 * Math.PI) * 100 + 100) % 100
}

function formatShare(share: string | null) {
  return share === null ? '–' : share.replace('.', ',') + '\u00a0%'
}
</script>

<template>
  <section aria-labelledby="month-heading">
    <div class="section-header"><h2 id="month-heading">Ausgaben im {{ formatMonth(month) }}</h2></div>
    <dl class="month-metrics">
      <div><dt>Ausgaben im Monat</dt><dd>{{ formatAmount(breakdown.total, false) }}</dd></div>
      <div class="positive" aria-live="polite">
        <dt>Im Diagramm</dt><dd>{{ formatAmount(breakdown.visibleAmount, false) }}</dd>
      </div>
    </dl>

    <p v-if="!breakdown.rows.length" class="status">Keine Ausgaben für diese Auswahl.</p>
    <div v-else class="month-breakdown">
      <div class="pie-panel">
        <div
          v-if="breakdown.background"
          class="pie"
          role="img"
          aria-label="Tortendiagramm der sichtbaren Ausgaben nach Kategorie"
          :style="{ background: breakdown.background }"
          @pointerenter="locateSegment"
          @pointermove="locateSegment"
          @pointerleave="pointerPercent = null"
          @pointercancel="pointerPercent = null"
        >
          <span
            v-if="hovered && pointerPercent !== null"
            class="pie-tooltip"
            :class="{ 'near-top': pointerPercent >= 25 && pointerPercent < 75 }"
            aria-hidden="true"
          >
            <strong>{{ categoryName(hovered.key) }}</strong>
            {{ formatAmount(hovered.amount, false) }} · {{ formatShare(hovered.share) }}
          </span>
        </div>
        <p v-else class="status" role="status">Alle Kategorien ausgeblendet.</p>
      </div>
      <fieldset class="month-legend">
        <legend class="sr-only">Sichtbare Kategorien</legend>
        <label v-for="row in breakdown.rows" :key="row.key ?? ''">
          <input type="checkbox" :checked="row.visible" @change="emit('toggle', row.key)">
          <span class="category-dot" aria-hidden="true" :style="{ background: row.color }"></span>
          <span>{{ categoryName(row.key) }}</span>
          <strong>{{ formatAmount(row.amount, false) }}</strong>
          <small :aria-label="row.share === null ? 'Ausgeblendet' : undefined">
            {{ formatShare(row.share) }}
          </small>
        </label>
      </fieldset>
    </div>
  </section>
</template>
