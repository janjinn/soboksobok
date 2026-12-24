<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'

import { getReviewCategories } from '@/api/expenseAnalysis'
import { useExpenseSave } from '@/composables/useExpenseSave'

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
} from '@/utils/expenseReview'

// 부모 컴포넌트에서 AI 분석 결과 전달받기
const props = defineProps({
  editing: Boolean,
  batch: Boolean,
  busy: Boolean,
  result: {
    type: Object,
    required: true,
  },
})

// 부모 컴포넌트와 상태 공유
const emit = defineEmits(['reset', 'saving-change', 'update', 'dirty'])

// AI 원본과 분리된 사용자 수정 데이터
const form = reactive(createReview(props.result))
const paymentYear = ref(props.result.spentAt?.slice(0, 4) || '')
function applyPaymentYear() {
  form.spentAt = applyYearToPartialDate(
    props.result.cardReviewInfo?.partialSpentAt,
    paymentYear.value,
  )
}

// 카테고리 관련 상태
const categories = ref([])
const categoryLoading = ref(true)
const categoryError = ref('')
function onPriceQuantityInput(item) {
  updateItemAmount(item)
  assignDiscountCategory(item, categories.value)
}
function onItemAmountInput(item) {
  updateItemUnitPrice(item)
  assignDiscountCategory(item, categories.value)
}
function onItemCategoryChange(item) {
  applyCategory(item)
  assignDiscountCategory(item, categories.value)
}

// 지출 저장 관련 상태
const confirmed = ref(false)
const { saving, saved, saveError, saveUncertain, submit } = useExpenseSave()
watch(
  [saving, saveUncertain],
  ([pending, uncertain]) => {
    emit('saving-change', pending || uncertain)
  },
  { flush: 'sync' },
)

// ============================================
// 상품별 금액 합계 실시간 계산
// ============================================

const itemTotal = computed(() => {
  return calculateItemTotal(form.items)
})
const amountReview = computed(() => inspectReviewAmounts(form))

const showItemTotalButton = computed(
  () =>
    !props.editing &&
    !saved.value &&
    props.result.sourceType === 'RECEIPT' &&
    props.result.totalAmount == null,
)
const canFillItemTotal = computed(
  () =>
    showItemTotalButton.value &&
    !props.busy &&
    !saving.value &&
    !saveUncertain.value &&
    form.items.length > 0 &&
    itemTotal.value !== null &&
    itemTotal.value > 0n &&
    itemTotal.value <= 999_999_999_999_999n,
)
const fillTotalFromItems = () => {
  if (!canFillItemTotal.value) return
  form.totalAmount = String(itemTotal.value)
  confirmed.value = false
}

// ============================================
// 입력값 실시간 검증
// ============================================

const validationErrors = computed(() => {
  if (categoryLoading.value || categoryError.value) {
    return []
  }

  return validateReview(form, categories.value)
})

// ============================================
// 저장 가능 조건
// ============================================

const canSave = computed(() => {
  return (
    !categoryLoading.value &&
    !categoryError.value &&
    categories.value.length > 0 &&
    !saving.value &&
    !saved.value &&
    (props.editing || confirmed.value) &&
    !props.busy &&
    validationErrors.value.length === 0
  )
})

// 사용자가 확인 이후 데이터를 수정하면
// 다시 확인하도록 체크박스 초기화
watch(
  form,
  () => {
    if (props.editing) emit('dirty')
    confirmed.value = false

    if (!saveUncertain.value) {
      saveError.value = ''
    }
  },
  {
    deep: true,
  },
)

// ============================================
// 카테고리 목록 조회
// ============================================

const loadCategories = async () => {
  if (saving.value || saved.value) return

  categoryLoading.value = true
  categoryError.value = ''

  try {
    const response = await getReviewCategories()

    const data = response.data.data

    if (!Array.isArray(data) || data.length === 0) {
      categoryError.value = '사용할 수 있는 카테고리가 없습니다.'

      categories.value = []

      return
    }

    categories.value = data
    form.items.forEach((item) => assignDiscountCategory(item, data))
  } catch (error) {
    categories.value = []

    categoryError.value = error.response?.data?.message || '카테고리 목록을 불러오지 못했습니다.'
  } finally {
    categoryLoading.value = false
  }
}

