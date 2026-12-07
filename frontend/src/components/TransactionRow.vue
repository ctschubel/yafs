<script setup lang="ts">
import { computed, ref } from 'vue'
import { getBooking, type Booking } from '../api.ts'
import { formatDate } from '../filters.ts'
import { formatMoney, isPositive } from '../money.ts'
import { useRequest, type Request } from '../useRequest.ts'
import LoadResult from './LoadResult.vue'

const props = defineProps<{ booking: Booking; categoryName: (key: string) => string }>()
const expanded = ref(false)
const request = computed<Request<Booking> | null>(() => {
  const booking = props.booking
  return expanded.value ? signal => getBooking(booking, signal) : null
})
const { data: detail, loading, error, retry } = useRequest(request)

function updateExpanded(event: Event) {
  expanded.value = (event.currentTarget as HTMLDetailsElement).open
}
</script>

<template>
  <details class="booking" @toggle="updateExpanded">
    <summary class="ledger-row">
      <time class="booking-date" :datetime="booking.bookingDate">{{ formatDate(booking.bookingDate) }}</time>
      <span class="booking-name">
        <strong>{{ booking.counterpartyName || booking.merchantNormalized || 'Ohne Gegenpartei' }}</strong>
        <small v-if="booking.purpose">{{ booking.purpose }}</small>
      </span>
      <span class="category-tag" :title="booking.category">{{ categoryName(booking.category) }}</span>
      <span class="booking-owner"><strong>{{ booking.userId }}</strong><small>{{ booking.accountIban }}</small></span>
      <strong class="amount" :class="{ positive: isPositive(booking.amount) }">{{ formatMoney(booking.amount) }}</strong>
    </summary>
    <div v-if="expanded" class="booking-detail">
      <LoadResult :loading="loading" :error="error" loading-text="Buchungsdetails werden geladen …" @retry="retry">
        <dl v-if="detail">
          <div><dt>Benutzer</dt><dd>{{ detail.userId }}</dd></div>
          <div><dt>Eigene IBAN</dt><dd>{{ detail.accountIban }}</dd></div>
          <div><dt>Buchungstag</dt><dd>{{ formatDate(detail.bookingDate) }}</dd></div>
          <div><dt>Betrag</dt><dd>{{ formatMoney(detail.amount) }}</dd></div>
          <div><dt>Ursprüngliche Gegenpartei</dt><dd>{{ detail.counterpartyName || 'Ohne Gegenpartei' }}</dd></div>
          <div><dt>Normalisierte Gegenpartei</dt><dd>{{ detail.merchantNormalized || 'Ohne Gegenpartei' }}</dd></div>
          <div><dt>Kategorie</dt><dd>{{ categoryName(detail.category) }}</dd></div>
          <div class="full-detail"><dt>Verwendungszweck</dt><dd>{{ detail.purpose || 'Ohne Verwendungszweck' }}</dd></div>
        </dl>
      </LoadResult>
    </div>
  </details>
</template>
