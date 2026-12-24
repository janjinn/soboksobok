import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import { setImmediate } from 'node:timers'
import * as Vue from 'vue'
import { compile } from '@vue/compiler-dom'
import { renderToString } from '@vue/server-renderer'

const baseline = {
  yearMonth: '2025-01',
  overview: { totalAmount: 100000, targetAmount: 90000, remainingBudget: -10000 },
  analysis: { hasCurrentData: true, totalAmount: 100000, categories: [] },
  savings: { periodState: 'COMPLETED', recommendations: [] },
}
const result = {
  summary: '맞춤 절약 계획',
  analysis: [],
  simulations: [
    {
      id: 'S1',
      name: '배달',
      saving: 10000,
      afterAmount: 90000,
      remainingBudget: 0,
      reductionPercent: 10,
    },
  ],
  actions: [{ scenarioId: 'S1', title: '예산 정하기', how: '선택 소비부터 점검해요' }],
  notice: '가정 기반 비교입니다.',
}
function job(status = 'RUNNING', answered = 0) {
  return {
    id: 'job-1',
    month: '2025-01',
    status,
    baseline,
    result: status === 'RUNNING' ? null : result,
    requiredAnswers: 3,
    answered,
    reflectionAppliesFrom: '2025-02',
    createdAt: '2025-02-01T12:00:00',
    questions: [1, 2, 3, 4].map((i) => ({
      id: `Q${i}`,
      merchant: `상점${i}`,
      amount: 1000 * i,
      count: 1,
      reason: '주요 소비',
      choice: i <= answered ? 'SATISFIED' : null,
    })),
  }
}
const availability = (status = 'READY', changed = false) => ({
  id: 'job-1',
  month: '2025-01',
  status,
  changed,
  createdAt: '2025-02-01T12:00:00',
})
const flush = async () => {
  await new Promise((resolve) => setImmediate(resolve))
  await Vue.nextTick()
}
function harness(overrides = {}) {
  const source = readFileSync(
    new URL('../src/composables/useSavingsReport.js', import.meta.url),
    'utf8',
  )
    .replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*\n/gm, '')
    .replace('export function useSavingsReport', 'function useSavingsReport')
  let teardown
  const tasks = new Map()
  let nextTimer = 0
  const api = {
    getMonthlyReport: async () => ({ data: { data: baseline } }),
    getLatestSavingsReport: async () => ({ data: { data: null } }),
    generateSavingsReport: async () => ({ data: { data: job() } }),
    getSavingsReport: async () => ({ data: { data: job('READY') } }),
    answerReportQuiz: async () => ({ data: { data: job('READY', 3) } }),
    ...overrides,
  }
  const deps = {
    computed: Vue.computed,
    ref: Vue.ref,
    watch: Vue.watch,
    onMounted() {},
    onBeforeUnmount: (callback) => {
      teardown = callback
    },
    ...api,
    setTimeout: (callback) => {
      const key = ++nextTimer
      tasks.set(key, callback)
      return key
    },
    clearTimeout: (key) => tasks.delete(key),
  }
  const use = new Function(...Object.keys(deps), source + '\nreturn useSavingsReport;')(
    ...Object.values(deps),
  )
  const month = Vue.ref('2025-01')
  const state = use(month)
  return { state, month, tasks, teardown: () => teardown?.() }
}
test('generating launches one request and three reflections are required even when AI finishes early', async () => {
  let calls = 0
  const page = harness({
    generateSavingsReport: async () => {
      calls++
      return { data: { data: job('READY') } }
    },
  })
  await flush()
  await page.state.generate()
  assert.equal(calls, 1)
  assert.equal(page.state.canReveal.value, false)
  page.state.reveal()
  assert.equal(page.state.showResult.value, false)
  await page.state.answer('ESSENTIAL')
  assert.equal(page.state.canReveal.value, true)
  assert.equal(page.state.showResult.value, false)
  page.state.reveal()
  assert.equal(page.state.showResult.value, true)
  assert.equal(page.state.job.value.reflectionAppliesFrom, '2025-02')
  page.teardown()
})
test('running jobs survive reload and never generate another model request automatically', async () => {
  let creates = 0
  let reads = 0
  const page = harness({
    getLatestSavingsReport: async () => ({ data: { data: availability('RUNNING') } }),
    getSavingsReport: async () => ({ data: { data: ++reads === 1 ? job() : job('READY') } }),
    generateSavingsReport: async () => {
      creates++
      throw Error('should not call')
    },
  })
  await flush()
  assert.equal(page.state.job.value, null)
  assert.equal(page.state.reportButtonLabel.value, '생성 중인 리포트 이어보기')
  assert.equal(page.tasks.size, 0)
  await page.state.reportAction()
  assert.equal(page.state.running.value, true)
  assert.equal(creates, 0)
  assert.equal(page.tasks.size, 1)
  const callback = [...page.tasks.values()][0]
  await callback()
  assert.equal(page.state.job.value.status, 'READY')
  assert.equal(creates, 0)
  page.teardown()
})
test('generation-start notice clears when polling or a quiz response completes the report', async () => {
  for (const finishWithAnswer of [false, true]) {
    const page = harness({
      generateSavingsReport: async () => ({ data: { data: job('RUNNING') } }),
      getSavingsReport: async () => ({ data: { data: job('READY', 3) } }),
      answerReportQuiz: async () => ({ data: { data: job('READY', 3) } }),
    })
    await flush()
    await page.state.generate()
    assert.match(page.state.generationNotice.value, /생성을 시작/)
    if (finishWithAnswer) await page.state.answer('SATISFIED')
    else await [...page.tasks.values()][0]()
    assert.equal(page.state.job.value.status, 'READY')
    assert.equal(page.state.generationNotice.value, '')
    assert.ok(!(await renderPage(page.state)).includes('생성을 시작했어요'))
    page.teardown()
  }
})
test('changing month discards late responses from the previous month', async () => {
  let old
  const page = harness({
    getMonthlyReport: (month) =>
      month === '2025-01'
        ? new Promise((resolve) => {
            old = resolve
          })
        : Promise.resolve({ data: { data: { ...baseline, yearMonth: month } } }),
  })
  page.month.value = '2025-02'
  await flush()
  assert.equal(page.state.baseline.value.yearMonth, '2025-02')
  old({ data: { data: baseline } })
  await flush()
  assert.equal(page.state.baseline.value.yearMonth, '2025-02')
  page.teardown()
})

