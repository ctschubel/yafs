import { ref, shallowRef, watch, type ComputedRef } from 'vue'

export type Request<T> = (signal: AbortSignal) => Promise<T>

export function useRequest<T>(request: ComputedRef<Request<T> | null>) {
  const data = shallowRef<T | null>(null)
  const error = ref('')
  const loading = ref(false)
  const revision = ref(0)

  watch([request, revision], async ([run], _, onCleanup) => {
    error.value = ''
    loading.value = run !== null
    if (!run) {
      data.value = null
      return
    }

    const controller = new AbortController()
    onCleanup(() => controller.abort())
    try {
      const result = await run(controller.signal)
      if (!controller.signal.aborted) data.value = result
    } catch (failure) {
      if (!controller.signal.aborted) {
        data.value = null
        error.value = failure instanceof Error ? failure.message : 'Die Daten konnten nicht geladen werden.'
      }
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  }, { immediate: true })

  return { data, error, loading, retry: () => { revision.value++ } }
}
