<script setup>
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import {
  ArrowLeft,
  ArrowRight,
  Check,
  CircleCheck,
  LayoutGrid,
  Plus,
  ReceiptText,
  RefreshCw,
  Repeat2,
  Shuffle,
} from '@lucide/vue'
import { getCategories } from '@/api/category'
import { parentIcon } from '@/components/categoryIcons'
import { useExpenseSave } from '@/composables/useExpenseSave'
import { usePageBusy } from '@/composables/usePageBusy'
import { buildExpensePayload, validateReview } from '@/utils/expenseReview'

// 서버의 결제 일시는 한국 시간 기준이며 시간대 표시 없이 전송한다.
function nowKst() {
  return new Date(Date.now() + 9 * 3600000).toISOString().slice(0, 16)
}
function blank() {
  return {
    sourceType: 'MANUAL',
    merchantName: '',
    totalAmount: '',
    spentAt: nowKst(),
    categoryId: '',
    spendingType: '',
    items: [],
  }
}
const form = reactive(blank())
const paymentDate = ref(form.spentAt.slice(0, 10))
const paymentHour = ref(form.spentAt.slice(11, 13))
const paymentMinute = ref(form.spentAt.slice(14, 16))
const hours = Array.from({ length: 24 }, (_, value) => String(value).padStart(2, '0'))
const minutes = Array.from({ length: 60 }, (_, value) => String(value).padStart(2, '0'))
watch(
  [paymentDate, paymentHour, paymentMinute],
  ([date, hour, minute]) => {
    form.spentAt = date && hour !== '' && minute !== '' ? `${date}T${hour}:${minute}` : ''
  },
  { flush: 'sync' },
)
const merchant = ref(null)
const doneTitle = ref(null)
const groups = ref([])
const parentId = ref('')
const loading = ref(true)
const categoryError = ref('')
const confirmed = ref(false)
const { saving, saved, saveError, saveUncertain, submit, resetSave } = useExpenseSave()
const group = computed(() => groups.value.find((p) => p.categoryId === parentId.value))
const children = computed(() => group.value?.children ?? [])
const selected = computed(() => children.value.find((c) => c.categoryId === form.categoryId))
const tags = [
  { type: 'FIXED', title: '고정지출', icon: Repeat2 },
  { type: 'VARIABLE', title: '변동지출', icon: Shuffle },
]
const amountText = computed(() => Number(form.totalAmount || 0).toLocaleString('ko-KR'))
const errors = computed(() => validateReview(form, children.value))
const locked = computed(() => saving.value || saveUncertain.value)
usePageBusy(locked)
const canSave = computed(
  () => confirmed.value && !errors.value.length && !loading.value && !categoryError.value,
)
const tagLink = computed(() => ({
  name: 'expense-tags',
  query: { month: form.spentAt.slice(0, 7) },
}))

async function load() {
  loading.value = true
  categoryError.value = ''
  try {
    const { data } = await getCategories()
    groups.value = data.data
    if (!groups.value.some((p) => p.children.length))
      categoryError.value = '사용할 수 있는 하위 카테고리가 없어요.'
  } catch {
    categoryError.value = '카테고리를 불러오지 못했어요.'
  } finally {
    loading.value = false
  }
}

function selectGroup(id) {
  if (parentId.value === id) return
  parentId.value = id
  form.categoryId = ''
  form.spendingType = ''
}
function choose(child) {
  form.categoryId = child.categoryId
  form.spendingType = child.defaultSpendingType
}

watch(form, () => {
  confirmed.value = false
  if (!saveUncertain.value) saveError.value = ''
})
async function register() {
  if (saving.value || saved.value || !canSave.value) return
  await submit(buildExpensePayload(form, children.value, confirmed.value))
  if (saved.value) {
    await nextTick()
    doneTitle.value?.focus()
  }
}
async function again() {
  resetSave()
  parentId.value = ''
  confirmed.value = false
  const nextForm = blank()
  Object.assign(form, nextForm)
  paymentDate.value = nextForm.spentAt.slice(0, 10)
  paymentHour.value = nextForm.spentAt.slice(11, 13)
  paymentMinute.value = nextForm.spentAt.slice(14, 16)
  await nextTick()
  merchant.value?.focus()
}
onBeforeRouteLeave(() => !locked.value)
onMounted(load)
</script>