test('changed input offers AI update without automatically loading or generating the old report', async () => {
  let reads = 0
  let creates = 0
  const page = harness({
    getLatestSavingsReport: async () => ({ data: { data: availability('READY', true) } }),
    getSavingsReport: async () => {
      reads++
      return { data: { data: job('READY', 3) } }
    },
    generateSavingsReport: async () => {
      creates++
      return { data: { data: job() } }
    },
  })
  await flush()
  assert.equal(page.state.job.value, null)
  assert.equal(page.state.showResult.value, false)
  assert.equal(page.state.reportButtonLabel.value, 'AI 리포트 업데이트')
  assert.equal(reads, 0)
  assert.equal(creates, 0)
  const html = await renderPage(page.state)
  assert.match(html, /AI 리포트 업데이트/)
  assert.ok(!html.includes('맞춤 절약 계획'))
  await page.state.reportAction()
  assert.equal(creates, 1)
  assert.equal(reads, 0)
  assert.equal(page.state.running.value, true)
  page.teardown()
})

test('saved ready report is fetched only by button click and does not call generation', async () => {
  let reads = 0
  let creates = 0
  const page = harness({
    getLatestSavingsReport: async () => ({ data: { data: availability() } }),
    getSavingsReport: async () => {
      reads++
      return { data: { data: job('READY', 3) } }
    },
    generateSavingsReport: async () => {
      creates++
      return { data: { data: job() } }
    },
  })
  await flush()
  assert.equal(page.state.reportButtonLabel.value, '기존 리포트 불러오기')
  assert.equal(reads, 0)
  assert.equal(creates, 0)
  assert.equal(page.state.showResult.value, false)
  await page.state.reportAction()
  assert.equal(reads, 1)
  assert.equal(creates, 0)
  assert.equal(page.state.showResult.value, true)
  await page.state.load()
  assert.equal(page.state.job.value, null)
  assert.equal(page.state.showResult.value, false)
  assert.equal(reads, 1)
  page.teardown()
})
test('quiz save failure retains the unanswered card and ready cached reports restore without generating', async () => {
  const page = harness({
    getLatestSavingsReport: async () => ({ data: { data: availability() } }),
    answerReportQuiz: async () => {
      throw Error('offline')
    },
  })
  await flush()
  await page.state.loadSavedReport()
  await page.state.answer('REGRETTED')
  assert.equal(page.state.job.value.answered, 0)
  assert.equal(page.state.currentQuestion.value.id, 'Q1')
  assert.match(page.state.agentError.value, /저장하지 못했/)
  page.teardown()
  const cached = harness({
    getLatestSavingsReport: async () => ({ data: { data: availability() } }),
    getSavingsReport: async () => ({ data: { data: job('READY', 3) } }),
  })
  await flush()
  assert.equal(cached.state.showResult.value, false)
  assert.equal(cached.state.reportButtonLabel.value, '기존 리포트 불러오기')
  await cached.state.reportAction()
  assert.equal(cached.state.showResult.value, true)
  cached.teardown()
})
test('fewer eligible expenses require only the available cards; no fabricated quiz', async () => {
  const short = { ...job('FALLBACK'), requiredAnswers: 1, questions: job().questions.slice(0, 1) }
  const page = harness({
    getLatestSavingsReport: async () => ({ data: { data: availability('FALLBACK') } }),
    getSavingsReport: async () => ({ data: { data: short } }),
  })
  await flush()
  await page.state.loadSavedReport()
  assert.equal(page.state.canReveal.value, false)
  page.state.job.value = { ...short, answered: 1 }
  assert.equal(page.state.canReveal.value, true)
  page.teardown()
})

