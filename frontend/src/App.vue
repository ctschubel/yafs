<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, shallowRef, watch } from 'vue'
import {
  getBookings, getCategoryNames, getGroups, getMonthGroups,
  type BookingListOptions, type BookingPage, type Filters, type GroupBy, type GroupPage,
} from './api.ts'
import { currentMonth, monthBounds, normalizeFilters, validateFilters } from './filters.ts'
import { barWidth, formatMoney } from './money.ts'
import { useRequest, type Request } from './useRequest.ts'
import FilterControls from './components/FilterControls.vue'
import LoadResult from './components/LoadResult.vue'
import MonthlyChart from './components/MonthlyChart.vue'
import Pagination from './components/Pagination.vue'
import TransactionRow from './components/TransactionRow.vue'

const views = {
  umsaetze: 'Umsätze',
  auswertung: 'Auswertung',
  monate: 'Monate',
  verwaltung: 'Verwaltung',
}
type View = keyof typeof views
const groups = {
  category: 'Kategorie',
  counterparty: 'Gegenpartei',
  purpose: 'Verwendungszweck',
}
const missingGroup = {
  category: 'Ohne Kategorie',
  counterparty: 'Ohne Gegenpartei',
  purpose: 'Ohne Verwendungszweck',
}

function hashView(): View {
  const hash = window.location.hash.slice(1)
  return Object.hasOwn(views, hash) ? hash as View : 'umsaetze'
}

const view = ref<View>(hashView())
const heading = ref<HTMLHeadingElement | null>(null)
const page = ref(0)
const listOptions = ref<BookingListOptions>({ flow: 'all', sortBy: 'date', order: 'desc' })
const flows = { expenses: 'Ausgaben', all: 'Beides', income: 'Einnahmen' } as const
const sortLabels = {
  date: 'Tag', counterparty: 'Gegenpartei', purpose: 'Zweck', category: 'Kategorie-ID',
  user: 'Benutzer', account: 'Konto', amount: 'Betrag',
} as const
type SortField = BookingListOptions['sortBy']
const sortColumns: SortField[][] = [['date'], ['counterparty', 'purpose'], ['category'], ['user', 'account'], ['amount']]

function sortBookings(field: SortField) {
  const { sortBy, order } = listOptions.value
  listOptions.value = {
    ...listOptions.value, sortBy: field,
    order: sortBy === field ? (order === 'asc' ? 'desc' : 'asc') : (field === 'date' ? 'desc' : 'asc'),
  }
}

const groupBy = ref<GroupBy>('category')
const month = ref(currentMonth())
const hiddenCategories = reactive(new Set<string | null>())
const categoryNames = shallowRef(new Map<string, string>())
const filters = ref<Filters>({
  accountIban: '', from: '', to: '', q: '', allowTypos: true, uncategorizedOnly: false,
})
const count = new Intl.NumberFormat('de-DE')

function updateView() {
  const next = hashView()
  if (next === view.value) return
  view.value = next
  void nextTick(() => heading.value?.focus({ preventScroll: true }))
}

onMounted(() => window.addEventListener('hashchange', updateView))
onUnmounted(() => window.removeEventListener('hashchange', updateView))

const categoriesController = new AbortController()
let categoriesRequested = false
watch(view, selected => {
  if (selected === 'verwaltung' || categoriesRequested) return
  categoriesRequested = true
  void getCategoryNames(categoriesController.signal).then(names => {
    categoryNames.value = names
  }).catch(() => {
    // Category IDs are always available from Persistence.
  })
}, { immediate: true })
onUnmounted(() => categoriesController.abort())

function categoryName(key: string | null) {
  if (key === null || key === 'uncategorized') return 'Ohne Kategorie'
  return categoryNames.value.get(key) || key
}

function groupName(key: string | null) {
  const selected = groupBy.value
  return selected === 'category' ? categoryName(key) : key ?? missingGroup[selected]
}

function toggleCategory(key: string | null) {
  if (!hiddenCategories.delete(key)) hiddenCategories.add(key)
}

const normalized = computed(() => normalizeFilters(filters.value))
const filterErrors = computed(() => validateFilters(normalized.value, view.value === 'monate' ? month.value : null))
const validFilters = computed(() => Object.keys(filterErrors.value).length === 0)

watch([view, normalized, groupBy, listOptions, validFilters], () => { page.value = 0 })

