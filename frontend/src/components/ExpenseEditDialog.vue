<script setup>
import { computed, onMounted, ref } from 'vue'
import dayjs from 'dayjs'
import {
  getExpense,
  updateExpense,
  deleteExpense,
  adjustExpense,
  undoAdjustment,
} from '@/api/expense'
import ExpenseReviewForm from './ExpenseReviewForm.vue'

const props = defineProps({ id: { type: Number, required: true } })
const emit = defineEmits(['close', 'done'])
const dialog = ref(null)
const row = ref(null)
const items = ref([])
const history = ref([])
const busy = ref(false)
const dirty = ref(false)
const error = ref('')
const mode = ref('edit')
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date())
const date = ref(today)
const amount = ref('')
const refunds = ref({})
const remaining = computed(() => row.value.totalAmount - row.value.adjustedAmount)
const lines = computed(() =>
  items.value
    .map((i) => ({ itemId: i.itemId, amount: Number(refunds.value[i.itemId]) }))
    .filter((i) => i.amount > 0),
)
const total = computed(() =>
  items.value.length ? lines.value.reduce((s, i) => s + i.amount, 0) : Number(amount.value),
)
const money = (n) => n.toLocaleString('ko-KR') + '원'
const originalDate = computed(() => dayjs(row.value.spentAt).format('YYYY-MM-DD'))

onMounted(async () => {
  dialog.value.showModal()
  try {
    const { data } = await getExpense(props.id)
    row.value = data.data.expense
    items.value = data.data.items
    history.value = data.data.adjustments
    if (row.value.transactionType !== 'PAYMENT') mode.value = 'undo'
    else if (row.value.adjustedAmount) mode.value = 'refund'
  } catch (e) {
    error.value =
      e.response?.data?.message || '거래를 불러오지 못했어요. 창을 닫고 다시 시도해주세요.'
  }
})

function undo(entry) {
  if (window.confirm(entry.date + '의 ' + money(entry.amount) + ' 차감 기록을 되돌릴까요?')) {
    run(() => undoAdjustment(props.id, entry.expenseId))
  }
}
function switchMode() {
  mode.value = mode.value === 'edit' ? 'refund' : 'edit'
  error.value = ''
}
function close() {
  if (!busy.value && (!dirty.value || window.confirm('저장하지 않은 변경사항을 버릴까요?')))
    emit('close')
}
function fillRemaining() {
  amount.value = remaining.value
  for (const item of items.value) refunds.value[item.itemId] = item.itemAmount - item.adjustedAmount
}

async function run(action, targetDate = originalDate.value) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const response = await action()
    emit('done', targetDate, response.data.message)
  } catch (e) {
    error.value =
      e.response?.data?.message || '처리 결과를 확인할 수 없어요. 창을 닫고 새로고침해주세요.'
    dialog.value.scrollTop = 0
  } finally {
    busy.value = false
  }
}
function update(body) {
  run(() => updateExpense(props.id, body), body.spentAt.slice(0, 10))
}
function remove() {
  if (
    window.confirm(
      row.value.merchantName +
        ' ' +
        money(row.value.totalAmount) +
        ' 거래와 상품을 삭제할까요? 복구할 수 없어요.',
    )
  )
    run(() => deleteExpense(props.id))
}
function adjust(cancel) {
  const value = cancel ? row.value.totalAmount : total.value
  const day = cancel ? originalDate.value : date.value
  const type = cancel ? '취소' : '환불'
  if (!window.confirm(day + '에 ' + money(value) + '을 ' + type + '로 기록할까요?')) return
  run(
    () =>
      adjustExpense(props.id, {
        transactionType: cancel ? 'CANCEL' : 'REFUND',
        date: day,
        amount: value,
        expectedRemaining: remaining.value,
        items: cancel ? [] : lines.value,
      }),
    day,
  )
}
</script>

