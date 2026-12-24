import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import * as Vue from 'vue'
import { compile } from '@vue/compiler-dom'
import { renderToString } from '@vue/server-renderer'
import { webcrypto } from 'node:crypto'
import { analysisErrorMessage } from '../src/utils/analysisErrors.js'
import {
  createReview,
  createEmptyItem,
  calculateItemTotal,
  inspectReviewAmounts,
  validateReview,
  buildExpensePayload,
  applyYearToPartialDate,
  updateItemAmount,
  updateItemUnitPrice,
  assignDiscountCategory,
} from '../src/utils/expenseReview.js'

const fixture = (name) =>
  JSON.parse(
    readFileSync(
      new URL(
        `../../backend/src/test/resources/fixtures/ai-analysis/${name}.json`,
        import.meta.url,
      ),
      'utf8',
    ),
  )
const clone = (value) => JSON.parse(JSON.stringify(value))
const categories = [
  { categoryId: 11, parentName: '식비', categoryName: '배달', spendingType: 'VARIABLE' },
  { categoryId: 12, parentName: '식비', categoryName: '장보기', spendingType: 'FIXED' },
]
function response(name) {
  const raw = fixture(name)
  return {
    ...raw,
    sourceType: 'RECEIPT',
    category: null,
    warnings: raw.confidence === 'LOW' ? ['원본을 확인해주세요.'] : [],
    items: raw.items.map((item) => ({
      ...item,
      category: categories.find((category) => category.categoryId === item.categoryId) || null,
    })),
  }
}
function source(path) {
  const sfc = readFileSync(new URL(path, import.meta.url), 'utf8')
  return {
    sfc,
    script: sfc
      .match(/<script setup>([\s\S]*?)<\/script>/)[1]
      .replace(/^import[\s\S]*?from\s+['"][^'"]+['"]\s*\n/gm, ''),
  }
}
function evaluate(script, dependencies, names) {
  return new Function(...Object.keys(dependencies), script + `\nreturn { ${names} };`)(
    ...Object.values(dependencies),
  )
}
function upload(api) {
  const { script, sfc } = source('../src/views/ExpenseUploadView.vue')
  const routes = []
  const state = evaluate(
    script,
    {
      ref: Vue.ref,
      computed: Vue.computed,
      watch: Vue.watch,
      onMounted() {},
      onUnmounted() {},
      inject: (_, fallback) => fallback,
      useRouter: () => ({ push: async (route) => routes.push(route) }),
      onBeforeRouteLeave() {},
      analyzeExpenseImage: api,
      analysisErrorMessage,
      getExpenseAiStatus: async () => ({ data: { data: { available: true } } }),
    },
    'sourceTypes, sourceType, selectedFile, loading, errorMessage, outputLimited, reuploadGuidance, analysisResult, isLowConfidence, isTransactionBatch, savingCardIndex, setCardSaving, resetCardBatch, savingReview, uploaderKey, aiStatus, statusLoading, aiAvailable, manualRoute, selectSourceType, handleImageSelect, analyzeImage, loadAiStatus, resetAnalysis, registerImageAgain, reuploadAfterLimit, enterAfterLimit, moveToManualInput, cancelExpenseInput',
  )
  return { state, routes, sfc }
}
async function prepare(page) {
  await page.state.loadAiStatus()
  page.state.handleImageSelect({ name: 'fixture.png' })
}
async function html(page) {
  const template = page.sfc.match(/<template>([\s\S]*?)<\/template>\s*<style/)[1]
  const render = new Function(
    'Vue',
    compile(template, { mode: 'function', prefixIdentifiers: true }).code,
  )(Vue)
  const app = Vue.createSSRApp({ setup: () => page.state, render })
  for (const name of ['ArrowRight', 'PenLine']) app.component(name, { render: () => Vue.h('svg') })
  app.component('ImageUploader', { render: () => Vue.h('div', { 'data-uploader': true }) })
  app.component('SnowmanLoading', {
    props: ['message', 'description'],
    render() {
      return Vue.h('div', { role: 'status' }, [this.message, this.description])
    },
  })
  app.component('ExpenseReviewForm', { render: () => Vue.h('div', { 'data-review': true }) })
  app.component('RouterLink', {
    setup:
      (_, { slots }) =>
      () =>
        Vue.h('a', slots.default?.()),
  })
  const context = {}
  return (await renderToString(app, context)) + Object.values(context.teleports || {}).join('')
}
function review(result, saveApi) {
  const saveSource = readFileSync(
    new URL('../src/composables/useExpenseSave.js', import.meta.url),
    'utf8',
  )
    .replace(/^import .*\n/gm, '')
    .replace('export function useExpenseSave', 'function useExpenseSave')
  const useExpenseSave = new Function(
    'computed',
    'ref',
    'createExpense',
    'crypto',
    saveSource + '\nreturn useExpenseSave;',
  )(Vue.computed, Vue.ref, saveApi, webcrypto)
  return evaluate(
    source('../src/components/ExpenseReviewForm.vue').script,
    {
      ref: Vue.ref,
      reactive: Vue.reactive,
      computed: Vue.computed,
      watch: Vue.watch,
      onMounted() {},
      defineProps: () => ({ result, editing: false, busy: false }),
      defineEmits: () => () => {},
      getReviewCategories: async () => ({ data: { data: categories } }),
      useExpenseSave,
      createReview,
      createEmptyItem,
      calculateItemTotal,
      inspectReviewAmounts,
      validateReview,
      buildExpensePayload,
      applyYearToPartialDate,
      updateItemAmount,
      updateItemUnitPrice,
      assignDiscountCategory,
    },
    'form, amountReview, paymentYear, applyPaymentYear, confirmed, canSave, validationErrors, loadCategories, saveExpense, saved, saveError, addItem, updateItemAmount, showItemTotalButton, canFillItemTotal, fillTotalFromItems',
  )
}

