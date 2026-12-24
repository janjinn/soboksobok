<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  Check,
  ChevronDown,
  LockKeyhole,
  Pencil,
  Plus,
  RotateCcw,
  Trash2,
  SlidersHorizontal,
} from '@lucide/vue'
import { categoryIcons, parentIcon } from './categoryIcons'
import CategoryIconPicker from './CategoryIconPicker.vue'
import SpendingTag from './SpendingTag.vue'
import { updateCategory } from '@/api/category'

const props = defineProps({ item: { type: Object, required: true }, savingTag: Boolean })
const overrides = computed(() =>
  props.item.children.filter(
    (child) => child.baseType && child.defaultSpendingType !== child.baseType,
  ),
)
const emit = defineEmits(['updated', 'edit', 'remove', 'add', 'tag', 'restore-all'])
function restoreTag(event) {
  const value = event.target.value
  event.target.value = ''
  if (value === 'all') return emit('restore-all', overrides.value)
  const child = overrides.value.find((item) => String(item.categoryId) === value)
  if (child) emit('tag', child, child.baseType)
}
const router = useRouter()
const name = ref(props.item.name)
const icon = ref(categoryIcons[props.item.iconKey]?.icon ? props.item.iconKey : 'SHAPES')
const picking = ref(false)
const saving = ref(false)
const error = ref('')
const changed = computed(
  () => name.value.trim() !== props.item.name || icon.value !== (props.item.iconKey ?? 'SHAPES'),
)
async function save() {
  if (saving.value || !changed.value || !name.value.trim()) return
  saving.value = true
  error.value = ''
  try {
    const response = await updateCategory(props.item.categoryId, {
      name: name.value.trim(),
      iconKey: icon.value,
    })
    name.value = response.data.data.name
    picking.value = false
    emit('updated', response.data.data)
  } catch (err) {
    if (err.response?.status === 401) await router.replace('/login')
    else error.value = err.response?.data?.message || '변경 사항을 저장하지 못했어요.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="detail" aria-label="카테고리 설정">
    <header>
      <h2><SlidersHorizontal :size="18" />카테고리 설정</h2>
      <small v-if="!item.custom"><LockKeyhole :size="13" />기본 항목</small>
    </header>
    <form v-if="item.custom" @submit.prevent="save">
      <label for="parent-name">카테고리 이름</label>
      <div class="edit">
        <button
          type="button"
          class="choose"
          aria-label="아이콘 변경"
          :aria-expanded="picking"
          :disabled="saving"
          @click="picking = !picking"
        >
          <component :is="categoryIcons[icon].icon" :size="20" /><ChevronDown :size="13" />
        </button>
        <input id="parent-name" v-model="name" maxlength="80" required :disabled="saving" />
      </div>
      <CategoryIconPicker v-if="picking" v-model="icon" :disabled="saving" />
      <p v-if="error" role="alert">{{ error }}</p>
      <button class="solid" :disabled="!changed || saving || !name.trim()">
        <Check :size="17" />{{ saving ? '저장 중…' : '변경 사항 저장' }}
      </button>
    </form>
    <template v-else>
      <div class="readonly"><component :is="parentIcon(item)" :size="21" />{{ item.name }}</div>
    </template>
    <div class="subhead">
      <h3>
        하위 카테고리 <b>{{ item.children.length }}</b>
      </h3>
      <span v-if="!overrides.length">기본 지출 태그</span>
      <button
        v-else-if="overrides.length === 1"
        class="reset-tag"
        :disabled="savingTag"
        :aria-label="overrides[0].name + ' 기본값 복원'"
        :title="overrides[0].name + ' 기본값 복원'"
        @click="emit('tag', overrides[0], overrides[0].baseType)"
      >
        <RotateCcw :size="14" />기본값 복원
      </button>
      <label v-else class="reset-tag">
        <RotateCcw :size="14" />기본값 복원<ChevronDown :size="14" />
        <select aria-label="기본값 복원할 항목 선택" :disabled="savingTag" @change="restoreTag">
          <option value="" disabled selected>복원할 항목 선택</option>
          <option value="all">전체 항목</option>
          <option v-for="child in overrides" :key="child.categoryId" :value="child.categoryId">
            {{ child.name }}
          </option>
        </select>
      </label>
    </div>
    <ul>
      <li v-for="child in item.children" :key="child.categoryId">
        <div class="name">{{ child.name }}<em v-if="child.custom">내 항목</em></div>
        <div v-if="child.custom" class="tools">
          <button
            :disabled="savingTag"
            :aria-label="child.name + ' 수정'"
            title="수정"
            @click="emit('edit', child)"
          >
            <Pencil :size="16" />
          </button>
          <button
            :disabled="savingTag"
            :aria-label="child.name + ' 삭제'"
            title="삭제"
            @click="emit('remove', child)"
          >
            <Trash2 :size="16" />
          </button>
        </div>
        <SpendingTag
          :label="child.name"
          :model-value="child.defaultSpendingType"
          :disabled="savingTag"
          @update:model-value="emit('tag', child, $event)"
        />
      </li>
    </ul>
    <p v-if="!item.children.length">아직 하위 카테고리가 없어요.</p>
    <p v-else>태그는 선택하면 바로 저장돼요. 내 항목은 추가할 때 선택한 태그로 복원돼요.</p>
    <button class="solid" @click="emit('add')"><Plus :size="17" />하위 카테고리 추가</button>
    <footer v-if="item.custom">
      <button class="remove" :disabled="saving || savingTag" @click="emit('remove', item)">
        <Trash2 :size="15" />상위 카테고리 삭제
      </button>
      <p v-if="item.children.length">
        삭제 시 하위 카테고리 {{ item.children.length }}개도 함께 삭제돼요.
      </p>
    </footer>
  </section>
</template>

<style scoped>
.detail {
  background: var(--surface);
  border: 1px solid var(--merged-border, #b5cced);
  border-radius: 16px;
  padding: 24px;
  box-shadow: 0 4px 18px var(--merged-shadow, #17376b06);
}
header,
h2,
small,
.edit,
.readonly,
.subhead,
li,
.tools,
button {
  display: flex;
  align-items: center;
  gap: 8px;
}
header,
.subhead {
  justify-content: space-between;
}
header {
  margin-bottom: 24px;
}
h2,
h3 {
  margin: 0;
  font-size: 18px;
}
h2 svg,
b {
  color: var(--merged-muted, #3366a9);
}
h3,
label,
.readonly,
.name {
  font-size: 14px;
  font-weight: 600;
}
small,
.subhead span,
p {
  font-size: 13px;
  line-height: 1.65;
  color: var(--merged-muted, #596f8a);
}
small {
  gap: 4px;
}
p {
  margin: 10px 0 0;
}
input,
.readonly,
.choose {
  padding: 12px;
  border-radius: 9px;
  border: 1px solid var(--merged-border, #d6e0ed);
  color: inherit;
  font-size: 15px;
  min-height: 46px;
}
.readonly {
  background: var(--merged-surface, #f6f9fe);
  gap: 12px;
}
.edit {
  margin-top: 8px;
}
input {
  min-width: 0;
  flex: 1;
}
button {
  cursor: pointer;
  background: var(--surface);
  color: var(--merged-text, #42648a);
  font: inherit;
  font-size: 14px;
  border: 0;
  justify-content: center;
}
button:hover {
  background: var(--merged-soft, #eaf1fb);
}
button.choose {
  border: 1px solid var(--merged-border, #ccd9ed);
  padding: 10px;
}
.solid {
  margin-top: 18px;
  width: 100%;
  font-weight: 600;
  background: var(--merged-primary, #1c4075);
  color: var(--on-primary);
  min-height: 45px;
  border-radius: 9px;
}
.solid:hover {
  background: var(--merged-primary, #132f56);
}
.subhead {
  margin-top: 26px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--merged-border, #e2eaf5);
}
ul {
  margin: 0;
  padding: 0;
}
li {
  min-height: 55px;
  padding: 8px 0;
  border-bottom: 1px solid var(--merged-border, #eef2f8);
  flex-wrap: wrap;
}
.name {
  flex: 1;
  min-width: 75px;
  overflow-wrap: anywhere;
}
em {
  font-size: 11px;
  color: var(--merged-muted, #496b98);
  font-style: normal;
  white-space: nowrap;
  margin-left: 5px;
}
.reset-tag {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--merged-muted, #285eaa);
  font-size: 13px;
  font-weight: 600;
  padding: 0 4px;
  min-height: 28px;
  border-radius: 6px;
  white-space: nowrap;
}
.reset-tag:hover,
.reset-tag:focus-within {
  background: var(--merged-surface, #edf5ff);
}
.reset-tag:focus-within {
  outline: 2px solid var(--focus);
}
.reset-tag select {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  opacity: 0;
  cursor: pointer;
}
.tools {
  gap: 2px;
}
.tools button {
  border-radius: 6px;
  width: 34px;
  height: 34px;
}
.tools button:last-child:hover,
.remove:hover {
  background: var(--merged-surface, #fff0f0);
  color: var(--merged-danger, #ad3341);
}
footer {
  text-align: center;
  margin-top: 18px;
}
.remove {
  margin: auto;
  font-size: 13px;
  min-height: 36px;
  border-radius: 6px;
  color: var(--merged-danger, #ac3344);
}
button:disabled {
  background: var(--merged-soft, #eff3f8);
  color: var(--merged-muted, #647489);
  cursor: not-allowed;
}
footer p {
  margin: 4px 0 0;
  font-size: 12px;
}
[role='alert'] {
  color: var(--merged-danger, #a4293c);
}
@media (max-width: 550px) {
  .detail {
    padding: 16px;
  }
  li {
    gap: 5px;
  }
  .name {
    min-width: 60px;
  }
  .tools {
    gap: 0;
  }
}
</style>
