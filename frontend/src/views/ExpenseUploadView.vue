<script setup>
import { ref, computed, onMounted, inject, watch, onUnmounted } from 'vue'
import { useRouter, onBeforeRouteLeave } from 'vue-router'
import { ArrowRight, PenLine } from '@lucide/vue'

import ImageUploader from '@/components/ImageUploader.vue'
import SnowmanLoading from '@/components/SnowmanLoading.vue'

import { analyzeExpenseImage, getExpenseAiStatus } from '@/api/expenseAnalysis'
import ExpenseReviewForm from '@/components/ExpenseReviewForm.vue'
import { analysisErrorMessage } from '@/utils/analysisErrors'

// 이미지 등록 방식
const sourceTypes = [
  { value: 'RECEIPT', label: '영수증' },
  { value: 'CARD', label: '카드 내역' },
  { value: 'SMS', label: '결제 문자' },
]

// 상태 관리
const sourceType = ref('RECEIPT')
const selectedFile = ref(null)

const loading = ref(false)
const errorMessage = ref('')
const outputLimited = ref(false)
const reuploadGuidance = ref(false)

// AI 분석 결과
const analysisResult = ref(null)
const savingCardIndex = ref(null)
const isTransactionBatch = computed(
  () =>
    ['CARD', 'SMS'].includes(analysisResult.value?.sourceType) &&
    analysisResult.value?.transactions?.length > 1,
)
function setCardSaving(index, pending) {
  savingCardIndex.value = pending ? index : null
  savingReview.value = pending
}
// F103: 서버의 최종 이미지 인식 확신도 확인
const isLowConfidence = computed(() => {
  const result = analysisResult.value
  if (result?.confidence !== 'LOW') return false
  return !(result.totalAmount > 0 || result.items?.length || result.transactions?.length)
})

// 분석 결과 저장 중 여부
const savingReview = ref(false)
const pageBusy = inject('pageBusy', ref(false))
watch(savingReview, (saving) => {
  pageBusy.value = saving
})
onUnmounted(() => {
  pageBusy.value = false
})

// 이미지 업로더 초기화용 key
const uploaderKey = ref(0)

const router = useRouter()

// AI 사용 상태
const aiStatus = ref(null)

// AI 상태 조회 중
const statusLoading = ref(true)

// AI 사용 가능 여부
const aiAvailable = computed(() => {
  return aiStatus.value?.available === true
})

const manualRoute = { name: 'expense-manual' }

// 이미지 등록 방식 변경
const selectSourceType = (type) => {
  if (loading.value || savingReview.value || analysisResult.value || sourceType.value === type) {
    return
  }

  sourceType.value = type
  outputLimited.value = false
  reuploadGuidance.value = false

  analysisResult.value = null

  errorMessage.value = ''
}

// 이미지 선택
const handleImageSelect = (file) => {
  if (loading.value || savingReview.value || analysisResult.value) {
    return
  }

  selectedFile.value = file
  outputLimited.value = false

  analysisResult.value = null

  errorMessage.value = ''
}