test('inconsistent recognized prices are marked for review without being corrected and clear after user edits', () => {
  const form = {
    sourceType: 'RECEIPT',
    totalAmount: '6000',
    items: [{ quantity: '1', unitPrice: '6000', itemAmount: '8000' }],
  }
  const before = JSON.stringify(form)
  let checks = inspectReviewAmounts(form)
  assert.equal(JSON.stringify(form), before)
  assert.equal(checks.difference, 2000n)
  assert.equal(checks.totalNeedsReview, true)
  assert.deepEqual(checks.items[0], {
    arithmeticMismatch: true,
    quantityNeedsReview: true,
    unitPriceNeedsReview: true,
    itemAmountNeedsReview: true,
  })
  form.items[0].itemAmount = '6000'
  checks = inspectReviewAmounts(form)
  assert.equal(checks.hasReviewIssues, false)
  assert.equal(checks.totalNeedsReview, false)
})
test('total mismatch marks every line amount without accusing a quantity or unit price; signed discounts and decimals remain valid', () => {
  const ambiguous = inspectReviewAmounts({
    totalAmount: '6000',
    items: [1, 2].map(() => ({ quantity: '1', unitPrice: '4000', itemAmount: '4000' })),
  })
  assert.equal(ambiguous.sumMismatch, true)
  assert.ok(
    ambiguous.items.every(
      (i) => i.itemAmountNeedsReview && !i.quantityNeedsReview && !i.unitPriceNeedsReview,
    ),
  )
  const valid = inspectReviewAmounts({
    totalAmount: '2',
    items: [
      { quantity: '0.1', unitPrice: '30', itemAmount: '3' },
      { quantity: '1', unitPrice: '-1', itemAmount: '-1' },
    ],
  })
  assert.equal(valid.hasReviewIssues, false)
  assert.equal(
    inspectReviewAmounts({
      totalAmount: '1',
      items: [{ quantity: '0.001', unitPrice: '1', itemAmount: '1' }],
    }).items[0].arithmeticMismatch,
    true,
  )
  const missing = inspectReviewAmounts({
    totalAmount: '',
    items: [{ quantity: '', unitPrice: '', itemAmount: '' }],
  })
  assert.equal(missing.hasReviewIssues, true)
  assert.equal(missing.sumMismatch, false)
})
test('a real net discount remains saveable after confirmation even while arithmetic calls for review', async () => {
  const page = review(response('valid'), async () => ({ data: { data: { expenseId: 1 } } }))
  await page.loadCategories()
  page.form.items = [
    { ...page.form.items[0], quantity: '2', unitPrice: '3000', itemAmount: '5000' },
  ]
  page.form.totalAmount = '5000'
  assert.equal(page.amountReview.value.items[0].arithmeticMismatch, true)
  assert.deepEqual(page.validationErrors.value, [])
  page.confirmed.value = true
  assert.equal(page.canSave.value, true)
})
test('manually added products calculate quantity times price and allow signed discount saves', async () => {
  const sent = []
  const page = review(response('valid'), async (body) => {
    sent.push(body)
    return { data: { data: { expenseId: 1 } } }
  })
  await page.loadCategories()
  page.form.items = []
  page.addItem()
  const item = page.form.items[0]
  Object.assign(item, {
    itemName: '라떼',
    quantity: '2',
    unitPrice: '3000',
    categoryId: '11',
    spendingType: 'VARIABLE',
  })
  page.updateItemAmount(item)
  assert.equal(item.itemAmount, '6000')
  item.quantity = '0.5'
  page.updateItemAmount(item)
  assert.equal(item.itemAmount, '1500')
  item.unitPrice = '4000'
  page.updateItemAmount(item)
  assert.equal(item.itemAmount, '2000')
  page.addItem()
  Object.assign(page.form.items[1], {
    itemName: '쿠폰 할인',
    quantity: '1',
    unitPrice: '500',
    itemAmount: '-500',
    categoryId: '11',
    spendingType: 'VARIABLE',
  })
  page.form.totalAmount = '1500'
  assert.equal(calculateItemTotal(page.form.items), 1500n)
  assert.deepEqual(page.validationErrors.value, [])
  page.confirmed.value = true
  await page.saveExpense()
  assert.equal(sent[0].items[1].itemAmount, -500)
  assert.equal(sent[0].totalAmount, 1500)
  for (const [quantity, price] of [
    ['0.001', '1'],
    ['2', '999999999999999'],
    ['', '3000'],
  ]) {
    Object.assign(item, { quantity, unitPrice: price })
    updateItemAmount(item)
    assert.equal(item.itemAmount, '')
  }
})

