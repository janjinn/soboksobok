import { inject, onUnmounted, watch, ref } from 'vue'

// 공유 헤더의 로그아웃도 저장 중에는 차단한다.
export function usePageBusy(busy) {
  const pageBusy = inject('pageBusy', ref(false))
  watch(
    busy,
    (value) => {
      pageBusy.value = value
    },
    { immediate: true, flush: 'sync' },
  )
  onUnmounted(() => {
    pageBusy.value = false
  })
}
