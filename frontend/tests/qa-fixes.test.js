import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import * as Vue from 'vue'
import { DEFAULT_GOAL, koreanAmount } from '../src/utils/goalAmount.js'
import {
  updateItemAmount,
  updateItemUnitPrice,
  assignDiscountCategory,
} from '../src/utils/expenseReview.js'

test('goal defaults and Korean amount labels preserve the requested denominations', () => {
  assert.equal(DEFAULT_GOAL, 1_000_000)
  for (const [amount, text] of [
    [1000000, '100만원'],
    [990000, '99만원'],
    [110000, '11만원'],
    [1001000, '100만 1천원'],
  ]) {
    assert.equal(koreanAmount(amount), text)
  }
  assert.equal(koreanAmount(''), '')
  assert.equal(koreanAmount(-1), '')
})

test('manual changes synchronize quantity, signed price and paid amount in both directions', () => {
  const item = { quantity: '2', unitPrice: '3000', itemAmount: '9999' }
  updateItemAmount(item)
  assert.equal(item.itemAmount, '6000')
  item.itemAmount = '5000'
  updateItemUnitPrice(item)
  assert.equal(item.unitPrice, '2500')
  item.quantity = '3'
  item.unitPrice = '2000'
  item.itemAmount = '5000'
  updateItemUnitPrice(item)
  assert.equal(item.quantity, '2.5')
  item.itemAmount = '-5000'
  updateItemUnitPrice(item)
  assert.equal(item.unitPrice, '-2000')
  updateItemAmount(item)
  assert.equal(item.itemAmount, '-5000')
})

test('indivisible paid amounts require correction instead of rounding won', () => {
  const item = { quantity: '3', unitPrice: '7', itemAmount: '10' }
  updateItemUnitPrice(item)
  assert.equal(item.unitPrice, '')
  assert.equal(item.itemAmount, '10')
})

test('negative items are assigned to the discount system category without moving positive items', () => {
  const categories = [{ categoryId: 91, parentName: '할인', categoryName: '할인' }]
  const discount = { itemAmount: '-1000', unitPrice: '-1000' }
  assignDiscountCategory(discount, categories)
  assert.equal(discount.categoryId, '91')
  assert.equal(discount.spendingType, 'VARIABLE')
  const regular = { itemAmount: '1000', categoryId: '11' }
  assignDiscountCategory(regular, categories)
  assert.equal(regular.categoryId, '11')
})

test('concurrent session-expiry failures show a single popup and redirect, leaving login errors on login', async () => {
  const script = readFileSync(new URL('../src/api/axios.js', import.meta.url), 'utf8')
    .replace(/^import.*\n/gm, '')
    .replace('export default api', 'return api')
  let onError
  const api = {
    interceptors: {
      response: {
        use(_, callback) {
          onError = callback
        },
      },
      request: { use() {} },
    },
  }
  const alerts = [],
    redirects = []
  const win = {
    location: {
      pathname: '/expenses',
      replace(path) {
        redirects.push(path)
      },
    },
    alert(text) {
      alerts.push(text)
    },
  }
  new Function('axios', 'window', script)({ create: () => api }, win)
  await assert.rejects(onError({ response: { status: 401 } }))
  await assert.rejects(onError({ response: { status: 401 } }))
  assert.equal(alerts.length, 1)
  assert.deepEqual(redirects, ['/login'])
  win.location.pathname = '/login'
  new Function('axios', 'window', script)({ create: () => api }, win)
  await assert.rejects(onError({ response: { status: 401 } }))
  assert.equal(alerts.length, 1)
})

test('month-start popup opens once per user/month on Korea day one and preserves custom input on save', async () => {
  const source = readFileSync(
    new URL('../src/components/MonthlyGoalPrompt.vue', import.meta.url),
    'utf8',
  )
    .match(/<script setup>([\s\S]*?)<\/script>/)[1]
    .replace(/^import.*\n/gm, '')
  const storage = new Map(),
    saved = []
  const formatter = {
    DateTimeFormat: class {
      formatToParts() {
        return [
          { type: 'year', value: '2027' },
          { type: 'month', value: '01' },
          { type: 'day', value: '01' },
        ]
      }
    },
  }
  const state = new Function(
    'ref',
    'onMounted',
    'onUnmounted',
    'useAuthStore',
    'putMonthlyGoal',
    'DEFAULT_GOAL',
    'localStorage',
    'Intl',
    'window',
    source + '\nreturn { check, close, save, open, amount };',
  )(
    Vue.ref,
    () => {},
    () => {},
    () => ({ user: { userId: 7 } }),
    async (month, amount) => saved.push([month, amount]),
    DEFAULT_GOAL,
    { getItem: (key) => storage.get(key), setItem: (key, value) => storage.set(key, value) },
    formatter,
    { dispatchEvent() {} },
  )
  state.check()
  assert.equal(state.open.value, true)
  assert.equal(state.amount.value, '1000000')
  state.amount.value = '990000'
  await state.save()
  assert.deepEqual(saved, [['2027-01', 990000]])
  state.check()
  assert.equal(state.open.value, false)
})