test('missing receipt total stays blank while the item sum remains available until actual payment is entered', async () => {
  const result = response('valid')
  result.totalAmount = null
  result.items[0].itemAmount = 11600
  result.items[1].itemAmount = 12500
  const sent = []
  const page = review(result, async (body) => {
    sent.push(body)
    return { data: { data: { expenseId: 1 } } }
  })
  await page.loadCategories()
  assert.equal(page.form.totalAmount, '')
  assert.equal(calculateItemTotal(page.form.items), 24100n)
  page.confirmed.value = true
  assert.equal(page.canSave.value, false)
  await page.saveExpense()
  assert.equal(sent.length, 0)
  page.form.totalAmount = '24100'
  await Vue.nextTick()
  page.confirmed.value = true
  await page.saveExpense()
  assert.equal(sent[0].totalAmount, 24100)
})

test('missing receipt total can be filled explicitly with the signed item sum without saving', async () => {
  let saves = 0
  const result = response('valid')
  result.totalAmount = null
  result.items[0].itemAmount = 5000
  result.items[1].itemAmount = -1000
  const page = review(result, async () => {
    saves++
    return { data: { data: { expenseId: 1 } } }
  })
  await page.loadCategories()
  assert.equal(page.showItemTotalButton.value, true)
  assert.equal(page.canFillItemTotal.value, true)
  assert.equal(page.form.totalAmount, '')
  page.confirmed.value = true
  page.fillTotalFromItems()
  assert.equal(page.form.totalAmount, '4000')
  assert.equal(page.confirmed.value, false)
  assert.equal(saves, 0)
  for (const amounts of [
    ['', '1000'],
    ['0', '0'],
    ['1000', '-2000'],
    ['999999999999999', '1'],
  ]) {
    page.form.items.forEach((item, index) => {
      item.itemAmount = amounts[index]
    })
    assert.equal(page.canFillItemTotal.value, false)
    page.fillTotalFromItems()
    assert.equal(page.form.totalAmount, '4000')
  }
  assert.equal(review(response('valid'), async () => {}).showItemTotalButton.value, false)
  assert.equal(
    review({ ...result, sourceType: 'CARD' }, async () => {}).showItemTotalButton.value,
    false,
  )
  assert.equal(
    review({ ...result, sourceType: 'SMS' }, async () => {}).showItemTotalButton.value,
    false,
  )
})

test('LOW confidence with usable products or payment amount still opens explicit review', async () => {
  const page = upload(async () => ({ data: { data: response('low-confidence') } }))
  await prepare(page)
  await page.state.analyzeImage()
  assert.equal(page.state.isLowConfidence.value, false)
  assert.ok((await html(page)).includes('data-review'))
})

test('LOW confidence with no readable payment renders retry/manual/cancel', async () => {
  const make = () =>
    upload(async () => ({
      data: { data: { ...response('low-confidence'), totalAmount: null, items: [] } },
    }))
  const low = make()
  await prepare(low)
  await low.state.analyzeImage()
  assert.equal(low.state.isLowConfidence.value, true)
  const rendered = await html(low)
  for (const label of ['사진 다시 등록', '수동 입력', '입력 취소'])
    assert.ok(rendered.includes(label))
  assert.ok(!rendered.includes('data-review'))
  low.state.registerImageAgain()
  assert.equal(low.state.analysisResult.value, null)
  assert.equal(low.state.selectedFile.value, null)
  const manual = make()
  await prepare(manual)
  await manual.state.analyzeImage()
  await manual.state.moveToManualInput()
  assert.deepEqual(manual.routes, [{ name: 'expense-manual' }])
  const cancel = make()
  await prepare(cancel)
  await cancel.state.analyzeImage()
  await cancel.state.cancelExpenseInput()
  assert.deepEqual(cancel.routes, ['/'])
})

