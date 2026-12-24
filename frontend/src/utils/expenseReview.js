// 소비 유형 유효값
const SPENDING_TYPES = ['FIXED', 'VARIABLE']

// 검수 화면과 수기 입력의 공통 저장 형식
const SOURCE_TYPES = ['RECEIPT', 'CARD', 'SMS', 'MANUAL']

// null 값을 빈 문자열로 변환
const asInput = (value) => {
  return value === null || value === undefined ? '' : String(value)
}

// Only combine an explicitly entered year with the printed month/day/time.
export const applyYearToPartialDate = (partial, year) => {
  if (
    !/^\d{4}$/.test(String(year)) ||
    Number(year) < 1000 ||
    !/^\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(partial || '')
  )
    return ''
  const text = `${year}-${partial}`
  const date = new Date(text + 'Z')
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 19) === text ? text : ''
}

// ============================================
// 1. AI 분석 결과를 수정용 데이터로 변환
// ============================================

export const createReview = (result) => {
  return {
    sourceType: result.sourceType,

    merchantName: asInput(result.merchantName),

    spentAt: asInput(result.spentAt),

    totalAmount: asInput(result.totalAmount),

    categoryId: asInput(result.category?.categoryId),

    spendingType: result.category?.spendingType || '',

    items: (result.items || []).map((item) => ({
      itemName: asInput(item.itemName),

      quantity: asInput(item.quantity),

      unitPrice: asInput(item.unitPrice),

      itemAmount: asInput(item.itemAmount),

      categoryId: asInput(item.category?.categoryId),

      spendingType: item.category?.spendingType || '',
    })),
  }
}

// ============================================
// 2. 새로운 상품 입력 데이터
// ============================================

export const createEmptyItem = () => ({
  itemName: '',

  quantity: '1',

  unitPrice: '',

  itemAmount: '',

  categoryId: '',

  spendingType: '',
})

// ============================================
// 3. 원화 정수 금액 변환 및 검증
// ============================================

const parseMoney = (value, signed = false) => {
  const text = String(value ?? '').trim()

  // 빈 값, 소수, 음수, 지수표기법 제한
  if (!(signed ? /^-?\d+$/ : /^\d+$/).test(text)) {
    return null
  }

  const amount = Number(text)

  // JavaScript에서 정확하게 표현 가능한 정수만 허용
  if (!Number.isSafeInteger(amount) || Math.abs(amount) > 999_999_999_999_999) {
    return null
  }

  return amount
}

// ============================================
// 4. 상품 수량 검증
// DECIMAL(12,3) 기준
// ============================================

const parseQuantity = (value) => {
  const text = String(value ?? '').trim()

  // 정수 최대 9자리, 소수 최대 3자리
  if (!/^\d{1,9}(\.\d{1,3})?$/.test(text)) {
    return null
  }

  const quantity = Number(text)

  if (!Number.isFinite(quantity) || quantity <= 0) {
    return null
  }

  return quantity
}

// ============================================
// 5. 거래 일시 정규화
// ============================================

const normalizeDateTime = (value) => {
  let text = String(value ?? '').trim()

  // datetime-local이 초 없이 반환하는 경우
  if (/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(text)) {
    text += ':00'
  }

  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(text)) {
    return null
  }

  // MySQL DATETIME 지원 범위 고려
  if (Number(text.slice(0, 4)) < 1000) {
    return null
  }

  // 달력상 존재하는 날짜인지 확인
  // UTC는 날짜 유효성 검사에만 사용
  const date = new Date(text + 'Z')

  if (Number.isNaN(date.getTime())) {
    return null
  }

  if (date.toISOString().slice(0, 19) !== text) {
    return null
  }

  // 서버와 동일하게 한국 시간 기준 미래 결제를 차단한다.
  if (date.getTime() > Date.now() + 9 * 60 * 60 * 1000) {
    return null
  }

  // 실제 전송 시에는 한국 거래의 로컬 시간을 유지
  return text
}

// ============================================
// 6. 카테고리 선택 유효성 검사
// ============================================

const isValidCategory = (categoryId, categories) => {
  const id = Number(categoryId)

  if (!Number.isSafeInteger(id) || id <= 0) {
    return false
  }

  return categories.some((category) => String(category.categoryId) === String(categoryId))
}

// ============================================
// 7. 상품별 금액 합계 계산
// ============================================