test('schema failure is rendered prominently instead of disappearing after a generate click', async () => {
  const notice = '절약 리포트 저장 공간을 준비하지 못했습니다. 서버를 재시작해주세요.'
  const page = harness({
    generateSavingsReport: async () => {
      throw { response: { status: 503, data: { code: 'REPORT_SCHEMA_REQUIRED', message: notice } } }
    },
  })
  await flush()
  await page.state.generate()
  assert.equal(page.state.starting.value, false)
  assert.equal(page.state.agentError.value, notice)
  const html = await renderPage(page.state)
  assert.match(html, /리포트 요청을 처리하지 못했어요/)
  assert.ok(html.includes(notice))
  assert.match(html, /서버 상태 다시 확인/)
  page.teardown()
})

test('malformed generate or saved responses show an error rather than a blank result', async () => {
  const page = harness({ generateSavingsReport: async () => ({ data: { data: null } }) })
  await flush()
  await page.state.generate()
  assert.match(page.state.agentError.value, /서버의 리포트 응답/)
  assert.equal(page.state.starting.value, false)
  page.teardown()
  const saved = harness({
    getLatestSavingsReport: async () => ({ data: { data: { id: 'broken' } } }),
  })
  await flush()
  assert.match(saved.state.agentError.value, /서버의 리포트 응답/)
  assert.equal(saved.state.loading.value, false)
  assert.equal(saved.state.job.value, null)
  saved.teardown()
})