// AI 이미지 분석 요청
const analyzeImage = async () => {
  // 이미 요청 중이면 실행하지 않음
  if (loading.value) return
  if (outputLimited.value) return

  // 추가: AI 사용 불가 상태이면 요청하지 않음
  if (statusLoading.value || !aiAvailable.value) {
    return
  }

  // 이미 분석에 성공한 이미지는 다시 호출하지 않음
  // F103: 분석 결과가 존재하거나 저장 중이면 호출 차단
  if (analysisResult.value || savingReview.value) {
    return
  }

  errorMessage.value = ''

  // 이미지 선택 여부 확인
  if (!selectedFile.value) {
    errorMessage.value = '분석할 이미지를 먼저 선택해주세요.'

    return
  }

  loading.value = true

  try {
    // AI 분석 API 호출 (1회)
    const response = await analyzeExpenseImage(selectedFile.value, sourceType.value)

    // AI 분석 결과 저장
    analysisResult.value = response.data.data
  } catch (error) {
    const status = error.response?.status

    const code = error.response?.data?.code

    const message = error.response?.data?.message

    // GMS 인증 오류, 사용량 초과, AI 비활성화
    if (status === 503 && code?.startsWith('AI_')) {
      aiStatus.value = {
        available: false,

        code: code,

        message: message || '현재 AI 기능을 사용할 수 없습니다.',
      }

      errorMessage.value = ''
    } else if (code === 'MULTIPLE_DOCUMENTS') {
      resetAnalysis()
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (
      code === 'CARD_ANALYSIS_INCOMPLETE' ||
      code === 'CARD_NO_COMPLETE_TRANSACTIONS' ||
      code === 'SMS_ANALYSIS_INCOMPLETE' ||
      code === 'SMS_NO_COMPLETE_TRANSACTIONS' ||
      code === 'NON_PAYMENT_SMS' ||
      code === 'SMS_PAYMENT_UNCONFIRMED' ||
      code === 'IMAGE_UNREADABLE' ||
      code === 'SOURCE_TYPE_MISMATCH'
    ) {
      resetAnalysis()
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (code === 'UNSUPPORTED_CURRENCY' || code === 'CURRENCY_UNCERTAIN') {
      resetAnalysis()
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (code === 'UNSUPPORTED_IMAGE') {
      resetAnalysis()
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (status === 401) {
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (status === 413) {
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (code === 'AI_OUTPUT_LIMIT') {
      outputLimited.value = true
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (code === 'CATEGORY_NOT_READY') {
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else if (status === 502) {
      errorMessage.value = analysisErrorMessage(code, status, message)
    } else {
      errorMessage.value = analysisErrorMessage(code, status, message)
    }
  } finally {
    loading.value = false
  }
}

// AI 사용 가능 상태 확인
const loadAiStatus = async () => {
  statusLoading.value = true

  try {
    const response = await getExpenseAiStatus()

    aiStatus.value = response.data.data
  } catch (error) {
    aiStatus.value = {
      available: false,

      code: 'AI_STATUS_FAILED',

      message:
        error.response?.status === 401
          ? '로그인이 만료되었습니다. 다시 로그인해주세요.'
          : 'AI 사용 상태를 확인하지 못했습니다. 수기 입력을 이용해주세요.',
    }
  } finally {
    statusLoading.value = false
  }
}

// 페이지에 접속했을 때 AI 사용 가능 상태 확인
onMounted(() => {
  loadAiStatus()
})

// 현재 이미지 및 분석 결과 초기화
function resetAnalysis() {
  if (savingReview.value) return

  savingCardIndex.value = null
  selectedFile.value = null
  analysisResult.value = null
  errorMessage.value = ''
  outputLimited.value = false
  reuploadGuidance.value = false

  // ImageUploader 컴포넌트 초기화
  uploaderKey.value += 1
}

// F103: 사진 다시 등록
function registerImageAgain() {
  resetAnalysis()
}

function reuploadAfterLimit() {
  resetAnalysis()
  reuploadGuidance.value = true
}

function resetCardBatch() {
  if (savingReview.value) return
  if (
    window.confirm(
      '분석을 종료할까요? 이미 저장한 거래는 유지되고, 저장하지 않은 입력은 사라집니다.',
    )
  ) {
    resetAnalysis()
  }
}

// 잘린 JSON은 복구하지 않고 원본을 보며 기존 검수 폼에 전체 거래를 입력한다.
function enterAfterLimit() {
  if (loading.value || savingReview.value || !outputLimited.value) return
  outputLimited.value = false
  errorMessage.value = ''
  analysisResult.value = {
    sourceType: sourceType.value,
    merchantName: null,
    spentAt: null,
    totalAmount: null,
    confidence: 'MEDIUM',
    itemsComplete: sourceType.value === 'RECEIPT' ? false : null,
    items: [],
    category: null,
    warnings: [
      '분석 결과가 잘려 복원할 수 없습니다. 원본 이미지를 보며 거래 정보와 필요한 상품을 모두 직접 입력해주세요.',
    ],
  }
}

// F103: 수동 입력
async function moveToManualInput() {
  if (savingReview.value) return

  resetAnalysis()

  await router.push(manualRoute)
}

// F103: 입력 취소
async function cancelExpenseInput() {
  if (savingReview.value) return

  resetAnalysis()

  await router.push('/')
}

// 저장 중 페이지 이동 방지
onBeforeRouteLeave(() => {
  if (savingReview.value) {
    return false
  }

  return true
})
</script>

<template>
  <main class="expense-upload-page">
    <div class="upload-container">
      <header class="page-header">
        <h1>{{ analysisResult ? 'AI 분석 결과' : '지출 자동 등록' }}</h1>

        <p>영수증이나 결제내역 이미지를 AI로 분석해보세요.</p>
      </header>

      <div class="upload-card">
        <section class="upload-input-panel">
          <!-- AI 상태 확인 중 -->
          <p v-if="statusLoading" class="ai-status-loading" role="status">
            AI 사용 가능 상태를 확인하고 있습니다.
          </p>

          <!-- AI 사용 불가 안내 -->
          <div v-else-if="!aiAvailable" class="ai-unavailable" role="alert">
            <strong> 현재 AI 이미지 분석을 이용할 수 없습니다. </strong>

            <p>
              {{ aiStatus?.message }}
            </p>

            <p>AI 기능을 이용할 수 없어도 수기 입력으로 지출을 등록할 수 있습니다.</p>

            <!-- 자체 서버에 상태만 다시 조회 -->
            <button type="button" class="status-check-button" @click="loadAiStatus">
              AI 사용 상태 다시 확인
            </button>
          </div>
          <!-- 이미지 등록 방식 -->
          <h3>이미지 종류 선택</h3>

          <div class="source-buttons">
            <button
              v-for="type in sourceTypes"
              :key="type.value"
              type="button"
              :class="{
                active: sourceType === type.value,
              }"
              :aria-pressed="sourceType === type.value"
              :disabled="
                loading || savingReview || !!analysisResult || statusLoading || !aiAvailable
              "
              @click="selectSourceType(type.value)"
            >
              {{ type.label }}
            </button>
          </div>

          <!-- 이미지 업로드 -->
          <h3>이미지 업로드</h3>

          <ImageUploader
            :key="uploaderKey"
            :disabled="loading || savingReview || !!analysisResult || statusLoading || !aiAvailable"
            @select="handleImageSelect"
          />

          <p class="image-guide">
            글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.
          </p>
          <p class="image-guide">
            카드 내역은 강조 표시와 관계없이 화면에 온전히 보이는 거래를 모두 인식하며 거래별로 확인
            후 저장합니다. 결제 문자도 여러 거래를 인식하며 분실 접수 등 일반 안내는 제외합니다.
          </p>

          <!-- 오류 메시지 -->
          <p v-if="errorMessage" class="error-text" role="alert">
            {{ errorMessage }}
          </p>

          <div v-if="outputLimited || reuploadGuidance" class="output-limit-guide" role="status">
            <strong>직접 입력하거나 이미지를 다시 올려주세요.</strong>
            <p>
              영수증을 자를 때는 불필요한 광고·포인트 영역부터 제외하고 상호명, 결제 일시, 총액과
              상품 정보는 남겨주세요. 상품이 너무 많으면 상품 영역을 나눠 촬영해 다시 올릴 수
              있지만, 부분 이미지에는 정보가 빠질 수 있어 직접 보완해야 합니다.
            </p>
            <p>
              나눈 이미지를 각각 확정 저장하면 같은 결제가 중복 등록될 수 있습니다. 한 거래의 전체
              상품 금액 합계가 원본 총액과 일치하는지 확인해주세요.
            </p>
            <div v-if="outputLimited" class="output-limit-actions">
              <button type="button" class="status-check-button" @click="enterAfterLimit">
                원본을 보며 직접 입력
              </button>
              <button type="button" class="status-check-button" @click="reuploadAfterLimit">
                이미지 다시 업로드
              </button>
            </div>
          </div>

          <!-- AI 분석 버튼 -->
          <button
            type="button"
            class="upload-button"
            :disabled="
              !selectedFile ||
              loading ||
              !!analysisResult ||
              statusLoading ||
              !aiAvailable ||
              savingReview ||
              outputLimited
            "
            @click="analyzeImage"
          >
            {{
              statusLoading
                ? 'AI 사용 상태 확인 중...'
                : !aiAvailable
                  ? 'AI 이미지 분석 이용 불가'
                  : loading
                    ? 'AI 이미지 분석 중...'
                    : analysisResult
                      ? '이미지 분석 완료'
                      : 'AI 이미지 분석하기'
            }}
          </button>

          <!-- 수기 입력 이동 -->
          <div v-if="!loading && !savingReview && !analysisResult" class="manual-entry-area">
            <span class="manual-divider"> 또는 </span>

            <RouterLink :to="manualRoute" class="manual-entry-button">
              <PenLine :size="18" aria-hidden="true" />
              직접 지출 입력하기
              <ArrowRight :size="17" aria-hidden="true" />
            </RouterLink>

            <p class="manual-entry-notice">이미지 없이 직접 지출 정보를 입력할 수 있습니다.</p>
          </div>
        </section>
        <section class="upload-result-panel" aria-label="AI 분석 및 검수">
          <div v-if="!analysisResult && !loading" class="analysis-intro">
            <span class="section-kicker">AI 이미지 분석</span>
            <h2>영수증 · 카드 내역 · 문자</h2>
            <p>사진 한 장으로 거래와 상품 정보를 정리해요.</p>
            <ol>
              <li>
                <strong>01 이미지 업로드</strong
                ><span>상호명, 결제 일시와 총액이 보이도록 올려주세요.</span>
              </li>
              <li>
                <strong>02 분석 결과 검수</strong
                ><span>원본과 비교하고 상품과 카테고리를 수정해요.</span>
              </li>
              <li>
                <strong>03 지출 확정</strong><span>입력 정보와 금액을 확인한 뒤 저장해요.</span>
              </li>
            </ol>
            <p class="analysis-tip">인식이 어려운 정보는 직접 보완할 수 있어요.</p>
          </div>
          <!-- AI 분석 중 -->
          <SnowmanLoading
            v-if="loading"
            message="이미지에서 지출 정보를 읽고 있어요"
            description="분석이 끝나면 인식한 거래와 상품을 확인할 수 있어요."
          />

          <section v-if="isTransactionBatch" aria-label="거래별 검수">
            <h2>
              {{ analysisResult.sourceType === 'SMS' ? '결제 문자' : '카드' }} 거래
              {{ analysisResult.transactions.length }}건
            </h2>
            <p>각 거래를 확인하고 개별 등록해주세요. 이미 등록된 거래인지도 확인해주세요.</p>
            <p
              v-if="analysisResult.cardReviewInfo?.ignoredMessageCount > 0"
              class="output-limit-guide"
              role="status"
            >
              결제 승인이 아닌 안내 문자 {{ analysisResult.cardReviewInfo.ignoredMessageCount }}건은
              제외했습니다.
            </p>
            <p
              v-if="analysisResult.cardReviewInfo?.coverageUncertain"
              class="output-limit-guide"
              role="alert"
            >
              전체 거래가 인식되었는지 확인하지 못했습니다. 인식된 거래를 원본 전체와 비교하고 누락
              여부를 확인한 뒤 저장해주세요.
            </p>
            <p
              v-if="analysisResult.cardReviewInfo?.clippedTransactionCount > 0"
              class="output-limit-guide"
              role="status"
            >
              화면에서 잘린 거래 {{ analysisResult.cardReviewInfo.clippedTransactionCount }}건은
              제외했습니다. 해당 거래 전체가 보이도록 다시 올려주세요.
            </p>
            <article v-for="(transaction, index) in analysisResult.transactions" :key="index">
              <h3>거래 {{ index + 1 }}</h3>
              <ExpenseReviewForm
                :result="transaction"
                batch
                :busy="savingReview && savingCardIndex !== index"
                @saving-change="setCardSaving(index, $event)"
              />
            </article>
            <button
              type="button"
              class="status-check-button"
              :disabled="savingReview"
              @click="resetCardBatch"
            >
              분석 종료 및 새 이미지 선택
            </button>
          </section>
          <ExpenseReviewForm
            v-else-if="analysisResult && !isLowConfidence"
            :result="analysisResult"
            @reset="resetAnalysis"
            @saving-change="savingReview = $event"
          />
        </section>

        <!-- F103: 이미지 인식 확신도 LOW 안내 -->
        <Teleport to="body">
          <div v-if="isLowConfidence" class="low-confidence-overlay">
            <section
              class="low-confidence-modal"
              role="dialog"
              aria-modal="true"
              aria-labelledby="low-confidence-title"
              tabindex="-1"
              @keydown.esc="cancelExpenseInput"
            >
              <div class="low-confidence-icon">!</div>

              <h2 id="low-confidence-title">이미지 인식이 불확실해요</h2>

              <p class="low-confidence-description">
                이미지에서 정확한 지출 정보를 확인하기 어려워요. 다른 사진을 등록하거나 직접
                입력해주세요.
              </p>

              <!-- 서버에서 반환한 인식 실패 사유 -->
              <div v-if="analysisResult?.warnings?.length" class="low-confidence-warnings">
                <strong>확인이 필요한 사항</strong>

                <ul>
                  <li v-for="(warning, index) in analysisResult.warnings" :key="index">
                    {{ warning }}
                  </li>
                </ul>
              </div>

              <!-- 사용자 선택 버튼 -->
              <div class="low-confidence-actions">
                <button type="button" class="low-confidence-primary" @click="registerImageAgain">
                  사진 다시 등록
                </button>

                <button type="button" class="low-confidence-secondary" @click="moveToManualInput">
                  수동 입력
                </button>

                <button type="button" class="low-confidence-cancel" @click="cancelExpenseInput">
                  입력 취소
                </button>
              </div>
            </section>
          </div>
        </Teleport>
      </div>
    </div>
  </main>
</template>

<style scoped>
.output-limit-guide {
  margin-top: 16px;
  padding: 16px;
  border: 1px solid var(--warning-border);
  border-radius: 10px;
  background: var(--warning-soft);
  color: var(--warning);
  line-height: 1.7;
}

.output-limit-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.expense-upload-page {
  width: 100%;
}

.upload-container {
  max-width: 1440px;
  margin: 0 auto;
}

.page-header {
  margin-bottom: 24px;
}

.page-header h1 {
  color: var(--text);
  font-size: 28px;
  margin-bottom: 8px;
}

.page-header p {
  color: var(--text-muted);
  font-size: 14px;
}

.back-link {
  color: var(--text-secondary);
  text-decoration: none;
  font-size: 14px;
}

.upload-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.15fr);
  gap: 24px;
  align-items: start;
}
.upload-input-panel,
.upload-result-panel {
  min-width: 0;
  padding: 24px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 12px;
}
.upload-input-panel {
  position: sticky;
  top: 100px;
}
.upload-result-panel {
  min-height: 480px;
}
.analysis-intro h2 {
  margin: 14px 0;
  font-size: 23px;
}
.section-kicker {
  color: var(--accent);
  font-size: 12px;
  font-weight: 700;
}
.analysis-intro > p {
  font-size: 14px;
  color: var(--text-muted);
}
.analysis-intro ol {
  list-style: none;
  padding: 0;
  margin: 36px 0;
}
.analysis-intro li {
  padding: 16px 0;
  border-bottom: 1px solid var(--border);
}
.analysis-intro li strong,
.analysis-intro li span {
  display: block;
}
.analysis-intro li strong {
  font-size: 14px;
}
.analysis-intro li span {
  color: var(--text-muted);
  font-size: 13px;
  margin-top: 6px;
}
.analysis-tip {
  padding: 16px;
  border-radius: 8px;
  background: var(--surface-soft);
}
@media (max-width: 1100px) {
  .upload-card {
    grid-template-columns: 1fr;
  }
  .upload-input-panel {
    position: static;
  }
  .upload-result-panel {
    min-height: 0;
  }
}

.upload-card h3 {
  margin: 0 0 16px;
  font-size: 16px;
  color: var(--text);
}

.source-buttons {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
  margin-bottom: 24px;
}

.source-buttons button {
  padding: 14px 8px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface);
  color: var(--text-secondary);
  cursor: pointer;
}

.source-buttons button.active {
  background: var(--accent-soft);
  color: var(--accent);
  border-color: var(--focus);
  font-weight: 700;
}

.upload-button {
  width: 100%;
  margin-top: 24px;
  padding: 15px;
  border: none;
  border-radius: 8px;
  color: var(--on-primary);
  background: var(--primary);
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
}

button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.error-text {
  color: var(--danger);
  font-size: 14px;
}

.validation-result {
  margin-top: 20px;
  padding: 16px;
  background: var(--success-soft);
  border: 1px solid var(--success-border);
  border-radius: 10px;
  color: var(--success);
  font-size: 14px;
  overflow-wrap: anywhere;
}

.validation-result p {
  margin: 8px 0;
}

.image-guide {
  margin: 12px 0;
  color: var(--text-muted);
  font-size: 13px;
  line-height: 1.7;
}

.analysis-result {
  margin-top: 24px;
  padding-top: 20px;
  border-top: 1px solid var(--border);
}

.analysis-result h2 {
  color: var(--text);
  font-size: 21px;
}

.confidence {
  padding: 12px;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 600;
}

.confidence.high {
  background: var(--accent-soft);
  color: var(--accent);
}

.confidence.medium {
  background: var(--warning-soft);
  color: var(--warning);
}

.confidence.low {
  background: var(--danger-soft);
  color: var(--danger);
}

.transaction-result,
.item-result {
  margin-top: 24px;
}

.result-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  padding: 13px 0;
  border-bottom: 1px solid var(--border);
  font-size: 14px;
}

.result-row span {
  flex-shrink: 0;
  color: var(--text-muted);
}

.result-row strong {
  text-align: right;
  overflow-wrap: anywhere;
  color: var(--text);
}

.total-row strong {
  font-size: 21px;
}

.table-scroll {
  overflow-x: auto;
}

.item-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.item-table th,
.item-table td {
  padding: 12px 10px;
  border-bottom: 1px solid var(--border);
  text-align: right;
  white-space: nowrap;
}

.item-table th:first-child,
.item-table td:first-child {
  text-align: left;
}

.item-table th {
  color: var(--accent);
  background: var(--surface-soft);
}

.warning-area {
  margin-top: 20px;
  padding: 16px;
  border: 1px solid var(--warning-border);
  border-radius: 10px;
  background: var(--warning-soft);
  color: var(--warning);
  font-size: 14px;
}

.warning-area ul {
  padding-left: 20px;
  line-height: 1.8;
}

.retry-guide {
  padding: 16px;
  margin-top: 16px;
  border: 1px solid var(--danger-border);
  border-radius: 10px;
  background: var(--danger-soft);
  color: var(--danger);
  font-size: 14px;
  line-height: 1.7;
}

.result-notice {
  margin-top: 20px;
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.7;
}

.ai-status-loading {
  font-size: 14px;
  color: var(--text-muted);
  text-align: center;
}

.ai-unavailable {
  margin-bottom: 24px;
  padding: 18px;
  border: 1px solid var(--input-border);
  border-radius: 12px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 14px;
  line-height: 1.7;
}

.ai-unavailable strong {
  display: block;
  font-size: 15px;
}

.ai-unavailable p {
  margin: 8px 0;
}

.status-check-button {
  margin-top: 8px;
  padding: 8px 14px;
  border: 1px solid var(--input-border);
  border-radius: 8px;
  background: var(--surface);
  color: var(--accent);
  cursor: pointer;
}

.manual-entry-area {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 20px;
}

.manual-divider {
  text-align: center;
  color: var(--text-muted);
  font-size: 13px;
}

.manual-entry-button {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  width: 100%;
  box-sizing: border-box;
  padding: 14px;
  border: 1px solid var(--input-border);
  border-radius: 8px;
  background: var(--accent-soft);
  color: var(--accent);
  text-align: center;
  text-decoration: none;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
}

.manual-entry-notice {
  margin: 0;
  text-align: center;
  color: var(--text-muted);
  font-size: 12px;
  line-height: 1.6;
}

.transaction-category {
  margin-top: 4px;
}

.spending-tag {
  display: inline-flex;
  align-items: center;
  padding: 5px 10px;
  border-radius: 20px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.spending-tag.fixed {
  background-color: var(--accent-soft);
  color: var(--text);
}

.spending-tag.variable {
  background-color: var(--surface-soft);
  color: var(--text-secondary);
}

.item-table .item-category {
  min-width: 100px;
  text-align: left;
}

.parent-category {
  display: block;
  margin-bottom: 3px;
  font-size: 11px;
  color: var(--text-muted);
}

.child-category {
  display: block;
  font-size: 13px;
  color: var(--accent);
}

.item-table th {
  white-space: nowrap;
}

/* F103: LOW 확신도 안내 팝업 */

.low-confidence-overlay {
  position: fixed;
  inset: 0;
  z-index: 9999;

  display: flex;
  align-items: center;
  justify-content: center;

  padding: 20px;
  background: var(--overlay);
  backdrop-filter: blur(3px);
}

.low-confidence-modal {
  width: 100%;
  max-width: 420px;
  max-height: 85vh;
  overflow-y: auto;

  box-sizing: border-box;
  padding: 28px 24px;

  background: var(--surface);
  border-radius: 24px;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.18);

  text-align: center;
}

.low-confidence-icon {
  display: flex;
  align-items: center;
  justify-content: center;

  width: 54px;
  height: 54px;
  margin: 0 auto 18px;

  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);

  font-size: 28px;
  font-weight: 700;
}

.low-confidence-modal h2 {
  margin: 0 0 12px;

  font-size: 21px;
  font-weight: 700;
  color: var(--text);
}

.low-confidence-description {
  margin: 0 0 20px;

  font-size: 14px;
  line-height: 1.7;
  color: var(--text-muted);
}

.low-confidence-warnings {
  padding: 14px 16px;
  margin-bottom: 22px;

  background: var(--surface-soft);
  border-radius: 12px;

  color: var(--text-secondary);
  text-align: left;
  font-size: 13px;
  line-height: 1.6;
}

.low-confidence-warnings ul {
  margin: 8px 0 0;
  padding-left: 18px;
}

.low-confidence-warnings li + li {
  margin-top: 5px;
}

.low-confidence-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.low-confidence-actions button {
  width: 100%;
  min-height: 46px;

  padding: 12px;
  border-radius: 12px;

  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
}

.low-confidence-primary {
  background: var(--accent-soft);
  border: 1px solid var(--accent-soft);
  color: var(--text);
}

.low-confidence-primary:hover {
  background: var(--accent-soft);
}

.low-confidence-secondary {
  background: var(--surface);
  border: 1px solid var(--input-border);
  color: var(--text);
}

.low-confidence-secondary:hover {
  background: var(--surface-soft);
}

.low-confidence-cancel {
  background: transparent;
  border: none;
  color: var(--text-muted);
}

.low-confidence-cancel:hover {
  background: var(--surface-soft);
}

.low-confidence-actions button:focus-visible {
  outline: 3px solid var(--focus);
  outline-offset: 2px;
}
</style>