export const calculateItemTotal = (items) => {
  let total = 0n

  for (const item of items) {
    const amount = parseMoney(item.itemAmount, true)

    if (amount === null) {
      return null
    }

    total += BigInt(amount)
  }

  return total
}

// Arithmetic is a review signal, never a reason to guess or rewrite a recognized price.
export const inspectReviewAmounts = (form) => {
  const total = parseMoney(form.totalAmount)
  const sum = form.items.length ? calculateItemTotal(form.items) : null
  const sumMismatch = total !== null && sum !== null && sum !== BigInt(total)
  const difference = sumMismatch ? sum - BigInt(total) : 0n
  const items = form.items.map((item) => {
    const quantity = parseQuantity(item.quantity)
    const price = parseMoney(item.unitPrice, true)
    const amount = parseMoney(item.itemAmount, true)
    let arithmeticMismatch = false
    // Standalone discounts are intentionally signed; do not flag their minus sign as an error.
    if (quantity !== null && price !== null && amount !== null) {
      const [whole, fraction = ''] = String(item.quantity).trim().split('.')
      const scaledQuantity = BigInt(whole) * 1000n + BigInt(fraction.padEnd(3, '0'))
      arithmeticMismatch = scaledQuantity * BigInt(price) !== BigInt(amount) * 1000n
    }
    return {
      arithmeticMismatch,
      quantityNeedsReview: quantity === null || arithmeticMismatch,
      unitPriceNeedsReview: price === null || arithmeticMismatch,
      // A sum mismatch cannot identify the erroneous product; all line amounts are review candidates.
      itemAmountNeedsReview: amount === null || arithmeticMismatch || sumMismatch,
    }
  })
  return {
    sumMismatch,
    difference: difference < 0n ? -difference : difference,
    totalNeedsReview: total === null || sumMismatch,
    items,
    hasReviewIssues:
      total === null ||
      sumMismatch ||
      items.some(
        (item) =>
          item.quantityNeedsReview || item.unitPriceNeedsReview || item.itemAmountNeedsReview,
      ),
  }
}

// ============================================
// 8. 전체 입력값 유효성 검사
// ============================================

export const validateReview = (form, categories) => {
  const errors = []

  // 거래 등록 방식 검증
  if (!SOURCE_TYPES.includes(form.sourceType)) {
    errors.push('올바르지 않은 지출 등록 방식입니다.')
  }

  // 상호명 검증
  const merchantName = form.merchantName.trim()

  if (!merchantName || merchantName.length > 150) {
    errors.push('상호명을 1~150자 이내로 입력해주세요.')
  }

  // 결제 일시 검증
  if (!normalizeDateTime(form.spentAt)) {
    errors.push('올바른 결제 일시를 입력해주세요.')
  }

  // 총 결제 금액 검증
  const totalAmount = parseMoney(form.totalAmount)

  if (totalAmount === null || totalAmount <= 0) {
    errors.push('총 결제 금액은 1원 이상의 정수로 입력해주세요.')
  }

  // 상품 정보가 없는 경우
  if (form.items.length === 0) {
    if (!isValidCategory(form.categoryId, categories)) {
      errors.push('거래 카테고리를 선택해주세요.')
    }

    if (!SPENDING_TYPES.includes(form.spendingType)) {
      errors.push('거래의 고정 또는 변동 지출을 선택해주세요.')
    }
  }

  if (form.items.length > 200) {
    errors.push('상품은 최대 200개까지 등록할 수 있습니다.')
  }
  if (form.items.length && form.sourceType !== 'RECEIPT') {
    errors.push('상품은 영수증에만 등록할 수 있습니다.')
  }

  // 상품별 정보가 존재하는 경우
  form.items.forEach((item, index) => {
    const label = `상품 ${index + 1}`

    // 상품명
    if (!item.itemName.trim() || item.itemName.trim().length > 200) {
      errors.push(`${label}: 상품명을 1~200자 이내로 입력해주세요.`)
    }

    // 상품 수량
    if (parseQuantity(item.quantity) === null) {
      errors.push(`${label}: 올바른 수량을 입력해주세요.`)
    }

    // 상품 단가
    if (parseMoney(item.unitPrice, true) === null) {
      errors.push(`${label}: 단가를 원 단위 정수로 입력해주세요. 할인은 음수로 입력할 수 있습니다.`)
    }

    // 실제 상품 결제 금액
    if (parseMoney(item.itemAmount, true) === null) {
      errors.push(
        `${label}: 결제금액은 원 단위 정수로 입력해주세요. 할인은 음수로 입력할 수 있습니다.`,
      )
    }

    // 상품 카테고리
    if (!isValidCategory(item.categoryId, categories)) {
      errors.push(`${label}: 카테고리를 선택해주세요.`)
    }

    // 상품 소비 유형
    if (!SPENDING_TYPES.includes(item.spendingType)) {
      errors.push(`${label}: 소비 유형을 선택해주세요.`)
    }
  })

  // 상품별 결제 금액 합계 검증
  if (form.items.length > 0) {
    const itemTotal = calculateItemTotal(form.items)

    if (itemTotal !== null && totalAmount !== null && itemTotal !== BigInt(totalAmount)) {
      errors.push('상품별 결제금액의 합계와 ' + '총 결제 금액이 일치해야 합니다.')
    }
  }

  return errors
}