<template>
  <main>
    <header>
      <div>
        <h1>지출 직접 입력</h1>
        <p>결제한 내용과 지출 분류를 입력해 주세요.</p>
      </div>
      <RouterLink :to="{ name: 'expense-upload' }"
        ><ArrowLeft :size="16" /> 이미지로 등록</RouterLink
      >
    </header>
    <section v-if="saved" class="panel done" role="status">
      <CircleCheck :size="40" />
      <h2 ref="doneTitle" tabindex="-1">지출을 등록했어요</h2>
      <strong>{{ form.merchantName.trim() }} · {{ amountText }}원</strong>
      <p>
        {{ form.spentAt.replace('T', ' ') }} · {{ group?.name }} / {{ selected?.name }} · #{{
          form.spendingType === 'FIXED' ? '고정지출' : '변동지출'
        }}
      </p>
      <div class="actions">
        <button type="button" @click="again"><Plus :size="16" />한 건 더 입력</button
        ><RouterLink class="primary" :to="tagLink"
          >지출 내역에서 확인 <ArrowRight :size="16"
        /></RouterLink>
      </div>
    </section>
    <form v-else @submit.prevent="register">
      <fieldset class="panel payment" :disabled="locked">
        <h2><ReceiptText :size="20" />결제 정보</h2>
        <label for="merchant">상호명</label>
        <input
          id="merchant"
          ref="merchant"
          v-model="form.merchantName"
          type="text"
          placeholder="예) 소복 식당"
          maxlength="150"
          required
        />
        <label for="amount">결제 금액</label>
        <div class="amount">
          <input
            id="amount"
            v-model="form.totalAmount"
            type="text"
            inputmode="numeric"
            placeholder="0"
            required
            pattern="[0-9]{1,15}"
            aria-describedby="amount-guide"
          /><b>원</b>
        </div>
        <small
          id="amount-guide"
          :class="{ invalid: form.totalAmount && !/^[0-9]{1,15}$/.test(form.totalAmount) }"
          >쉼표 없이 1원 이상의 정수로 입력해 주세요.</small
        >
        <div class="payment-datetime">
          <div class="payment-date">
            <label for="spent-date">결제 날짜 <small>한국 시간</small></label>
            <input id="spent-date" v-model="paymentDate" type="date" min="1000-01-01" required />
          </div>
          <div>
            <label for="spent-hour">시 (24시간)</label>
            <select id="spent-hour" v-model="paymentHour" required>
              <option v-for="hour in hours" :key="hour" :value="hour">{{ hour }}시</option>
            </select>
          </div>
          <div>
            <label for="spent-minute">분</label>
            <select id="spent-minute" v-model="paymentMinute" required>
              <option v-for="minute in minutes" :key="minute" :value="minute">
                {{ minute }}분
              </option>
            </select>
          </div>
        </div>
      </fieldset>
      <fieldset class="panel classification" :disabled="locked">
        <h2><LayoutGrid :size="20" />지출 분류</h2>
        <p v-if="loading" role="status">카테고리를 불러오고 있어요.</p>
        <div v-else-if="categoryError" role="alert">
          <p>{{ categoryError }}</p>
          <button type="button" @click="load"><RefreshCw :size="15" />다시 시도</button>
        </div>
        <template v-else>
          <h3>상위 카테고리</h3>
          <div class="parents">
            <button
              v-for="p in groups"
              :key="p.categoryId"
              type="button"
              :aria-pressed="parentId === p.categoryId"
              @click="selectGroup(p.categoryId)"
            >
              <component :is="parentIcon(p)" :size="18" />{{ p.name }}
            </button>
          </div>
          <h3>하위 카테고리</h3>
          <p v-if="!group" class="hint">먼저 상위 카테고리를 선택해 주세요.</p>
          <p v-else-if="!children.length">
            하위 항목이 없어요. <RouterLink to="/categories">카테고리 관리로 이동</RouterLink>
          </p>
          <div v-else class="chips">
            <button
              v-for="c in children"
              :key="c.categoryId"
              type="button"
              :aria-pressed="form.categoryId === c.categoryId"
              @click="choose(c)"
            >
              <Check v-if="form.categoryId === c.categoryId" :size="14" />{{ c.name }}
            </button>
          </div>
          <h3>지출 태그</h3>
          <div class="tags">
            <button
              v-for="tag in tags"
              :key="tag.type"
              type="button"
              :disabled="!selected"
              :class="tag.type"
              :aria-pressed="form.spendingType === tag.type"
              @click="form.spendingType = tag.type"
            >
              <component :is="tag.icon" :size="17" />#{{ tag.title }}
            </button>
          </div>
          <small>카테고리 기본값을 적용해요. 여기서 바꾸면 이번 지출에만 반영돼요.</small>
        </template>
      </fieldset>
      <section class="panel finish">
        <div class="summary">
          <span>등록할 금액</span
          ><strong>{{ /^[0-9]{1,15}$/.test(form.totalAmount) ? amountText : '0' }}원</strong>
        </div>
        <label class="confirm"
          ><input type="checkbox" v-model="confirmed" :disabled="locked" />입력한 내용을
          확인했어요.</label
        >
        <button class="primary" type="submit" :disabled="!canSave || saving">
          <Check :size="17" />{{
            saving ? '저장 중…' : saveUncertain ? '같은 요청으로 다시 시도' : '지출 등록하기'
          }}
        </button>
        <p class="message" v-if="saveError || (confirmed && errors.length)" role="alert">
          {{ saveError || errors[0] }}
        </p>
      </section>
    </form>
  </main>