test('missing fields and mismatching totals block saves through the actual review form', async () => {
  for (const name of ['missing-fields', 'amount-mismatch']) {
    let writes = 0
    const state = review(response(name), async () => {
      writes++
      throw new Error('must not save')
    })
    await state.loadCategories()
    state.confirmed.value = true
    assert.ok(state.validationErrors.value.length > 0, name)
    assert.equal(state.canSave.value, false)
    await state.saveExpense()
    assert.equal(writes, 0)
  }
})

test('output limit discards partial data, blocks repeated calls and offers blank/manual or reupload', async () => {
  let calls = 0
  const make = () =>
    upload(async () => {
      calls++
      throw { response: { status: 502, data: { code: 'AI_OUTPUT_LIMIT' } } }
    })
  const page = make()
  await prepare(page)
  await page.state.analyzeImage()
  assert.equal(page.state.analysisResult.value, null)
  assert.equal(page.state.outputLimited.value, true)
  await page.state.analyzeImage()
  assert.equal(calls, 1)
  assert.match(await html(page), /거래 정보가 출력 한도를 초과해 결과가 잘렸습니다/)
  page.state.enterAfterLimit()
  const blank = page.state.analysisResult.value
  assert.equal(blank.totalAmount, null)
  assert.equal(blank.merchantName, null)
  assert.deepEqual(clone(blank.items), [])
  assert.equal(page.state.selectedFile.value.name, 'fixture.png')
  const manual = review(blank, async () => {
    throw new Error('must not save incomplete data')
  })
  await manual.loadCategories()
  manual.confirmed.value = true
  assert.equal(manual.canSave.value, false)
  const reupload = make()
  await prepare(reupload)
  await reupload.state.analyzeImage()
  reupload.state.reuploadAfterLimit()
  assert.equal(reupload.state.selectedFile.value, null)
  assert.equal(reupload.state.outputLimited.value, false)
  assert.equal(reupload.state.reuploadGuidance.value, true)
})

test('unsupported images show the exact notice, clear the upload and cannot open review or retry the rejected file', async () => {
  let calls = 0
  const page = upload(async () => {
    calls++
    throw { response: { status: 422, data: { code: 'UNSUPPORTED_IMAGE' } } }
  })
  await prepare(page)
  const originalKey = page.state.uploaderKey.value
  await page.state.analyzeImage()
  assert.equal(page.state.errorMessage.value, analysisErrorMessage('UNSUPPORTED_IMAGE', 422))
  assert.equal(page.state.analysisResult.value, null)
  assert.equal(page.state.selectedFile.value, null)
  assert.equal(page.state.loading.value, false)
  assert.equal(page.state.aiAvailable.value, true)
  assert.ok(page.state.uploaderKey.value > originalKey)
  const rendered = await html(page)
  assert.ok(rendered.includes('지원하지 않는 이미지입니다'))
  assert.ok(!rendered.includes('data-review'))
  await page.state.analyzeImage()
  assert.equal(calls, 1)
  page.state.handleImageSelect({ name: 'another-receipt.jpg' })
  assert.equal(page.state.errorMessage.value, '')
})

test('multiple documents require a new single-payment image and never open review', async () => {
  let calls = 0
  const page = upload(async () => {
    calls++
    if (calls === 1) throw { response: { status: 422, data: { code: 'MULTIPLE_DOCUMENTS' } } }
    return { data: { data: response('valid') } }
  })
  await prepare(page)
  await page.state.analyzeImage()
  const notice =
    '선택한 방식으로 처리할 수 없는 여러 문서가 있습니다. 영수증은 한 장씩, 카드 내역·결제 문자는 해당 유형으로 올려주세요.'
  assert.equal(page.state.errorMessage.value, notice)
  assert.equal(page.state.analysisResult.value, null)
  assert.equal(page.state.selectedFile.value, null)
  assert.equal(page.state.loading.value, false)
  assert.equal(page.state.aiAvailable.value, true)
  const rendered = await html(page)
  assert.ok(rendered.includes(notice))
  assert.ok(!rendered.includes('data-review'))
  await page.state.analyzeImage()
  assert.equal(calls, 1)
  page.state.handleImageSelect({ name: 'single-receipt.jpg' })
  await page.state.analyzeImage()
  assert.equal(calls, 2)
  assert.equal(page.state.analysisResult.value.totalAmount, 5000)
})