// ============================================
// 카테고리 변경
// ============================================

const applyCategory = (target) => {
  const selected = categories.value.find(
    (category) => String(category.categoryId) === String(target.categoryId),
  )

  // 선택한 카테고리의 기본 소비 유형 적용
  target.spendingType = selected?.spendingType || ''
}

// ============================================
// 상품 추가 및 삭제
// ============================================

const addItem = () => {
  if (saving.value || saved.value) return

  form.items.push(createEmptyItem())
}

const removeItem = (index) => {
  if (saving.value || saved.value) return

  form.items.splice(index, 1)

  // 마지막 상품을 삭제하면 거래 단위 분류로 전환
  if (form.items.length === 0) {
    form.categoryId = ''

    form.spendingType = ''
  }
}

// ============================================
// 금액 표시
// ============================================

const formatMoney = (amount) => {
  if (amount === null || amount === undefined) {
    return '확인 필요'
  }

  return amount.toLocaleString('ko-KR') + '원'
}

// ============================================
// 최종 지출 확정 저장
// ============================================

const saveExpense = async () => {
  // 중복 저장 및 유효하지 않은 데이터 저장 차단
  if (!canSave.value) return

  if (props.editing) {
    emit('update', buildExpensePayload(form, categories.value, true))
    return
  }

  await submit(buildExpensePayload(form, categories.value, confirmed.value))
}

// ============================================
// 현재 입력 취소 또는 새 지출 등록
// ============================================

const resetReview = () => {
  if (saving.value || saveUncertain.value) return

  if (!saved.value) {
    const cancel = window.confirm(
      '현재 입력한 내용이 사라집니다. ' + '이미지를 다시 선택하시겠습니까?',
    )

    if (!cancel) return
  }

  emit('reset')
}

// 컴포넌트가 처음 화면에 표시되면 카테고리 조회
onMounted(loadCategories)
</script>