</template>
<style scoped>
main {
  padding: 0;
  margin: 0 auto;
  width: 100%;
  max-width: 1120px;
  min-width: 0;
  overflow-wrap: anywhere;
}
header,
h2,
button,
a,
.confirm,
.finish,
.actions,
.chips,
.summary,
.amount {
  display: flex;
  align-items: center;
  gap: 8px;
}
header,
.finish,
.summary {
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
}
header {
  margin-bottom: 24px;
}
h1,
h2,
h3,
p {
  margin: 0;
}
h1 {
  font-size: 29px;
}
h2 {
  font-size: 18px;
}
h2 svg,
.done > svg {
  color: var(--merged-muted, #3162a2);
}
svg {
  flex-shrink: 0;
}
p,
small,
.summary span {
  color: var(--merged-muted, #576e89);
  font-size: 14px;
  line-height: 1.6;
}
p,
small {
  margin-top: 7px;
}
small {
  display: block;
  font-size: 13px;
}
a {
  color: var(--merged-text, #27558e);
  text-decoration: none;
  font-weight: 600;
  font-size: 14px;
}
a:hover {
  text-decoration: underline;
}
form {
  display: grid;
  grid-template-columns: minmax(0, 0.85fr) minmax(0, 1.15fr);
  gap: 18px;
}
.panel {
  margin: 0;
  min-width: 0;
  padding: 24px;
  border-radius: 16px;
  background: var(--surface);
  border: 1px solid var(--merged-border, #dee7f2);
  box-shadow: 0 4px 16px var(--merged-shadow, #1e4d8105);
}
label,
h3 {
  display: block;
  margin: 24px 0 10px;
  font-size: 14px;
  font-weight: 600;
}
label small {
  display: inline;
  margin-left: 5px;
  font-weight: 400;
}
input,
select,
button {
  color: inherit;
  font: inherit;
  min-width: 0;
}
.payment input,
.payment select,
.amount,
.hint {
  background: var(--merged-surface, #fff);
  border: 1px solid var(--merged-border, #d0dceb);
  padding: 0 13px;
  height: 48px;
  border-radius: 9px;
  width: 100%;
  font-size: 15px;
}
input::placeholder {
  color: var(--merged-muted, #768ba4);
}
.payment-datetime {
  display: grid;
  grid-template-columns: minmax(0, 1.8fr) minmax(0, 1fr) minmax(0, 1fr);
  gap: 12px;
}
@media (max-width: 540px) {
  .payment-datetime {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .payment-date {
    grid-column: 1 / -1;
  }
}
.amount b {
  font-size: 15px;
}
.amount input {
  font-size: 23px;
  flex: 1;
  border: 0;
  height: 44px;
  padding: 0;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  outline: none;
}
.amount:focus-within,
:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
.hint {
  display: flex;
  align-items: center;
  background: var(--merged-surface, #f6f8fc);
  font-size: 13px;
  border-style: dashed;
  height: auto;
  min-height: 38px;
}
.parents,
.tags {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}
.tags {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
button,
.primary {
  background: var(--merged-surface, #fff);
  border: 1px solid var(--merged-border, #d7e2ef);
  color: var(--merged-text, #3f5b7d);
  cursor: pointer;
  border-radius: 9px;
  font-size: 14px;
  justify-content: center;
  padding: 11px;
  font-weight: 600;
}
button:hover:not(:disabled) {
  border-color: var(--merged-border, #739ad2);
  background: var(--merged-surface, #f5f8fe);
}
button:disabled {
  cursor: default;
  opacity: 0.6;
}
button[aria-pressed='true'],
button[aria-pressed='true']:hover:not(:disabled) {
  color: var(--merged-text, #225aa3);
  border-color: var(--merged-border, #87ace5);
  background: var(--merged-soft, #eaf2ff);
}
.parents button {
  flex-direction: column;
  font-size: 13px;
  padding: 11px 4px;
  overflow-wrap: anywhere;
}
.chips,
.actions {
  flex-wrap: wrap;
}
.chips button {
  padding: 8px 13px;
  border-radius: 20px;
  max-width: 100%;
}
.FIXED[aria-pressed='true'],
.FIXED[aria-pressed='true']:hover:not(:disabled) {
  background: var(--merged-surface, #f3effe);
  border-color: var(--merged-border, #b7a0d7);
  color: var(--merged-muted, #6a469b);
}
.finish {
  grid-column: 1/-1;
}
.confirm {
  margin: 0;
  cursor: pointer;
  font-weight: 500;
}
.confirm input {
  accent-color: var(--primary);
  width: 17px;
  height: 17px;
  margin: 0;
}
.summary {
  margin-right: auto;
}
.summary strong {
  font-size: 22px;
}
.primary,
.primary:hover:not(:disabled) {
  background: var(--merged-primary, #1b4278);
  border: 1px solid var(--merged-border, #1b4278);
  color: var(--on-primary);
  padding: 14px 23px;
}
.primary:hover:not(:disabled) {
  background: var(--merged-primary, #113464);
  text-decoration: none;
}
.message,
.invalid {
  color: var(--merged-danger, #a33434);
}
.message {
  flex-basis: 100%;
  margin: 0;
}
.done {
  text-align: center;
  padding: 48px 20px;
}
.done h2,
.actions {
  justify-content: center;
  margin: 18px 0;
}
.actions {
  margin-top: 28px;
}
@media (max-width: 800px) {
  form {
    grid-template-columns: minmax(0, 1fr);
  }
  .panel {
    padding: 20px;
  }
  .finish .primary {
    width: 100%;
  }
  main {
    padding-top: 22px;
  }
  h1 {
    font-size: 25px;
  }
}
@media (max-width: 470px) {
  .parents {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .panel {
    padding: 16px;
  }
  .tags button {
    font-size: 13px;
    padding: 11px 4px;
  }
  .summary {
    width: 100%;
  }
  .amount input {
    font-size: 18px;
  }
}
</style>