test('foreign and uncertain currencies share the won-image notice for receipt card and SMS', async () => {
  for (const sourceType of ['RECEIPT', 'CARD', 'SMS']) {
    for (const code of ['UNSUPPORTED_CURRENCY', 'CURRENCY_UNCERTAIN']) {
      let calls = 0
      const page = upload(async () => {
        calls++
        throw { response: { status: 422, data: { code } } }
      })
      await prepare(page)
      page.state.selectSourceType(sourceType)
      await page.state.analyzeImage()
      const notice =
        code === 'UNSUPPORTED_CURRENCY'
          ? '외화로 표시된 거래는 지원하지 않습니다. 글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.'
          : '거래 금액의 통화를 확인할 수 없습니다. 글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.'
      assert.equal(page.state.errorMessage.value, notice)
      assert.equal(page.state.selectedFile.value, null)
      assert.equal(page.state.analysisResult.value, null)
      assert.equal(page.state.loading.value, false)
      assert.equal(page.state.aiAvailable.value, true)
      const rendered = await html(page)
      assert.ok(rendered.includes(notice))
      assert.ok(
        rendered.includes('글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.'),
      )
      assert.ok(!rendered.includes('영어 영수증은 지원하지 않습니다'))
      assert.ok(!rendered.includes('개인정보는 가린'))
      assert.ok(!rendered.includes('data-review'))
      await page.state.analyzeImage()
      assert.equal(calls, 1)
    }
  }
})

test('multiple card transactions render individual review forms and preserve batch state while saving', async () => {
  const transactions = [5000, 9000].map((amount, index) => ({
    sourceType: 'CARD',
    merchantName: `카드 상점 ${index + 1}`,
    spentAt: '2024-02-03T12:30:00',
    totalAmount: amount,
    items: [],
    category: categories[0],
    confidence: 'HIGH',
    warnings: [],
  }))
  const page = upload(async () => ({
    data: { data: { sourceType: 'CARD', confidence: 'MEDIUM', transactions } },
  }))
  await prepare(page)
  page.state.selectSourceType('CARD')
  await page.state.analyzeImage()
  assert.equal(page.state.isTransactionBatch.value, true)
  const rendered = await html(page)
  assert.ok(rendered.includes('카드 거래 2건'))
  assert.equal((rendered.match(/data-review/g) || []).length, 2)
  page.state.setCardSaving(0, true)
  page.state.resetAnalysis()
  assert.equal(page.state.analysisResult.value.transactions.length, 2)
  assert.equal(page.state.savingCardIndex.value, 0)
  page.state.setCardSaving(0, false)
  page.state.resetAnalysis()
  assert.equal(page.state.analysisResult.value, null)
  assert.equal(page.state.savingCardIndex.value, null)

  const sent = []
  const reviewApi = async (body, key) => {
    sent.push({ body, key })
    return { status: 201, data: { success: true, data: { expenseId: sent.length } } }
  }
  for (const transaction of transactions) {
    const state = review(transaction, reviewApi)
    await state.loadCategories()
    state.confirmed.value = true
    await state.saveExpense()
    await state.saveExpense()
    assert.equal(state.saved.value, true)
  }
  assert.equal(sent.length, 2)
  assert.notEqual(sent[0].key, sent[1].key)
  assert.deepEqual(
    sent.map(({ body }) => Number(body.totalAmount)),
    [5000, 9000],
  )
})

test('manual correction of legacy yearless dates remains available', async () => {
  const transaction = {
    sourceType: 'CARD',
    merchantName: '11번가-SK PAY',
    totalAmount: 20380,
    spentAt: null,
    items: [],
    category: categories[0],
    confidence: 'LOW',
    warnings: [],
    cardReviewInfo: { partialSpentAt: '12-11T15:01:00', clippedTransactionCount: 1 },
  }
  const page = upload(async () => ({ data: { data: transaction } }))
  await prepare(page)
  await page.state.analyzeImage()
  assert.equal(page.state.isLowConfidence.value, false)
  assert.ok((await html(page)).includes('data-review'))
  const sent = []
  const state = review(transaction, async (body) => {
    sent.push(body)
    return { status: 201, data: { success: true, data: { expenseId: 11 } } }
  })
  await state.loadCategories()
  state.confirmed.value = true
  assert.equal(state.form.spentAt, '')
  assert.equal(state.canSave.value, false)
  await state.saveExpense()
  assert.equal(sent.length, 0)
  state.paymentYear.value = '2024'
  state.applyPaymentYear()
  assert.equal(state.form.spentAt, '2024-12-11T15:01:00')
  state.confirmed.value = true
  assert.equal(state.canSave.value, true)
  await state.saveExpense()
  assert.equal(sent[0].spentAt, '2024-12-11T15:01:00')
  assert.equal(applyYearToPartialDate('02-29T12:00:00', '2023'), '')
  assert.equal(applyYearToPartialDate('02-29T12:00:00', '2024'), '2024-02-29T12:00:00')
  assert.equal(applyYearToPartialDate('12-11', '2024'), '')

  const batch = upload(async () => ({
    data: {
      data: {
        sourceType: 'CARD',
        confidence: 'MEDIUM',
        transactions: [transaction, transaction],
        cardReviewInfo: { clippedTransactionCount: 1 },
      },
    },
  }))
  await prepare(batch)
  await batch.state.analyzeImage()
  assert.ok((await html(batch)).includes('화면에서 잘린 거래 1건은 제외했습니다.'))
})