test('unchanged cached generation explicitly tells the user why no new quiz was created', async () => {
  const page = harness({
    generateSavingsReport: async () => ({ data: { data: { ...job('READY', 3), cached: true } } }),
  })
  await flush()
  await page.state.generate()
  assert.match(page.state.generationNotice.value, /저장된 리포트를 불러왔어요/)
  assert.equal(page.state.showResult.value, true)
  page.teardown()
})
async function renderPage(state) {
  const sfc = readFileSync(new URL('../src/views/SavingsReportView.vue', import.meta.url), 'utf8')
  const script = sfc
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
    .replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*\n/gm, '')
  const deps = {
    ref: Vue.ref,
    computed: Vue.computed,
    useRoute: () => ({ query: { month: '2025-01' } }),
    useSavingsReport: () => state,
  }
  const setup = new Function(
    ...Object.keys(deps),
    script +
      '\nreturn { month, today, baseline,job,savedReport,reportButtonLabel,data,loading,starting,answering,error,agentError,generationNotice,running,requiredDone,canReveal,showResult,currentQuestion,extraQuiz,load,reportAction,answer,reveal,money,categories,categoryName,detailFor,comparisonFor,feedbackSummaryFor,timeSummary,feedbackLabels,rankedScenarios,combinedScenario,quizVisible,quizCardVisible,rules,choices };',
  )(...Object.values(deps))
  const render = new Function(
    'Vue',
    compile(sfc.match(/<template>([\s\S]*?)<\/template>\s*<style/)[1], {
      mode: 'function',
      prefixIdentifiers: true,
    }).code,
  )(Vue)
  const app = Vue.createSSRApp({ setup: () => setup, render })
  app.component('SnowmanLoading', {
    props: ['message', 'description'],
    render() {
      return Vue.h('div', { role: 'status' }, [this.message, this.description])
    },
  })
  for (const name of [
    'MonthSelector',
    'CategoryPieChart',
    'RefreshCw',
    'Sparkles',
    'Check',
    'Snowflake',
    'ArrowRight',
  ])
    app.component(name, { render: () => Vue.h('span') })
  app.component('RouterLink', {
    setup:
      (_, { slots }) =>
      () =>
        Vue.h('a', slots.default?.()),
  })
  return renderToString(app)
}
test('detailed merchant evidence is visible and category scenarios rank savings above a separate combined total', async () => {
  const page = harness()
  await flush()
  page.state.job.value = {
    ...job('READY', 3),
    details: [
      {
        categoryId: 11,
        purchaseCount: 3,
        merchants: [{ name: '배달상점', amount: 30000, count: 3, protectedExpense: false }],
        purchases: [{ merchant: '배달상점', date: '2025-01-02', amount: 10000, items: '도시락' }],
      },
    ],
    result: {
      ...result,
      analysis: [{ categoryId: 11, text: '반복 주문을 직접 준비 가능한 식사와 비교해요' }],
      simulations: [
        { ...result.simulations[0], id: 'S1', name: '작은절약', saving: 1000 },
        { ...result.simulations[0], id: 'COMBINED', name: '결합', saving: 10000 },
        { ...result.simulations[0], id: 'S2', name: '큰절약', saving: 9000 },
      ],
    },
  }
  page.state.reveal()
  const html = await renderPage(page.state)
  assert.match(html, /배달상점/)
  assert.match(html, /도시락/)
  assert.match(html, /실제 결제 근거 · 3건/)
  assert.ok(html.indexOf('큰절약') < html.indexOf('작은절약'))
  assert.ok(html.indexOf('작은절약') < html.indexOf('두 조정안을 함께 적용하면'))
  page.teardown()
})
test('first baseline notice and latest earlier month comparisons expose frequency time and satisfaction evidence', async () => {
  const page = harness()
  await flush()
  page.state.job.value = {
    ...job('READY', 3),
    comparison: {
      mode: 'BASELINE',
      notice: '이번 리포트가 앞으로의 소비 변화를 비교하는 첫 기준 리포트가 됩니다.',
      categories: [],
    },
  }
  page.state.reveal()
  let html = await renderPage(page.state)
  assert.match(html, /첫 기준 리포트/)
  assert.match(html, /앞으로의 소비 변화/)
  page.state.job.value = {
    ...job('READY', 3),
    details: [
      {
        categoryId: 11,
        purchaseCount: 4,
        merchants: [],
        purchases: [],
        pattern: { activeDays: 3, times: [{ label: '늦은 밤', count: 3, amount: 45000 }] },
      },
    ],
    comparison: {
      mode: 'LATEST_AVAILABLE',
      referenceMonth: '2024-11',
      notice:
        '전월 소비 기록이 없어 가장 최근 기록 월인 2024-11과 비교합니다. 전월 대비 수치는 아닙니다.',
      categories: [
        {
          categoryId: 11,
          referenceAmount: 20000,
          reference: {
            purchaseCount: 2,
            merchants: [{ name: '이전 배달상점', count: 2, amount: 20000 }],
            pattern: { activeDays: 2, times: [{ label: '점심', count: 2, amount: 20000 }] },
          },
          feedback: [{ merchantName: '이전 배달상점', choice: 'REGRETTED', count: 2 }],
        },
      ],
    },
    result: {
      ...result,
      analysis: [{ categoryId: 11, text: '후회한 늦은 밤 주문은 준비한 식사로 대체해요.' }],
    },
  }
  html = await renderPage(page.state)
  for (const term of [
    '2024-11',
    '전월 대비 수치는 아닙니다',
    '늦은 밤 3회',
    '점심 2회',
    '이전 배달상점',
    '후회 2건',
    '20,000원',
  ])
    assert.ok(html.includes(term), term)
  page.teardown()
})
test('unified report renders quiz first and all three report sections only after reflection', async () => {
  const page = harness({ getLatestSavingsReport: async () => ({ data: { data: availability() } }) })
  await flush()
  const initial = await renderPage(page.state)
  assert.match(initial, /기존 리포트 불러오기/)
  assert.ok(!initial.includes('맞춤 절약 계획'))
  assert.ok(!initial.includes('class="panel quiz-panel"'))
  await page.state.loadSavedReport()
  let html = await renderPage(page.state)
  assert.match(html, /소비 돌아보기/)
  assert.match(html, /만족/)
  assert.match(html, /2025-02/)
  assert.ok(!html.includes('나의 맞춤 절약 리포트'))
  page.state.job.value = job('READY', 3)
  page.state.reveal()
  html = await renderPage(page.state)
  assert.match(html, /카테고리별 소비 분석/)
  assert.match(html, /시뮬레이션/)
  assert.match(html, /다음 달 실천 계획/)
  assert.match(html, /10,000원 조정/)
  page.teardown()
})
