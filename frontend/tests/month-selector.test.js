import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import * as Vue from 'vue'
import { compile } from '@vue/compiler-dom'
import { renderToString } from '@vue/server-renderer'

const sfc = readFileSync(new URL('../src/components/MonthSelector.vue', import.meta.url), 'utf8')
const script = sfc.match(/<script setup>([\s\S]*?)<\/script>/)[1].replace(/^import.*\n/gm, '')
function setup(api, enabled = true) {
  const props = { modelValue: '2024-12', label: '조회 월', highlightExpenseMonths: enabled }
  const events = []
  const mounted = []
  const deps = {
    computed: Vue.computed,
    ref: Vue.ref,
    onMounted(callback) {
      mounted.push(callback)
    },
    onBeforeUnmount() {},
    useId: () => 'month-test',
    defineProps: () => props,
    defineEmits:
      () =>
      (...args) =>
        events.push(args),
    getExpenseMonths: api,
    document: { addEventListener() {}, removeEventListener() {} },
  }
  const state = new Function(
    ...Object.keys(deps),
    script +
      `\nreturn { ...props, panelId, root, trigger, yearInput,
    open, browsingYear, year, month, years, maxYear, currentMonth, monthsLoading, monthsError,
    hasExpenses, selectedMonthHasExpenses, expenseMonths, loadExpenseMonths, toggle, select, move, close };`,
  )(...Object.values(deps))
  return { state, events, mount: () => mounted.forEach((callback) => callback()) }
}
async function html(state) {
  const template = sfc.match(/<template>([\s\S]*?)<\/template>\s*<style/)[1]
  const render = new Function(
    'Vue',
    compile(template, { mode: 'function', prefixIdentifiers: true }).code,
  )(Vue)
  const app = Vue.createSSRApp({ setup: () => state, render })
  for (const icon of ['CalendarDays', 'ChevronDown', 'ChevronLeft', 'ChevronRight'])
    app.component(icon, { render: () => Vue.h('svg') })
  return renderToString(app)
}

test('month highlights follow the browsing year and coexist with selected-month styling', async () => {
  const page = setup(async () => ({ data: { data: ['2024-12', '2024-11', '2023-11'] } }))
  page.state.toggle()
  await Vue.nextTick()
  assert.equal(page.state.hasExpenses(11), true)
  assert.equal(page.state.hasExpenses(10), false)
  const rendered = await html(page.state)
  const buttons = [...rendered.matchAll(/<button\b[^>]*>/g)].map((match) => match[0])
  assert.ok(
    buttons.some(
      (tag) => tag.includes('2024년 11월, 지출 내역 있음') && tag.includes('has-expenses'),
    ),
  )
  assert.ok(
    buttons.some(
      (tag) =>
        tag.includes('2024년 12월, 지출 내역 있음') &&
        tag.includes('selected') &&
        tag.includes('has-expenses'),
    ),
  )
  page.state.browsingYear.value = 2023
  assert.equal(page.state.hasExpenses(11), true)
  assert.equal(page.state.hasExpenses(12), false)
  assert.equal(page.state.selectedMonthHasExpenses.value, true)
  assert.ok((await html(page.state)).includes('2024년 12월: 지출 내역 있음'))
  page.state.expenseMonths.value = ['2023-12', '2024-11']
  assert.equal(page.state.selectedMonthHasExpenses.value, false)
  assert.ok((await html(page.state)).includes('2024년 12월: 지출 내역 없음'))
  assert.ok(!(await html(page.state)).includes('2024년 12월: 지출 내역 있음'))
})

test('prefetched expense months are visible immediately on opening before hover or refresh completes', async () => {
  let calls = 0,
    finishRefresh
  const page = setup(() =>
    ++calls === 1
      ? Promise.resolve({ data: { data: ['2024-11'] } })
      : new Promise((resolve) => {
          finishRefresh = resolve
        }),
  )
  page.mount()
  await Vue.nextTick()
  assert.equal(page.state.open.value, false)
  page.state.toggle()
  assert.equal(page.state.monthsLoading.value, true)
  assert.equal(page.state.hasExpenses(11), true)
  assert.ok((await html(page.state)).includes('2024년 11월, 지출 내역 있음'))
  finishRefresh({ data: { data: [] } })
  await Vue.nextTick()
  assert.equal(page.state.hasExpenses(11), false)
})

test('reopening reloads expense months and ignores an older request after close', async () => {
  let finishOld,
    calls = 0
  const page = setup(() =>
    ++calls === 1
      ? new Promise((resolve) => {
          finishOld = resolve
        })
      : Promise.resolve({ data: { data: calls === 2 ? ['2024-12'] : [] } }),
  )
  page.state.toggle()
  page.state.close()
  page.state.toggle()
  await Vue.nextTick()
  finishOld({ data: { data: ['2024-11'] } })
  await Vue.nextTick()
  assert.equal(calls, 2)
  assert.deepEqual(page.state.expenseMonths.value, ['2024-12'])
  page.state.close()
  page.state.toggle()
  await Vue.nextTick()
  assert.equal(calls, 3)
  assert.equal(page.state.hasExpenses(12), false)
})

test('lookup failure and empty histories never prevent selecting a month; other screens make no lookup', async () => {
  const failed = setup(async () => {
    throw new Error('offline')
  })
  failed.state.toggle()
  await Vue.nextTick()
  assert.equal(failed.state.monthsError.value, true)
  failed.state.select(2024, 11)
  assert.deepEqual(failed.events, [['update:modelValue', '2024-11']])
  const empty = setup(async () => ({ data: { data: [] } }))
  empty.state.toggle()
  await Vue.nextTick()
  assert.equal(empty.state.hasExpenses(11), false)
  let calls = 0
  const other = setup(async () => {
    calls++
    return { data: { data: [] } }
  }, false)
  other.state.toggle()
  await Vue.nextTick()
  assert.equal(calls, 0)
})