<template>
  <section class="review-section" :class="{ editing }">
    <template v-if="!editing">
      <h2>AI 분석 결과 확인</h2>

      <p class="description">이미지에서 추출한 정보를 확인하고 잘못된 내용은 직접 수정해주세요.</p>

      <!-- 기존 AI 인식 수준 표시 -->
      <div class="confidence-notice" :class="result.confidence?.toLowerCase()">
        <strong v-if="result.confidence === 'HIGH'"> 주요 정보 인식 완료 </strong>

        <strong v-else-if="result.confidence === 'MEDIUM'"> 일부 정보 확인 필요 </strong>

        <strong v-else> 이미지 인식 결과가 불확실합니다. </strong>

        <p>AI 인식 결과는 정확하지 않을 수 있습니다.</p>
      </div>

      <!-- 원래 AI 분석에서 발생한 경고 -->
      <p
        v-if="!batch && result.cardReviewInfo?.ignoredMessageCount > 0"
        class="warning-box"
        role="status"
      >
        결제 승인이 아닌 안내 문자 {{ result.cardReviewInfo.ignoredMessageCount }}건은 제외했습니다.
      </p>
      <p
        v-if="!batch && result.cardReviewInfo?.clippedTransactionCount > 0"
        class="warning-box"
        role="status"
      >
        화면에서 잘린 거래 {{ result.cardReviewInfo.clippedTransactionCount }}건은 제외했습니다.
        해당 거래 전체가 보이도록 다시 올려주세요.
      </p>
      <div v-if="result.warnings?.length" class="warning-box">
        <strong>최초 AI 분석 시 확인이 필요했던 사항</strong>

        <ul>
          <li v-for="(warning, index) in result.warnings" :key="index">
            {{ warning }}
          </li>
        </ul>
      </div>

      <!-- 상품 누락 가능성 안내 -->
      <p v-if="result.sourceType === 'RECEIPT' && !result.itemsComplete" class="warning-text">
        일부 상품이 누락되었을 수 있습니다. 원본 영수증을 확인하고 필요한 상품을 추가해주세요.
      </p>
    </template>
    <!-- 카테고리 목록 조회 상태 -->
    <p v-if="categoryLoading" role="status">카테고리 목록을 불러오고 있습니다.</p>

    <div v-if="categoryError" class="warning-box" role="alert">
      <p>{{ categoryError }}</p>

      <button type="button" class="secondary-button" @click="loadCategories">
        카테고리 다시 불러오기
      </button>
    </div>

    <!-- 사용자 수정 및 저장 폼 -->
    <form @submit.prevent="saveExpense">
      <fieldset :disabled="busy || saving || saved || saveUncertain">
        <!-- ============================ -->
        <!-- 거래정보 수정 -->
        <!-- ============================ -->

        <h3>거래 정보</h3>

        <div
          v-if="form.sourceType === 'RECEIPT' && amountReview.hasReviewIssues"
          class="warning-box amount-recheck-notice"
          role="status"
        >
          <strong>연한 노란색 칸은 원본과 다시 확인해주세요.</strong>
          <p v-if="amountReview.sumMismatch">
            상품 합계와 총 결제금액이 {{ formatMoney(amountReview.difference) }} 차이납니다. 어느
            값이 잘못됐는지 특정할 수 없어 총액과 각 상품 금액을 함께 표시했어요.
          </p>
          <p>
            인식된 값을 임의로 보정하지 않습니다. 수량·단가·할인과 실제 결제금액을 원본 사진과
            비교해주세요.
          </p>
        </div>

        <div class="form-grid">
          <label class="full-width">
            상호명 *

            <input
              v-model="form.merchantName"
              type="text"
              maxlength="150"
              required
              :class="{ missing: !form.merchantName.trim() }"
              placeholder="상호명을 입력해주세요."
            />
          </label>

          <div
            v-if="result.cardReviewInfo?.dateDefaulted || result.cardReviewInfo?.partialSpentAt"
            class="full-width warning-box"
          >
            <p v-if="result.cardReviewInfo.dateDefaulted">
              날짜·시간의 누락되거나 부정확한 부분을 현재 날짜·시간 기준으로 보완했습니다. 실제 결제
              일시를 확인해주세요.
            </p>
            <p>
              원본에서 인식한 일시:
              {{
                result.cardReviewInfo.originalSpentAt ||
                result.cardReviewInfo.partialSpentAt?.replace('T', ' ') ||
                '인식되지 않음'
              }}
            </p>
            <template v-if="result.cardReviewInfo.partialSpentAt">
              <label
                >실제 결제 연도
                <input
                  v-model="paymentYear"
                  type="text"
                  inputmode="numeric"
                  maxlength="4"
                  placeholder="예: 2024"
                  @input="applyPaymentYear"
                />
              </label>
            </template>
            <p>보완된 아래 결제 일시는 직접 수정할 수 있습니다.</p>
          </div>
          <label class="full-width">
            결제 일시 *

            <input
              v-model="form.spentAt"
              type="datetime-local"
              step="1"
              required
              :class="{ missing: !form.spentAt }"
            />
          </label>

          <label class="full-width">
            총 결제 금액 (원) *
            <span
              v-if="form.sourceType === 'RECEIPT' && amountReview.totalNeedsReview"
              class="review-badge"
              >재확인</span
            >

            <input
              v-model="form.totalAmount"
              type="text"
              inputmode="numeric"
              required
              :class="{
                missing: !form.totalAmount,
                'needs-review': form.sourceType === 'RECEIPT' && amountReview.totalNeedsReview,
              }"
              placeholder="실제 총 결제금액"
            />
            <small v-if="result.sourceType === 'RECEIPT' && result.totalAmount == null">
              사진에서 총 결제액을 확인하지 못했습니다. 상품 합계를 참고해 실제 결제액을
              입력해주세요.
            </small>
          </label>
        </div>

        <!-- ============================ -->
        <!-- 거래 단위 분류 -->
        <!-- ============================ -->

        <div v-if="form.items.length === 0" class="form-grid category-section">
          <label>
            카테고리 *

            <select v-model="form.categoryId" required @change="applyCategory(form)">
              <option value="" disabled>카테고리 선택</option>

              <option
                v-for="category in categories"
                :key="category.categoryId"
                :value="String(category.categoryId)"
              >
                {{ category.parentName }}
                /
                {{ category.categoryName }}
              </option>
            </select>
          </label>

          <label>
            소비 유형 *

            <select v-model="form.spendingType" required>
              <option value="" disabled>소비 유형 선택</option>

              <option value="FIXED">#고정지출</option>

              <option value="VARIABLE">#변동지출</option>
            </select>
          </label>
        </div>

        <!-- ============================ -->
        <!-- 영수증 상품 정보 수정 -->
        <!-- ============================ -->

        <div v-if="form.sourceType === 'RECEIPT'" class="items-section">
          <div class="section-header">
            <h3>상품별 정보</h3>

            <button
              type="button"
              class="secondary-button"
              :disabled="form.items.length >= 200"
              @click="addItem"
            >
              + 상품 추가
            </button>
          </div>

          <p v-if="form.items.length === 0" class="description">
            상품이 없는 경우 거래 단위로 등록됩니다. 상품 정보가 필요한 경우 직접 추가해주세요.
          </p>

          <article v-for="(item, index) in form.items" :key="index" class="item-card">
            <div class="section-header">
              <strong> 상품 {{ index + 1 }} </strong>

              <button type="button" class="delete-button" @click="removeItem(index)">삭제</button>
            </div>

            <div class="form-grid">
              <label class="full-width">
                상품명 *

                <input
                  v-model="item.itemName"
                  type="text"
                  maxlength="200"
                  required
                  :class="{ missing: !item.itemName.trim() }"
                />
              </label>

              <label>
                <span class="field-heading"
                  >수량 *
                  <span v-if="amountReview.items[index].quantityNeedsReview" class="review-badge"
                    >재확인</span
                  ></span
                >

                <input
                  v-model="item.quantity"
                  :class="{ 'needs-review': amountReview.items[index].quantityNeedsReview }"
                  @input="onPriceQuantityInput(item)"
                  type="text"
                  inputmode="decimal"
                  required
                />
              </label>

              <label>
                <span class="field-heading"
                  >단가 (원) *
                  <span v-if="amountReview.items[index].unitPriceNeedsReview" class="review-badge"
                    >재확인</span
                  ></span
                >

                <input
                  v-model="item.unitPrice"
                  :class="{ 'needs-review': amountReview.items[index].unitPriceNeedsReview }"
                  @input="onPriceQuantityInput(item)"
                  type="text"
                  inputmode="text"
                  placeholder="할인은 음수로 입력"
                  required
                />
              </label>

              <label class="full-width">
                <span class="field-heading"
                  >실제 상품 결제금액 (원) *
                  <span v-if="amountReview.items[index].itemAmountNeedsReview" class="review-badge"
                    >재확인</span
                  ></span
                >

                <input
                  v-model="item.itemAmount"
                  @input="onItemAmountInput(item)"
                  :class="{ 'needs-review': amountReview.items[index].itemAmountNeedsReview }"
                  type="text"
                  inputmode="text"
                  placeholder="할인은 -1000처럼 입력"
                  required
                />
              </label>

              <p
                v-if="amountReview.items[index].arithmeticMismatch"
                class="full-width amount-recheck-reason"
              >
                수량 × 단가와 실제 상품 결제금액이 달라요. 할인·반올림이 반영된 정상 금액일 수도
                있으니 원본과 비교해주세요.
              </p>

              <label>
                카테고리 *

                <select v-model="item.categoryId" required @change="onItemCategoryChange(item)">
                  <option value="" disabled>카테고리 선택</option>

                  <option
                    v-for="category in categories"
                    :key="category.categoryId"
                    :value="String(category.categoryId)"
                  >
                    {{ category.parentName }}
                    /
                    {{ category.categoryName }}
                  </option>
                </select>
              </label>

              <label>
                소비 유형 *

                <select v-model="item.spendingType" required>
                  <option value="" disabled>소비 유형 선택</option>

                  <option value="FIXED">#고정지출</option>

                  <option value="VARIABLE">#변동지출</option>
                </select>
              </label>
            </div>
          </article>

          <!-- 상품 합계 표시 -->
          <div
            v-if="form.items.length > 0"
            class="amount-summary"
            :class="{ 'sum-needs-review': amountReview.sumMismatch }"
          >
            <span>상품별 결제금액 합계</span>

            <strong>
              {{ formatMoney(itemTotal) }}
            </strong>
          </div>
        </div>

        <!-- 현재 입력값 검증 오류 -->
        <div v-if="validationErrors.length > 0" class="validation-box" role="alert">
          <strong>저장 전 확인해주세요.</strong>

          <ul>
            <li v-for="(error, index) in validationErrors" :key="index">
              {{ error }}
            </li>
          </ul>
        </div>

        <button
          v-if="showItemTotalButton"
          type="button"
          class="fill-total-button secondary-button"
          :disabled="!canFillItemTotal"
          @click="fillTotalFromItems"
        >
          상품별 결제금액 합계를 총액으로 입력
          <span v-if="canFillItemTotal">({{ formatMoney(itemTotal) }})</span>
        </button>

        <!-- 사용자 최종 확인 -->
        <label v-if="!editing" class="confirm-label">
          <input v-model="confirmed" type="checkbox" />

          <span>
            원본 이미지와 입력 내용을 비교했으며, 환불이나 취소가 아닌 실제 결제 지출임을
            확인했습니다.
          </span>
        </label>
      </fieldset>

      <!-- 저장 오류 -->
      <div v-if="saveError" class="validation-box" role="alert">
        <p>{{ saveError }}</p>
      </div>

      <!-- 저장 버튼 -->
      <button v-if="editing" type="submit" class="save-button" :disabled="!canSave">
        {{ busy ? '처리 중…' : '수정 저장' }}
      </button>
      <button v-else-if="!saved" type="submit" class="save-button" :disabled="!canSave">
        {{
          saving ? '지출 등록 중...' : saveUncertain ? '같은 요청으로 다시 시도' : '지출 확정 등록'
        }}
      </button>

      <!-- 저장 성공 안내 -->
      <div v-else class="success-box" role="status">
        <strong>지출 등록이 완료되었습니다.</strong>

        <p>확인한 지출 정보가 저장되었습니다.</p>
        <RouterLink :to="{ name: 'expense-tags', query: { month: form.spentAt.slice(0, 7) } }">
          저장한 달의 지출 내역 확인
        </RouterLink>
      </div>

      <!-- 등록 취소 또는 새로운 지출 등록 -->
      <button
        v-if="!editing && !batch"
        type="button"
        class="reset-button"
        :disabled="saving || saveUncertain"
        @click="resetReview"
      >
        {{ saved ? '새로운 지출 등록하기' : '현재 입력 취소 및 이미지 다시 선택' }}
      </button>
    </form>
  </section>
