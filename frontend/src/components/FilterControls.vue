<script setup lang="ts">
import { computed } from 'vue'
import type { Filters } from '../api.ts'
import { shiftMonth, type FilterErrors } from '../filters.ts'

defineProps<{ monthly: boolean; errors: FilterErrors }>()
const filters = defineModel<Filters>({ required: true })
const month = defineModel<string>('month', { required: true })
const previous = computed(() => shiftMonth(month.value, -1))
const next = computed(() => shiftMonth(month.value, 1))
</script>

<template>
  <section class="filters" aria-label="Buchungsfilter">
    <div class="filter-field filter-search">
      <label for="search">Gegenpartei oder Verwendungszweck</label>
      <input id="search" v-model="filters.q" type="search" placeholder="z. B. Wochenmarkt" autocomplete="off">
    </div>
    <div class="filter-field filter-account">
      <label for="account">Konto (eigene IBAN)</label>
      <input
        id="account"
        v-model="filters.accountIban"
        type="text"
        placeholder="Alle Konten"
        autocomplete="off"
        autocapitalize="characters"
        spellcheck="false"
        :aria-invalid="errors.accountIban ? true : undefined"
        :aria-describedby="errors.accountIban ? 'account-error' : undefined"
      >
    </div>
    <div v-if="monthly" class="filter-field">
      <label for="month">Monat <span class="format-hint">(JJJJ-MM)</span></label>
      <div class="month-controls">
        <button
          class="button" type="button" aria-label="Vorheriger Monat" :aria-disabled="previous === null"
          @click="previous && (month = previous)"
        >‹</button>
        <input
          id="month"
          v-model.trim="month"
          type="text"
          placeholder="JJJJ-MM"
          autocomplete="off"
          :aria-invalid="errors.month ? true : undefined"
          :aria-describedby="errors.month ? 'month-error' : undefined"
        >
        <button
          class="button" type="button" aria-label="Nächster Monat" :aria-disabled="next === null"
          @click="next && (month = next)"
        >›</button>
      </div>
    </div>
    <fieldset v-else class="filter-dates">
      <legend class="sr-only">Buchungszeitraum</legend>
      <div class="filter-field">
        <label for="from">Gebucht von <span class="format-hint">(JJJJ-MM-TT)</span></label>
        <input
          id="from"
          v-model.trim="filters.from"
          type="text"
          placeholder="JJJJ-MM-TT"
          autocomplete="off"
          :aria-invalid="errors.from ? true : undefined"
          :aria-describedby="errors.from ? 'from-error' : undefined"
        >
      </div>
      <div class="filter-field">
        <label for="to">Gebucht bis <span class="format-hint">(JJJJ-MM-TT)</span></label>
        <input
          id="to"
          v-model.trim="filters.to"
          type="text"
          placeholder="JJJJ-MM-TT"
          autocomplete="off"
          :aria-invalid="errors.to ? true : undefined"
          :aria-describedby="errors.to ? 'to-error' : undefined"
        >
      </div>
    </fieldset>
    <div class="filter-options">
      <label><input v-model="filters.allowTypos" type="checkbox"> Tippfehler zulassen</label>
      <label><input v-model="filters.uncategorizedOnly" type="checkbox"> Nur ohne Kategorie</label>
    </div>
    <div v-if="Object.keys(errors).length" class="filter-errors" aria-live="polite">
      <p v-for="(message, field) in errors" :id="`${field === 'accountIban' ? 'account' : field}-error`" :key="field">
        {{ message }}
      </p>
    </div>
  </section>
</template>