const bookingRequest = computed<Request<BookingPage> | null>(() => {
  if (view.value !== 'umsaetze' || !validFilters.value) return null
  const currentFilters = normalized.value
  const currentPage = page.value
  const options = listOptions.value
  return signal => getBookings(currentFilters, currentPage, options, signal)
})
const groupRequest = computed<Request<GroupPage> | null>(() => {
  if (view.value !== 'auswertung' || !validFilters.value) return null
  const currentFilters = normalized.value
  const currentGroup = groupBy.value
  const currentPage = page.value
  return signal => getGroups(currentFilters, currentGroup, currentPage, signal)
})
const monthRequest = computed<Request<Awaited<ReturnType<typeof getMonthGroups>>> | null>(() => {
  if (view.value !== 'monate' || !validFilters.value) return null
  const boundaries = monthBounds(month.value)
  if (!boundaries) return null
  const currentFilters = { ...normalized.value, ...boundaries }
  return signal => getMonthGroups(currentFilters, signal)
})
const { data: bookings, loading: bookingsLoading, error: bookingsError, retry: retryBookings } = useRequest(bookingRequest)
const { data: results, loading: resultsLoading, error: resultsError, retry: retryResults } = useRequest(groupRequest)
const { data: monthly, loading: monthlyLoading, error: monthlyError, retry: retryMonth } = useRequest(monthRequest)

watch(view, selected => { document.title = `YAFS · ${views[selected]}` }, { immediate: true })
</script>