<template>
  <dialog ref="dialog" aria-labelledby="edit-title" @cancel.prevent="close">
    <header>
      <h2 id="edit-title">
        {{ mode === 'edit' ? '지출 수정' : mode === 'undo' ? '처리 기록 되돌리기' : '환불·취소' }}
      </h2>
      <button :disabled="busy" @click="close">닫기</button>
    </header>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="!row && !error" role="status">거래를 불러오고 있어요.</p>
    <template v-if="row">
      <div class="receipt">
        <strong>{{ row.merchantName }} · {{ money(row.totalAmount) }}</strong>
        <small
          >{{ originalDate }} ·
          {{
            row.transactionType === 'PAYMENT'
              ? '결제'
              : row.transactionType === 'REFUND'
                ? '환불'
                : '취소'
          }}</small
        >
      </div>
      <template v-if="mode === 'undo'">
        <p>
          이 차감 기록만 삭제하고 원래 결제의 잔액을 복원해요. 실제 카드 거래에는 영향이 없어요.
        </p>
        <button
          class="primary"
          :disabled="busy"
          @click="run(() => undoAdjustment(row.originalExpenseId, id))"
        >
          기록 되돌리기
        </button>
      </template>
      <template v-else>
        <div v-if="!row.adjustedAmount" class="actions">
          <button :disabled="busy" @click="switchMode">
            {{ mode === 'edit' ? '환불·취소' : '수정으로 돌아가기' }}
          </button>
          <button v-if="mode === 'edit'" class="danger" :disabled="busy" @click="remove">
            지출 삭제
          </button>
        </div>
        <ExpenseReviewForm
          v-show="mode === 'edit'"
          v-if="!row.adjustedAmount"
          editing
          :busy="busy"
          :result="{ ...row, category: row, items: items.map((i) => ({ ...i, category: i })) }"
          @dirty="dirty = true"
          @update="update"
        />
        <template v-if="mode === 'refund'">
          <p>가계부에만 기록돼요. 카드사나 판매자에게 요청을 보내지 않아요.</p>
          <p v-if="dirty" role="alert">
            수정 중인 내용은 저장되지 않아요. 기존 결제 기준으로 처리합니다.
          </p>
          <p v-if="row.adjustedAmount">
            {{ row.cancelled ? '취소' : '환불' }} 누계 {{ money(row.adjustedAmount) }} · 수정이나
            삭제는 처리 기록을 모두 되돌린 뒤 가능해요.
          </p>
          <div class="actions" v-for="entry in history" :key="entry.expenseId">
            <p>
              {{ entry.date }} · {{ entry.transactionType === 'REFUND' ? '환불' : '취소' }}
              {{ money(entry.amount) }}
            </p>
            <button :disabled="busy" @click="undo(entry)">되돌리기</button>
          </div>
          <form v-if="remaining > 0" @submit.prevent="adjust(false)">
            <fieldset :disabled="busy">
              <legend>환불 가능 {{ money(remaining) }}</legend>
              <label
                >환불일<input v-model="date" type="date" :min="originalDate" :max="today" required
              /></label>
              <button type="button" @click="fillRemaining">남은 금액 전부 입력</button>
              <label v-if="!items.length"
                >환불 금액 (원)<input
                  v-model="amount"
                  type="number"
                  inputmode="numeric"
                  required
                  min="1"
                  :max="remaining"
              /></label>
              <template v-else>
                <p>돌려받은 상품만 금액을 입력하세요.</p>
                <label v-for="item in items" :key="item.itemId"
                  >{{ item.itemName }} · 최대 {{ money(item.itemAmount - item.adjustedAmount) }}
                  <input
                    v-model="refunds[item.itemId]"
                    placeholder="0"
                    type="number"
                    inputmode="numeric"
                    min="0"
                    :max="item.itemAmount - item.adjustedAmount"
                    :disabled="item.itemAmount === item.adjustedAmount"
                  />
                </label>
              </template>
              <button class="primary" :disabled="!(total > 0 && total <= remaining)">
                {{ money(total) }} 환불 기록
              </button>
            </fieldset>
          </form>
          <div v-if="!row.adjustedAmount" class="cancel">
            <p>결제 자체가 취소됐다면 결제일에 전액을 차감해요.</p>
            <button class="danger" :disabled="busy" @click="adjust(true)">결제 전액 취소</button>
          </div>
        </template>
      </template>
    </template>
  </dialog>
</template>

<style scoped>
dialog {
  width: min(540px, 94vw);
  max-height: 88dvh;
  box-sizing: border-box;
  border: 0;
  border-radius: 18px;
  padding: 0 22px 24px;
  color: var(--merged-text, #19395f);
  overflow-wrap: anywhere;
}
dialog::backdrop {
  background: var(--merged-overlay, #10274666);
}
header,
.actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
header {
  position: sticky;
  top: 0;
  background: var(--surface);
  padding: 16px 0;
  z-index: 1;
}
h2 {
  margin: 0;
  font-size: 21px;
}
.receipt {
  padding: 15px;
  background: var(--merged-surface, #f2f6fb);
  border-radius: 12px;
  margin-bottom: 14px;
}
small,
label,
input {
  display: block;
}
small,
p {
  color: var(--merged-muted, #506984);
  font-size: 14px;
  line-height: 1.6;
  margin-top: 6px;
}
fieldset {
  border: 0;
  padding: 0;
  margin: 16px 0;
  min-width: 0;
}
legend {
  font-weight: 700;
}
label {
  margin: 16px 0;
  font-size: 14px;
}
input,
button {
  border-radius: 9px;
  padding: 11px 13px;
  font: inherit;
  box-sizing: border-box;
}
input {
  margin-top: 6px;
  border: 1px solid var(--merged-border, #cadbe9);
  width: 100%;
  min-width: 0;
  background: var(--surface);
}
button {
  cursor: pointer;
  border: 0;
  color: var(--merged-text, #245694);
  background: var(--merged-soft, #edf4fc);
  font-size: 14px;
  font-weight: 600;
}
button:disabled {
  opacity: 0.55;
  cursor: default;
}
.primary {
  background: var(--merged-primary, #1c4075);
  color: var(--on-primary);
  width: 100%;
  margin-top: 8px;
}
.danger,
[role='alert'] {
  color: var(--merged-danger, #a52e42);
  background: var(--merged-surface, #fff1f2);
}
.cancel {
  border-top: 1px solid var(--merged-border, #dde7f0);
  padding-top: 12px;
}
</style>
