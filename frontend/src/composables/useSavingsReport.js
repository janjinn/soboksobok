import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import {
  getMonthlyReport,
  generateSavingsReport,
  getLatestSavingsReport,
  getSavingsReport,
  answerReportQuiz,
} from '@/api/reports'

export function useSavingsReport(month) {
  const baseline = ref(null)
  const job = ref(null)
  const savedReport = ref(null)
  const loading = ref(false)
  const starting = ref(false)
  const answering = ref(false)
  const error = ref('')
  const agentError = ref('')
  const generationNotice = ref('')
  const revealed = ref(false)
  const extraQuiz = ref(false)
  let version = 0
  let controller
  let timer
  let pollFailures = 0
  const running = computed(() => job.value?.status === 'RUNNING')
  watch(
    running,
    (active, previous) => {
      if (previous && !active) generationNotice.value = ''
    },
    { flush: 'sync' },
  )
  const requiredDone = computed(
    () => !!job.value && job.value.answered >= job.value.requiredAnswers,
  )
  const canReveal = computed(() => !!job.value && !running.value && requiredDone.value)
  const showResult = computed(() => canReveal.value && revealed.value)
  const currentQuestion = computed(() => job.value?.questions.find((q) => !q.choice) || null)
  const data = computed(() => job.value?.baseline || baseline.value)
  const reportButtonLabel = computed(() => {
    if (starting.value)
      return savedReport.value && !savedReport.value.changed
        ? '리포트 불러오는 중…'
        : '리포트 요청 중…'
    if (running.value) return '리포트 생성 중…'
    if (savedReport.value?.status === 'RUNNING') return '생성 중인 리포트 이어보기'
    if (savedReport.value?.changed) return 'AI 리포트 업데이트'
    if (savedReport.value) return '기존 리포트 불러오기'
    return 'AI 절약 리포트 생성'
  })
  const message = (err, fallback) =>
    err.response?.data?.message ||
    (err.message === 'INVALID_REPORT_RESPONSE'
      ? '서버의 리포트 응답을 확인하지 못했습니다. 백엔드 재시작 후 다시 시도해주세요.'
      : err.response?.status === 401
        ? '로그인이 만료되었습니다. 다시 로그인해주세요.'
        : fallback)
  function reportValue(response) {
    const value = response?.data?.data
    if (
      !value ||
      typeof value.id !== 'string' ||
      !['RUNNING', 'READY', 'FALLBACK'].includes(value.status) ||
      !Array.isArray(value.questions) ||
      !value.baseline?.overview ||
      !value.baseline?.analysis ||
      !value.baseline?.savings ||
      typeof value.createdAt !== 'string' ||
      !Number.isInteger(value.requiredAnswers) ||
      value.requiredAnswers < 0 ||
      value.requiredAnswers > 3 ||
      !Number.isInteger(value.answered) ||
      value.answered < 0 ||
      (value.status !== 'RUNNING' &&
        (!value.result ||
          !Array.isArray(value.result.simulations) ||
          !Array.isArray(value.result.analysis) ||
          !Array.isArray(value.result.actions)))
    )
      throw new Error('INVALID_REPORT_RESPONSE')
    return value
  }
  function availabilityValue(response) {
    const value = response?.data?.data
    if (value == null) return null
    if (
      typeof value.id !== 'string' ||
      typeof value.changed !== 'boolean' ||
      typeof value.createdAt !== 'string' ||
      !['RUNNING', 'READY', 'FALLBACK'].includes(value.status)
    )
      throw new Error('INVALID_REPORT_RESPONSE')
    return value
  }
  function schedule(expected) {
    clearTimeout(timer)
    if (expected !== version || !running.value) return
    timer = setTimeout(() => poll(expected), 2000)
  }
  async function poll(expected) {
    if (expected !== version || !job.value || !running.value) return
    if (answering.value) return schedule(expected)
    try {
      const response = await getSavingsReport(job.value.id, controller.signal)
      if (expected !== version) return
      if (!answering.value) {
        job.value = reportValue(response)
        if (savedReport.value)
          savedReport.value = { ...savedReport.value, status: job.value.status }
      }
      pollFailures = 0
      agentError.value = ''
    } catch (err) {
      if (expected !== version || err.code === 'ERR_CANCELED') return
      if (++pollFailures >= 3) {
        agentError.value = message(
          err,
          '진행 상태를 확인하지 못했습니다. 새로고침하면 기존 작업을 이어서 조회합니다.',
        )
        return
      }
    }
    schedule(expected)
  }
  async function load() {
    const expected = ++version
    clearTimeout(timer)
    controller?.abort()
    controller = new AbortController()
    baseline.value = null
    job.value = null
    savedReport.value = null
    error.value = ''
    agentError.value = ''
    generationNotice.value = ''
    revealed.value = false
    extraQuiz.value = false
    starting.value = false
    answering.value = false
    loading.value = true
    pollFailures = 0
    if (!/^[1-9]\d{3}-(0[1-9]|1[0-2])$/.test(month.value) || month.value >= '9999-01') {
      error.value = '조회할 연도와 월을 선택해주세요.'
      loading.value = false
      return
    }
    const responses = await Promise.allSettled([
      getMonthlyReport(month.value, controller.signal),
      getLatestSavingsReport(month.value, controller.signal),
    ])
    if (expected !== version) return
    if (responses[0].status === 'fulfilled') baseline.value = responses[0].value.data.data
    else if (responses[0].reason.code !== 'ERR_CANCELED')
      error.value = message(responses[0].reason, '소비 정보를 불러오지 못했습니다.')
    if (responses[1].status === 'fulfilled') {
      try {
        savedReport.value = availabilityValue(responses[1].value)
      } catch (err) {
        job.value = null
        agentError.value = message(err, '저장된 리포트를 확인하지 못했습니다.')
      }
    } else if (responses[1].reason.code !== 'ERR_CANCELED')
      agentError.value = message(responses[1].reason, 'AI 리포트를 조회하지 못했습니다.')
    loading.value = false
  }
  async function generate() {
    if (starting.value || running.value || !baseline.value) return
    if (savedReport.value?.status === 'RUNNING') return loadSavedReport()
    const expected = version
    starting.value = true
    agentError.value = ''
    generationNotice.value = '생성 요청을 보내고 있어요. 잠시만 기다려주세요.'
    try {
      const response = await generateSavingsReport(month.value, controller.signal)
      if (expected !== version) return
      job.value = reportValue(response)
      savedReport.value = {
        id: job.value.id,
        month: month.value,
        status: job.value.status,
        changed: false,
        createdAt: job.value.createdAt,
      }
      extraQuiz.value = false
      generationNotice.value = job.value.cached
        ? '소비 기록과 목표에 변경이 없어 저장된 리포트를 불러왔어요.'
        : job.value.status === 'RUNNING'
          ? '생성을 시작했어요. 아래 소비 돌아보기에 참여해주세요.'
          : '리포트가 준비됐어요. 아래에서 소비 돌아보기 또는 리포트를 확인해주세요.'
      revealed.value = canReveal.value
      pollFailures = 0
      schedule(expected)
    } catch (err) {
      if (expected === version && err.code !== 'ERR_CANCELED') {
        generationNotice.value = ''
        agentError.value = message(err, '리포트를 생성하지 못했습니다.')
      }
    } finally {
      if (expected === version) starting.value = false
    }
  }
  async function loadSavedReport() {
    if (!savedReport.value || starting.value || answering.value) return
    const expected = version
    starting.value = true
    agentError.value = ''
    generationNotice.value = '저장된 리포트를 불러오고 있어요.'
    try {
      const response = await getSavingsReport(savedReport.value.id, controller.signal)
      if (expected !== version) return
      job.value = reportValue(response)
      savedReport.value = { ...savedReport.value, status: job.value.status }
      revealed.value = canReveal.value
      extraQuiz.value = false
      generationNotice.value = running.value ? '진행 중인 리포트를 이어서 보여드려요.' : ''
      pollFailures = 0
      schedule(expected)
    } catch (err) {
      if (expected === version && err.code !== 'ERR_CANCELED') {
        generationNotice.value = ''
        agentError.value = message(err, '기존 리포트를 불러오지 못했습니다.')
      }
    } finally {
      if (expected === version) starting.value = false
    }
  }
  function reportAction() {
    if (savedReport.value && (!savedReport.value.changed || savedReport.value.status === 'RUNNING'))
      return loadSavedReport()
    return generate()
  }
  async function answer(choice) {
    if (answering.value || !currentQuestion.value || !job.value) return
    const expected = version
    answering.value = true
    agentError.value = ''
    try {
      const response = await answerReportQuiz(
        job.value.id,
        currentQuestion.value.id,
        choice,
        controller.signal,
      )
      if (expected !== version) return
      job.value = reportValue(response)
      if (savedReport.value) savedReport.value = { ...savedReport.value, status: job.value.status }
      schedule(expected)
    } catch (err) {
      if (expected === version && err.code !== 'ERR_CANCELED')
        agentError.value = message(err, '선택을 저장하지 못했습니다. 다시 선택해주세요.')
    } finally {
      if (expected === version) answering.value = false
    }
  }
  function reveal() {
    if (canReveal.value) {
      revealed.value = true
      extraQuiz.value = false
    }
  }
  watch(month, load, { immediate: true })
  onMounted(() => window.addEventListener('monthly-goal-updated', load))
  onBeforeUnmount(() => {
    if (typeof window !== 'undefined') window.removeEventListener('monthly-goal-updated', load)
    version++
    clearTimeout(timer)
    controller?.abort()
  })
  return {
    baseline,
    job,
    savedReport,
    reportButtonLabel,
    data,
    loading,
    starting,
    answering,
    error,
    agentError,
    generationNotice,
    running,
    requiredDone,
    canReveal,
    showResult,
    currentQuestion,
    revealed,
    extraQuiz,
    load,
    generate,
    loadSavedReport,
    reportAction,
    answer,
    reveal,
  }
}