// ============================================
// 9. 최종 저장 요청 JSON 생성
// ============================================

const toCategory = ({ categoryId, spendingType }) => ({
  categoryId: Number(categoryId),
  spendingType,
})

export const buildExpensePayload = (form, categories, confirmed) => {
  if (confirmed !== true) throw new Error('지출 내용을 확인해주세요.')
  const errors = validateReview(form, categories)

  if (errors.length > 0) {
    throw new Error(errors[0])
  }

  const hasItems = form.items.length > 0

  return {
    confirmed,
    merchantName: form.merchantName.trim(),

    spentAt: normalizeDateTime(form.spentAt),

    totalAmount: parseMoney(form.totalAmount),

    transactionType: 'PAYMENT',

    sourceType: form.sourceType,

    // 상품 정보가 있으면 거래 단위 분류 사용하지 않음
    category: hasItems ? null : toCategory(form),

    items: form.items.map((item) => ({
      itemName: item.itemName.trim(),

      quantity: parseQuantity(item.quantity),

      unitPrice: parseMoney(item.unitPrice, true),

      itemAmount: parseMoney(item.itemAmount, true),

      category: toCategory(item),
    })),
  }
}

// Run only on quantity/price input, preserving AI amounts and later manual discounts.
export const updateItemAmount = (item) => {
  const quantity = parseQuantity(item.quantity)
  const price = parseMoney(item.unitPrice, true)
  if (quantity === null || price === null) {
    item.itemAmount = ''
    return
  }
  const [whole, fraction = ''] = String(item.quantity).trim().split('.')
  const scaledQuantity = BigInt(whole) * 1000n + BigInt(fraction.padEnd(3, '0'))
  const product = scaledQuantity * BigInt(price)
  item.itemAmount =
    product % 1000n === 0n &&
    product / 1000n <= 999_999_999_999_999n &&
    product / 1000n >= -999_999_999_999_999n
      ? String(product / 1000n)
      : ''
}

// The edited paid amount is authoritative. Keep quantity when an integer unit
// price is possible; otherwise keep unit price when a valid 3-decimal quantity exists.
export const updateItemUnitPrice = (item) => {
  const amount = parseMoney(item.itemAmount, true)
  const quantity = parseQuantity(item.quantity)
  if (amount === null || quantity === null) return
  const scaled = BigInt(Math.round(quantity * 1000))
  const numerator = BigInt(amount) * 1000n
  if (numerator % scaled === 0n) {
    item.unitPrice = String(numerator / scaled)
    return
  }
  const originalPrice = parseMoney(item.unitPrice, true)
  const price = originalPrice === null ? null : Math.sign(amount) * Math.abs(originalPrice)
  if (price !== null && price !== 0 && numerator % BigInt(price) === 0n) {
    const next = Number(numerator / BigInt(price)) / 1000
    if (parseQuantity(String(next)) !== null) {
      item.unitPrice = String(price)
      item.quantity = String(next)
      return
    }
  }
  // Do not round money or fabricate a quantity when exact division is impossible.
  item.unitPrice = ''
}

export const assignDiscountCategory = (item, categories) => {
  if (!(Number(item.itemAmount) < 0 || Number(item.unitPrice) < 0)) return
  const discount = categories.find((c) => c.parentName === '할인' && c.categoryName === '할인')
  if (!discount) return
  item.categoryId = String(discount.categoryId)
  item.spendingType = 'VARIABLE'
}
