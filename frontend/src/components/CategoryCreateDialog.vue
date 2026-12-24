<script setup>
import { nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { createCategory, updateCategory } from '@/api/category'
import CategoryIconPicker from './CategoryIconPicker.vue'
import { categoryIcons } from './categoryIcons'

defineProps({ parents: { type: Array, required: true } })
const emit = defineEmits(['created', 'updated'])
const router = useRouter()
const dialog = ref(null)
const input = ref(null)
const parentId = ref(null)
const name = ref('')
const editing = ref(null)
const iconKey = ref('SHAPES')
const spendingType = ref('VARIABLE')
const saving = ref(false)
const error = ref('')

// 상위 추가는 부모 없이, 하위 추가는 현재 선택한 부모로 시작한다.
async function open(id = null, item = null) {
  parentId.value = id
  editing.value = item
  iconKey.value = categoryIcons[item?.iconKey]?.icon ? item.iconKey : 'SHAPES'
  name.value = item?.name ?? ''
  spendingType.value = item?.defaultSpendingType ?? 'VARIABLE'
  error.value = ''
  await nextTick()
  dialog.value.showModal()
  input.value.focus()
}

defineExpose({ open })

async function submit() {
  if (saving.value) return
  if (!name.value.trim()) {
    error.value = '카테고리 이름을 입력해주세요.'
    input.value.focus()
    return
  }
  error.value = ''
  saving.value = true
  try {
    const payload = {
      name: name.value.trim(),
      iconKey: parentId.value === null ? iconKey.value : null,
      defaultSpendingType: parentId.value === null ? null : spendingType.value,
    }
    const response = editing.value
      ? await updateCategory(editing.value.categoryId, payload)
      : await createCategory({ ...payload, parentId: parentId.value })
    dialog.value.close()
    emit(editing.value ? 'updated' : 'created', response.data.data)
  } catch (err) {
    const status = err.response?.status
    if (status === 401) {
      dialog.value.close()
      await router.replace('/login')
      return
    }
    error.value =
      err.response?.data?.message || '저장 결과를 확인할 수 없어요. 목록을 새로고침해주세요.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <dialog ref="dialog" aria-labelledby="create-title" @cancel="saving && $event.preventDefault()">
    <form @submit.prevent="submit">
      <h2 id="create-title">
        {{ parentId === null ? '상위' : '하위' }} 카테고리 {{ editing ? '수정' : '추가' }}
      </h2>
      <p v-if="!editing">추가한 카테고리는 나에게만 보여요.</p>
      <div v-if="parentId === null" class="preview">
        <component :is="categoryIcons[iconKey].icon" :size="20" aria-hidden="true" />
        {{ name.trim() || '카테고리 미리보기' }}
      </div>
      <label v-if="parentId !== null">
        상위 카테고리
        <select v-model="parentId" :disabled="saving || !!editing">
          <option v-for="parent in parents" :key="parent.categoryId" :value="parent.categoryId">
            {{ parent.name }}
          </option>
        </select>
      </label>
      <label>
        카테고리 이름
        <input
          ref="input"
          v-model="name"
          maxlength="80"
          required
          :disabled="saving"
          :placeholder="parentId === null ? '예) 반려동물' : '예) 간식'"
        />
      </label>
      <CategoryIconPicker v-if="parentId === null" v-model="iconKey" :disabled="saving" />
      <fieldset v-else :disabled="saving">
        <legend>기본 해시태그</legend>
        <label
          ><input v-model="spendingType" type="radio" name="tag" value="VARIABLE" /> 변동지출</label
        >
        <label
          ><input v-model="spendingType" type="radio" name="tag" value="FIXED" /> 고정지출</label
        >
      </fieldset>
      <p v-if="error" role="alert" class="error-message">{{ error }}</p>
      <footer>
        <button type="button" :disabled="saving" @click="dialog.close()">취소</button>
        <button type="submit" :disabled="saving">
          {{ saving ? '저장 중…' : editing ? '저장' : '등록' }}
        </button>
      </footer>
    </form>
  </dialog>
</template>

<style scoped>
dialog {
  color: inherit;
  width: min(410px, 92%);
  padding: 24px;
  border: 0;
  border-radius: 16px;
}
dialog::backdrop {
  background: rgb(16 40 63 / 45%);
}
.preview {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 18px;
  padding: 13px;
  color: var(--on-primary);
  background: var(--merged-primary, #315e87);
  font-weight: 600;
  border-radius: 8px;
  overflow-wrap: anywhere;
}
.preview svg {
  flex-shrink: 0;
}
h2 {
  margin: 0;
  font-size: 21px;
}
p {
  margin: 8px 0 0;
  font-size: 14px;
}
form > label,
fieldset {
  display: block;
  margin: 22px 0 0;
  padding: 0;
  border: 0;
  font-size: 14px;
  font-weight: 600;
}
select,
input:not([type='radio']) {
  display: block;
  margin-top: 8px;
  width: 100%;
  padding: 11px;
  border-radius: 8px;
  border: 1px solid var(--merged-border, #a8bfd5);
  background: var(--surface);
  font: inherit;
  font-weight: 400;
  color: inherit;
}
fieldset label {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  margin-right: 12px;
  gap: 4px;
  font-weight: 400;
}
input[type='radio'] {
  accent-color: var(--primary);
}
footer {
  display: flex;
  gap: 10px;
  margin-top: 22px;
}
button {
  flex: 1;
  min-height: 46px;
  border: none;
  border-radius: 8px;
  background: var(--merged-soft, #e5eff8);
  color: var(--merged-text, #315e87);
  font: inherit;
  cursor: pointer;
}
button[type='submit'] {
  background: var(--merged-primary, #315e87);
  color: var(--on-primary);
}
button:disabled {
  opacity: 0.65;
  cursor: wait;
}
</style>