test('server-completed datetime is prefilled and can be saved after review while retaining original text', async () => {
  const transaction = {
    sourceType: 'CARD',
    merchantName: '할리스커피',
    totalAmount: 4100,
    spentAt: '2024-12-08T12:52:00',
    items: [],
    category: categories[0],
    confidence: 'LOW',
    warnings: [],
    cardReviewInfo: {
      partialSpentAt: '12-08T12:52:00',
      clippedTransactionCount: 0,
      dateDefaulted: true,
      originalSpentAt: '12.08 12:52',
    },
  }
  const page = upload(async () => ({ data: { data: transaction } }))
  await prepare(page)
  await page.state.analyzeImage()
  assert.equal(page.state.isLowConfidence.value, false)
  assert.ok((await html(page)).includes('data-review'))
  const sent = []
  const state = review(transaction, async (body) => {
    sent.push(body)
    return { status: 201, data: { success: true, data: { expenseId: 21 } } }
  })
  await state.loadCategories()
  assert.equal(state.form.spentAt, '2024-12-08T12:52:00')
  assert.equal(state.paymentYear.value, '2024')
  assert.equal(state.canSave.value, false)
  state.confirmed.value = true
  assert.equal(state.canSave.value, true)
  await state.saveExpense()
  assert.equal(sent[0].spentAt, '2024-12-08T12:52:00')
  assert.equal(transaction.cardReviewInfo.originalSpentAt, '12.08 12:52')
})

test('all five visible card transactions render with no highlighted-row filtering', async () => {
  const raw = fixture('card-history-five')
  const transactions = raw.transactions.map((item) => ({
    sourceType: 'CARD',
    merchantName: item.m,
    spentAt: null,
    totalAmount: item.a,
    items: [],
    category: categories[0],
    confidence: item.f,
    warnings: [],
    cardReviewInfo: { partialSpentAt: item.d, clippedTransactionCount: 0 },
  }))
  const page = upload(async () => ({
    data: {
      data: {
        sourceType: 'CARD',
        confidence: 'MEDIUM',
        transactions,
        cardReviewInfo: { clippedTransactionCount: raw.clippedTransactionCount },
      },
    },
  }))
  await prepare(page)
  page.state.selectSourceType('CARD')
  await page.state.analyzeImage()
  const rendered = await html(page)
  assert.ok(rendered.includes('카드 거래 5건'))
  assert.equal((rendered.match(/data-review/g) || []).length, 5)
  assert.ok(rendered.includes('화면에서 잘린 거래 1건은 제외했습니다.'))
  assert.deepEqual(
    page.state.analysisResult.value.transactions.map((item) => item.totalAmount),
    [20380, 25000, 4100, 45000, 230000],
  )
  for (const transaction of transactions) {
    const state = review(transaction, async () => {
      throw new Error('must not save before year review')
    })
    await state.loadCategories()
    state.confirmed.value = true
    assert.equal(state.canSave.value, false)
  }
})

test('card review renders every returned transaction for varying counts including more than ten', async () => {
  for (const count of [3, 6, 12]) {
    const transactions = Array.from({ length: count }, (_, index) => ({
      sourceType: 'CARD',
      merchantName: `상점 ${index}`,
      spentAt: '2024-12-11T15:01:00',
      totalAmount: 1000 + index,
      items: [],
      category: categories[0],
      confidence: 'HIGH',
      warnings: [],
    }))
    const page = upload(async () => ({
      data: { data: { sourceType: 'CARD', confidence: 'MEDIUM', transactions } },
    }))
    await prepare(page)
    await page.state.analyzeImage()
    const rendered = await html(page)
    assert.ok(rendered.includes(`카드 거래 ${count}건`))
    assert.equal((rendered.match(/data-review/g) || []).length, count)
    assert.ok(rendered.includes('강조 표시와 관계없이 화면에 온전히 보이는 거래를 모두 인식'))
    assert.ok(!rendered.includes('최대 10건'))
  }
})