</template>

<style scoped>
.review-badge {
  align-self: flex-start;
  white-space: nowrap;
}
.form-grid label {
  min-width: 0;
}
.field-heading {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  min-height: 24px;
}
.fill-total-button {
  display: block;
  width: 100%;
  margin: 0 0 12px;
}
.review-section.editing {
  margin: 0;
  padding: 0;
  border: 0;
}
.review-section {
  margin-top: 0;
  padding-top: 0;
  color: var(--text);
}

.review-section h2 {
  font-size: 21px;
  margin: 0 0 10px;
}

.review-section h3 {
  margin: 24px 0 16px;
  font-size: 16px;
}

.description {
  color: var(--text-muted);
  font-size: 13px;
  line-height: 1.7;
}

fieldset {
  margin: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.form-grid label {
  display: flex;
  flex-direction: column;
  gap: 7px;
  font-size: 13px;
  font-weight: 600;
}

.full-width {
  grid-column: 1 / -1;
}

.form-grid input,
.form-grid select {
  width: 100%;
  min-width: 0;
  box-sizing: border-box;
  padding: 11px 12px;
  border: 1px solid var(--input-border);
  border-radius: 8px;
  background: var(--surface);
  color: var(--text);
  font-size: 14px;
}

.form-grid input:focus,
.form-grid select:focus {
  outline: 2px solid var(--focus);
  outline-offset: 1px;
}

.form-grid .missing {
  border-color: var(--danger-border);
  background: var(--danger-soft);
}

.form-grid input.needs-review {
  border-color: var(--warning-border);
  background: color-mix(in srgb, var(--warning-soft) 85%, var(--warning-border));
}
.review-badge {
  display: inline-flex;
  align-self: flex-start;
  padding: 2px 7px;
  border-radius: 12px;
  background: var(--warning-soft);
  color: var(--warning);
  font-size: 11px;
  font-weight: 600;
}
.amount-recheck-reason {
  margin: 0;
  color: var(--warning);
  font-size: 13px;
  line-height: 1.7;
}
.amount-recheck-notice p {
  margin: 6px 0 0;
}

.category-section {
  margin-top: 16px;
}

.items-section {
  margin-top: 24px;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.section-header h3 {
  margin: 0;
}

.item-card {
  margin-bottom: 14px;
  padding: 18px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-soft);
}

.secondary-button {
  padding: 8px 12px;
  border: 1px solid var(--input-border);
  border-radius: 8px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 13px;
  cursor: pointer;
}

.delete-button {
  padding: 6px 10px;
  border: 1px solid var(--danger-border);
  border-radius: 6px;
  color: var(--danger);
  background: var(--danger-soft);
  cursor: pointer;
}

.amount-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px;
  margin-top: 16px;
  border-radius: 10px;
  background: var(--accent-soft);
}

