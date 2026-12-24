import { reactive, ref, watch, onMounted, onUnmounted } from 'vue'

// 각 영역에서 독립적으로 조회하므로 한 요청이 실패해도 나머지 정보는 유지한다.
export function useDashboardData(request, selectedMonth) {
  const data = ref(null)
  const error = ref(false)
  const attempt = ref(0)
  function retry() {
    attempt.value++
  }
  onMounted(() => window.addEventListener('monthly-goal-updated', retry))
  onUnmounted(() => window.removeEventListener('monthly-goal-updated', retry))
  watch(
    [() => selectedMonth?.value, attempt],
    async ([month], _, onCleanup) => {
      const controller = new AbortController()
      const { signal } = controller
      onCleanup(() => controller.abort())
      data.value = null
      error.value = false
      try {
        const response = await (selectedMonth ? request(month, signal) : request(signal))
        if (!signal.aborted) data.value = response.data.data
      } catch {
        if (!signal.aborted) error.value = true
      }
    },
    { immediate: true },
  )
  return reactive({ data, error, retry })
}