test('recognized card rows remain reviewable with a clear warning when coverage is uncertain', async () => {
  const raw = fixture('card-history-five')
  const transactions = raw.transactions.map((item) => ({
    sourceType: 'CARD',
    merchantName: item.m,
    spentAt: null,
    totalAmount: item.a,
    items: [],
    category: categories[0],
    confidence: 'LOW',
    warnings: [],
    cardReviewInfo: { partialSpentAt: item.d, clippedTransactionCount: 0, coverageUncertain: true },
  }))
  const page = upload(async () => ({
    data: {
      data: {
        sourceType: 'CARD',
        confidence: 'MEDIUM',
        transactions,
        cardReviewInfo: { clippedTransactionCount: 1, coverageUncertain: true },
      },
    },
  }))
  await prepare(page)
  await page.state.analyzeImage()
  const rendered = await html(page)
  assert.equal((rendered.match(/data-review/g) || []).length, 5)
  assert.ok(rendered.includes('전체 거래가 인식되었는지 확인하지 못했습니다.'))
  assert.ok(rendered.includes('누락 여부를 확인한 뒤 저장해주세요.'))
  assert.ok(rendered.includes('화면에서 잘린 거래 1건은 제외했습니다.'))
  assert.equal(page.state.analysisResult.value.transactions.length, 5)
})

test('multiple payment SMS messages render separate reviews and save each approval only once', async () => {
  const raw = fixture('sms-multiple-payments')
  const transactions = raw.transactions.map((item) => ({
    sourceType: 'SMS',
    merchantName: item.m,
    spentAt: item.d.startsWith('2014') ? item.d : `2024-${item.d}`,
    totalAmount: item.a,
    confidence: item.f,
    items: [],
    category: categories[0],
    warnings: [],
  }))
  const page = upload(async () => ({
    data: {
      data: {
        sourceType: 'SMS',
        confidence: 'MEDIUM',
        transactions,
        cardReviewInfo: { ignoredMessageCount: 1, clippedTransactionCount: 0 },
      },
    },
  }))
  await prepare(page)
  page.state.selectSourceType('SMS')
  await page.state.analyzeImage()
  assert.equal(page.state.isTransactionBatch.value, true)
  const rendered = await html(page)
  assert.ok(rendered.includes('결제 문자 거래 3건'))
  assert.equal((rendered.match(/data-review/g) || []).length, 3)
  assert.ok(rendered.includes('결제 승인이 아닌 안내 문자 1건은 제외했습니다.'))
  page.state.setCardSaving(0, true)
  page.state.resetAnalysis()
  assert.equal(page.state.analysisResult.value.transactions.length, 3)
  page.state.setCardSaving(0, false)
  const sent = []
  for (const transaction of transactions) {
    const state = review(transaction, async (body, key) => {
      sent.push({ body, key })
      return { status: 201, data: { success: true, data: { expenseId: sent.length } } }
    })
    await state.loadCategories()
    state.confirmed.value = true
    await state.saveExpense()
    await state.saveExpense()
  }
  assert.equal(sent.length, 3)
  assert.equal(new Set(sent.map(({ key }) => key)).size, 3)
  assert.deepEqual(
    sent.map(({ body }) => body.sourceType),
    ['SMS', 'SMS', 'SMS'],
  )
  assert.deepEqual(
    sent.map(({ body }) => Number(body.totalAmount)),
    [10700, 21770, 43750],
  )
})

test('card batch errors clear all partial results and request a smaller image', async () => {
  for (const code of [
    'CARD_ANALYSIS_INCOMPLETE',
    'CARD_NO_COMPLETE_TRANSACTIONS',
    'SMS_ANALYSIS_INCOMPLETE',
    'SMS_NO_COMPLETE_TRANSACTIONS',
    'NON_PAYMENT_SMS',
  ]) {
    const page = upload(async () => {
      throw { response: { status: 422, data: { code, message: '카드 내역을 나누어 올려주세요.' } } }
    })
    await prepare(page)
    await page.state.analyzeImage()
    assert.equal(page.state.analysisResult.value, null)
    assert.equal(page.state.selectedFile.value, null)
    assert.equal(page.state.errorMessage.value, '카드 내역을 나누어 올려주세요.')
    assert.ok(!(await html(page)).includes('data-review'))
  }
})

test('USD cause from the server is shown without being overwritten by a generic or lost-card notice', async () => {
  const notice =
    '달러(USD)로 표시된 거래는 지원하지 않습니다. 글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.'
  const page = upload(async () => {
    throw { response: { status: 422, data: { code: 'UNSUPPORTED_CURRENCY', message: notice } } }
  })
  await prepare(page)
  page.state.selectSourceType('SMS')
  await page.state.analyzeImage()
  assert.equal(page.state.errorMessage.value, notice)
  const rendered = await html(page)
  assert.ok(rendered.includes('달러(USD)'))
  assert.ok(!page.state.errorMessage.value.includes('분실 접수'))
  assert.ok(!rendered.includes('data-review'))
  assert.equal(page.state.selectedFile.value, null)
})