<template>
  <header class="site-header">
    <div class="shell header-layout">
      <a class="brand" href="#umsaetze" aria-label="YAFS – Umsätze">
        <span class="brand-mark" aria-hidden="true"><i></i><i></i><i></i></span>
        YAFS
      </a>
      <nav class="site-nav" aria-label="Hauptnavigation">
        <a
          v-for="(label, name) in views"
          :key="name"
          :href="`#${name}`"
          :aria-current="view === name ? 'page' : undefined"
        >{{ label }}</a>
      </nav>
    </div>
  </header>

  <main class="shell workspace">
    <h1 ref="heading" tabindex="-1">{{ views[view] }}</h1>
    <p v-if="view === 'verwaltung'" class="admin-message">
      Hier können künftig Klassifizierungsregeln bearbeitet werden.
    </p>
    <FilterControls
      v-else
      v-model="filters"
      v-model:month="month"
      :monthly="view === 'monate'"
      :errors="filterErrors"
    />

    <section v-if="view === 'umsaetze'" aria-labelledby="bookings-heading">
      <div class="section-header">
        <h2 id="bookings-heading">Buchungen</h2>
        <fieldset class="flow-switch">
          <legend class="sr-only">Buchungsart</legend>
          <label v-for="(label, value) in flows" :key="value">
            <input class="sr-only" type="radio" name="booking-flow" :value="value"
              :checked="listOptions.flow === value" @change="listOptions = { ...listOptions, flow: value }">
            <span>{{ label }}</span>
          </label>
        </fieldset>
        <span v-if="bookings && !bookingsLoading" class="count" aria-live="polite">
          {{ count.format(bookings.totalElements) }} {{ bookings.totalElements === 1 ? 'Buchung' : 'Buchungen' }}
        </span>
      </div>
      <div class="ledger-row ledger-header" role="group" aria-label="Umsätze sortieren">
        <div v-for="column in sortColumns" :key="column[0]" class="sort-column">
          <template v-for="(field, index) in column" :key="field">
            <span v-if="index" aria-hidden="true"> / </span>
            <button type="button" :class="{ active: listOptions.sortBy === field }" @click="sortBookings(field)">
              {{ sortLabels[field] }}<template v-if="listOptions.sortBy === field">
                <span aria-hidden="true">{{ listOptions.order === 'asc' ? '↑' : '↓' }}</span>
                <span class="sr-only">{{ listOptions.order === 'asc' ? 'aufsteigend' : 'absteigend' }} sortiert</span>
              </template>
            </button>
          </template>
        </div>
      </div>
      <LoadResult
        :loading="bookingsLoading"
        :error="bookingsError"
        loading-text="Buchungen werden geladen …"
        @retry="retryBookings"
      >
        <template v-if="bookings && validFilters">
          <div v-if="bookings.items.length" class="ledger">
            <TransactionRow
              v-for="booking in bookings.items"
              :key="JSON.stringify([booking.userId, booking.accountIban, booking.transactionId])"
              :booking="booking"
              :category-name="categoryName"
            />
          </div>
          <p v-else class="status">
            {{ bookings.totalElements ? 'Auf dieser Seite liegen keine Buchungen.' : 'Keine Buchungen für diese Auswahl.' }}
          </p>
        </template>
      </LoadResult>
      <Pagination
        v-if="bookings"
        :page="page"
        :size="bookings.size"
        :total="bookings.totalElements"
        :loading="bookingsLoading"
        label="Buchungsseiten"
        @page-change="page = $event"
      />
    </section>

    <section v-else-if="view === 'auswertung'" aria-labelledby="groups-heading">
      <dl v-if="results && !resultsLoading && validFilters" class="metrics" aria-label="Summen aller Treffer">
        <div><dt>Eingänge</dt><dd class="positive">{{ formatMoney(results.totals.income) }}</dd></div>
        <div><dt>Ausgänge</dt><dd>{{ formatMoney(results.totals.expenses) }}</dd></div>
        <div><dt>Netto im Zeitraum</dt><dd>{{ formatMoney(results.totals.net) }}</dd></div>
      </dl>
      <div class="section-header">
        <h2 id="groups-heading">Gruppenvergleich</h2>
        <div class="group-control">
          <label for="group-by">Gruppieren nach</label>
          <select id="group-by" v-model="groupBy">
            <option v-for="(label, value) in groups" :key="value" :value="value">{{ label }}</option>
          </select>
        </div>
      </div>
      <LoadResult
        :loading="resultsLoading"
        :error="resultsError"
        loading-text="Auswertung wird geladen …"
        @retry="retryResults"
      >
        <template v-if="results && validFilters">
          <p class="count" aria-live="polite">
            {{ count.format(results.totals.count) }} {{ results.totals.count === 1 ? 'Buchung' : 'Buchungen' }} ·
            {{ count.format(results.totalGroups) }} {{ results.totalGroups === 1 ? 'Gruppe' : 'Gruppen' }}
          </p>
          <div v-if="results.items.length" class="table-scroll" tabindex="0" role="region" aria-label="Gruppenvergleich">
            <table>
              <caption class="sr-only">Kennzahlen je Gruppe in Euro. Die Balken vergleichen die Ausgänge dieser Seite.</caption>
              <thead>
                <tr>
                  <th scope="col">{{ groups[groupBy] }}</th>
                  <th scope="col">Anzahl</th>
                  <th scope="col">Eingänge</th>
                  <th scope="col">Ausgänge</th>
                  <th scope="col">Netto</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="group in results.items" :key="group.key ?? undefined">
                  <th scope="row">
                    <span class="group-name">{{ groupName(group.key) }}</span>
                    <small v-if="group.key === null" class="missing-value"> (fehlende Angabe)</small>
                    <div class="bar-track" aria-hidden="true">
                      <span :style="{ width: barWidth(group.expenses, results.items[0].expenses) }"></span>
                    </div>
                  </th>
                  <td>{{ count.format(group.count) }}</td>
                  <td>{{ formatMoney(group.income) }}</td>
                  <td>{{ formatMoney(group.expenses) }}</td>
                  <td class="amount">{{ formatMoney(group.net) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="status">
            {{ results.totalGroups ? 'Auf dieser Seite liegen keine Gruppen.' : 'Keine Buchungen für diese Auswahl.' }}
          </p>
        </template>
      </LoadResult>
      <Pagination
        v-if="results"
        :page="page"
        :size="results.size"
        :total="results.totalGroups"
        :loading="resultsLoading"
        label="Gruppenseiten"
        @page-change="page = $event"
      />
    </section>

    <LoadResult
      v-else-if="view === 'monate'"
      :loading="monthlyLoading"
      :error="monthlyError"
      loading-text="Monatsausgaben werden geladen …"
      @retry="retryMonth"
    >
      <MonthlyChart
        v-if="monthly && validFilters"
        :month="month"
        :items="monthly.items"
        :expenses="monthly.expenses"
        :hidden="hiddenCategories"
        :category-name="categoryName"
        @toggle="toggleCategory"
      />
    </LoadResult>
  </main>
</template>
