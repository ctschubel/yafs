import assert from 'node:assert/strict'
import test from 'node:test'
import { computed, effectScope, nextTick, ref } from 'vue'
import { useRequest } from '../src/useRequest.ts'

test('a late response cannot overwrite a newer selection and retry keeps that selection', async () => {
  const scope = effectScope()
  const filter = ref('old')
  const requests = []
  try {
    const state = scope.run(() => {
      const request = computed(() => {
        const selected = filter.value
        return signal => new Promise(resolve => requests.push({ signal, selected, resolve }))
      })
      return useRequest(request)
    })

    filter.value = 'new'
    await nextTick()
    assert.equal(requests[0].signal.aborted, true)
    assert.equal(requests[1].selected, 'new')
    requests[1].resolve('current results')
    await nextTick()
    requests[0].resolve('stale results')
    await nextTick()
    assert.equal(state.data.value, 'current results')
    assert.equal(state.loading.value, false)

    state.retry()
    await nextTick()
    assert.equal(requests[2].selected, 'new')
  } finally {
    scope.stop()
  }
  assert.equal(requests[2].signal.aborted, true)
})