test('analysis failures explain distinct causes without blaming image quality for response or network errors', () => {
  const cases = [
    ['CURRENCY_UNCERTAIN', '통화를 확인'],
    ['IMAGE_UNREADABLE', '선명하게 읽지'],
    ['NON_PAYMENT_SMS', '분실 접수'],
    ['SMS_PAYMENT_UNCONFIRMED', '문자인지 확인'],
    ['SOURCE_TYPE_MISMATCH', '등록 방식'],
    ['UNSUPPORTED_IMAGE', '거래 정보가 있는'],
    ['INVALID_AI_RESPONSE', '응답의 형식'],
    ['AI_REQUEST_FAILED', '통신'],
    ['AI_OUTPUT_LIMIT', '출력 한도'],
    ['MULTIPLE_DOCUMENTS', '여러 문서'],
  ]
  for (const [code, keyword] of cases) assert.ok(analysisErrorMessage(code, 422).includes(keyword))
  assert.ok(!analysisErrorMessage('INVALID_AI_RESPONSE', 502).includes('선명'))
  assert.ok(!analysisErrorMessage('AI_REQUEST_FAILED', 502).includes('분실'))
  assert.ok(analysisErrorMessage(null, 401).includes('로그인'))
  assert.ok(analysisErrorMessage(null, 413).includes('10MB'))
})

test('transport failures release loading and retry only on explicit action', async () => {
  for (const failure of [
    new Error('fixture offline'),
    { response: { status: 502, data: { code: 'AI_REQUEST_FAILED' } } },
  ]) {
    let calls = 0
    const page = upload(async () => {
      calls++
      if (calls === 1) throw failure
      return { data: { data: response('valid') } }
    })
    await prepare(page)
    await page.state.analyzeImage()
    assert.equal(calls, 1)
    assert.equal(page.state.loading.value, false)
    assert.equal(page.state.analysisResult.value, null)
    assert.ok(page.state.errorMessage.value)
    await page.state.analyzeImage()
    assert.equal(calls, 2)
    assert.equal(page.state.analysisResult.value.totalAmount, 5000)
  }
})

test('won review preserves names quantities and amounts without exchange metadata', async () => {
  const converted = response('valid')
  converted.merchantName = 'Original Shop'
  converted.totalAmount = 7150
  converted.items[0] = {
    ...converted.items[0],
    itemName: 'Milk',
    unitPrice: 1625,
    itemAmount: 3250,
  }
  converted.items[1] = {
    ...converted.items[1],
    itemName: 'Fruit',
    unitPrice: 3900,
    itemAmount: 3900,
  }
  converted.currencyConversion = null
  const sent = []
  const state = review(converted, async (body) => {
    sent.push(body)
    return { data: { data: { expenseId: 1 } } }
  })
  await state.loadCategories()
  state.confirmed.value = true
  assert.equal(state.canSave.value, true)
  await state.saveExpense()
  assert.equal(sent.length, 1)
  assert.equal(Number(sent[0].totalAmount), 7150)
  assert.equal(sent[0].merchantName, 'Original Shop')
  assert.equal(sent[0].items[0].itemName, 'Milk')
  assert.equal(Number(sent[0].items[0].quantity), 2)
  assert.equal(Number(sent[0].items[0].itemAmount), 3250)
  assert.equal('currencyConversion' in sent[0], false)
})

test('sample analysis flows through review and the save composable using only corrected values', async () => {
  const page = upload(async () => ({ data: { data: response('valid') } }))
  await prepare(page)
  await page.state.analyzeImage()
  const original = clone(page.state.analysisResult.value)
  const sent = []
  const state = review(page.state.analysisResult.value, async (body, key) => {
    sent.push({ body, key })
    return { status: 201, data: { success: true, data: { expenseId: 321 } } }
  })
  await state.loadCategories()
  const expected = fixture('reviewed-expense')
  Object.assign(state.form, createReview(expected))
  await Vue.nextTick()
  assert.equal(state.canSave.value, false)
  state.confirmed.value = true
  assert.equal(state.canSave.value, true)
  await state.saveExpense()
  assert.equal(sent.length, 1)
  assert.deepEqual(sent[0].body, expected)
  assert.match(sent[0].key, /^[0-9a-f-]{36}$/)
  assert.equal(state.saved.value, true)
  await state.saveExpense()
  assert.equal(sent.length, 1)
  assert.deepEqual(clone(page.state.analysisResult.value), original)
})
