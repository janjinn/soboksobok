import { computed, ref } from 'vue'
import { createExpense } from '@/api/expense'

// 로컬 네트워크의 HTTP 개발 주소에서는 randomUUID가 제공되지 않을 수 있다.
function newRequestKey() {
  if (crypto.randomUUID) return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (value) => value.toString(16).padStart(2, '0')).join('')
  return [
    hex.slice(0, 8),
    hex.slice(8, 12),
    hex.slice(12, 16),
    hex.slice(16, 20),
    hex.slice(20),
  ].join('-')
}

export function useExpenseSave() {
  const saving = ref(false)
  const created = ref(null)
  const saved = computed(() => created.value !== null)
  const saveError = ref('')
  const saveUncertain = ref(false)
  let attempt

  function resetSave() {
    if (saving.value || saveUncertain.value) return
    attempt = undefined
    created.value = null
    saveError.value = ''
  }

  async function submit(body) {
    if (saving.value || saved.value) return
    // 응답이 유실되면 최초 요청의 키와 본문을 함께 재사용한다.
    if (!attempt) attempt = { key: newRequestKey(), body }
    else if (!saveUncertain.value) attempt.body = body
    saving.value = true
    saveError.value = ''
    try {
      const response = await createExpense(attempt.body, attempt.key)
      if (response.status !== 201 || !response.data?.success || !response.data?.data?.expenseId) {
        throw new Error('저장 결과를 확인할 수 없습니다.')
      }
      saveUncertain.value = false
      created.value = response.data.data
    } catch (error) {
      const status = error.response?.status
      if (!status || status === 408 || status >= 500) {
        saveUncertain.value = true
        saveError.value =
          '응답을 받지 못했어요. 이 화면에서 다시 시도하면 같은 거래가 두 번 저장되지 않아요.'
      } else {
        saveUncertain.value = false
        saveError.value =
          status === 401
            ? '로그인이 만료되었습니다. 다시 로그인해주세요.'
            : error.response?.data?.message || '지출 등록에 실패했습니다.'
        // 검증 오류는 DB에 저장되지 않아 수정 후 새로 제출할 수 있다.
        if (status === 400) attempt = undefined
      }
    } finally {
      saving.value = false
    }
  }

  return { saving, saved, created, saveError, saveUncertain, submit, resetSave }
}