.amount-summary strong {
  font-size: 20px;
}

.amount-summary.sum-needs-review {
  border: 1px solid var(--warning-border);
  background: var(--warning-soft);
  color: var(--warning);
}
.amount-summary.sum-needs-review strong {
  color: var(--warning);
}

.confidence-notice,
.warning-box,
.validation-box,
.success-box {
  margin-top: 16px;
  padding: 14px 16px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface-soft);
  font-size: 13px;
  line-height: 1.7;
}

.confidence-notice p,
.success-box p {
  margin-bottom: 0;
}

.confidence-notice.medium,
.warning-box {
  border-color: var(--warning-border);
  background: var(--warning-soft);
  color: var(--warning);
}

.confidence-notice.low,
.validation-box {
  border-color: var(--danger-border);
  background: var(--danger-soft);
  color: var(--danger);
}

.warning-text {
  color: var(--warning);
  font-size: 13px;
  line-height: 1.7;
}

.validation-box ul,
.warning-box ul {
  padding-left: 18px;
  margin-bottom: 0;
}

.confirm-label {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  margin-top: 24px;
  font-size: 13px;
  line-height: 1.7;
}

.confirm-label input {
  flex-shrink: 0;
  margin-top: 4px;
}

.save-button,
.reset-button {
  width: 100%;
  margin-top: 16px;
  padding: 14px;
  border-radius: 9px;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
}

.save-button {
  background: var(--primary);
  color: var(--on-primary);
  border: 0;
}

.reset-button {
  background: var(--surface);
  color: var(--text-secondary);
  border: 1px solid var(--input-border);
}

button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.success-box {
  text-align: center;
  color: var(--accent);
}

@media (max-width: 480px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
