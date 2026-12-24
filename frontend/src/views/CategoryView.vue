<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  Bus,
  ChevronLeft,
  HeartPulse,
  House,
  Plus,
  Shapes,
  ShoppingBag,
  Smartphone,
  Ticket,
  Utensils,
} from '@lucide/vue'
import { getCategories } from '@/api/category'
import CategoryCreateDialog from '@/components/CategoryCreateDialog.vue'
import { categoryIcons } from '@/components/categoryIcons'

const router = useRouter()
const categories = ref([])
const selectedId = ref(null)
const dialog = ref(null)
const notice = ref('')
const loading = ref(true)
const errorMessage = ref('')
const icons = {
  식비: Utensils,
  쇼핑: ShoppingBag,
  교통: Bus,
  '주거·공과금': House,
  '통신·구독': Smartphone,
  여가: Ticket,
  건강: HeartPulse,
}
const tags = { FIXED: '#고정지출', VARIABLE: '#변동지출' }

// 상위 항목을 바꿀 때는 이미 받은 children을 사용한다.
const selected = computed(() =>
  categories.value.find((item) => item.categoryId === selectedId.value),
)
const total = computed(() => categories.value.reduce((sum, item) => sum + item.children.length, 0))

async function loadCategories() {
  loading.value = true
  errorMessage.value = ''
  try {
    const response = await getCategories()
    categories.value = response.data.data
    selectedId.value = categories.value[0]?.categoryId ?? null
  } catch (error) {
    if (error.response?.status === 401) {
      await router.replace('/login')
      return
    }
    errorMessage.value = '카테고리를 불러오지 못했어요.'
  } finally {
    loading.value = false
  }
}

// 서버가 반환한 ID로 목록에 추가하고 해당 상위를 선택한다.
function onCreated(item) {
  if (item.parentId == null) {
    categories.value.push({ ...item, children: [] })
    selectedId.value = item.categoryId
  } else {
    const parent = categories.value.find((entry) => entry.categoryId === item.parentId)
    parent.children.push(item)
    selectedId.value = parent.categoryId
  }
  notice.value = '‘' + item.name + '’ 카테고리를 추가했어요.'
}

function selectParent(id) {
  selectedId.value = id
  notice.value = ''
}

function onIconChanged(id, key) {
  const parent = categories.value.find((item) => item.categoryId === id)
  parent.iconKey = key
  notice.value = '‘' + parent.name + '’ 아이콘을 변경했어요.'
}

onMounted(loadCategories)
</script>

<template>
  <main class="catalog">
    <RouterLink to="/" class="back"
      ><ChevronLeft :size="18" aria-hidden="true" /> 홈으로</RouterLink
    >
    <header>
      <h1>지출 카테고리</h1>
      <button v-if="!loading && !errorMessage" type="button" class="add" @click="dialog.open()">
        <Plus :size="17" aria-hidden="true" /> 상위 추가
      </button>
    </header>
    <CategoryCreateDialog ref="dialog" :parents="categories" @created="onCreated" @icon-changed="onIconChanged" />
    <p v-if="notice" role="status" class="notice">{{ notice }}</p>
    <p v-if="loading" role="status">목록을 불러오는 중이에요.</p>
    <div v-else-if="errorMessage" role="alert">
      <p>{{ errorMessage }}</p>
      <button type="button" @click="loadCategories">다시 시도</button>
    </div>
    <p v-else-if="!selected" role="status">등록된 카테고리가 없어요.</p>
    <template v-else>
      <p class="summary">상위 {{ categories.length }}개 · 하위 {{ total }}개</p>
      <div class="panel">
        <section aria-label="상위 카테고리" class="parents">
          <button
            v-for="item in categories"
            :key="item.categoryId"
            type="button"
            :aria-pressed="item.categoryId === selectedId"
            aria-controls="children"
            @click="selectParent(item.categoryId)"
          >
            <component
              :is="item.custom ? categoryIcons[item.iconKey]?.icon || Shapes : icons[item.name] || Shapes"
              :size="19"
              aria-hidden="true"
            />
            <span class="item-name">{{ item.name }}</span>
            <small v-if="item.custom" class="personal">내 항목</small>
          </button>
        </section>
        <section id="children" aria-live="polite" aria-labelledby="current">
          <header>
            <h2 id="current">
              {{ selected.name }} <small>{{ selected.children.length }}개</small>
            </h2>
            <button v-if="selected.custom" type="button" @click="dialog.open(null, selected)">아이콘 변경</button>
            <button type="button" @click="dialog.open(selected.categoryId)">
              <Plus :size="17" aria-hidden="true" /> 하위 추가
            </button>
          </header>
          <p v-if="!selected.children.length">등록된 하위 카테고리가 없어요.</p>
          <table v-else>
            <thead>
              <tr>
                <th scope="col">하위 카테고리</th>
                <th scope="col">기본 해시태그</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="child in selected.children" :key="child.categoryId">
                <th scope="row">
                  {{ child.name }} <small v-if="child.custom" class="personal">내 항목</small>
                </th>
                <td>
                  <span :class="child.defaultSpendingType">{{
                    tags[child.defaultSpendingType] || '미지정'
                  }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </section>
      </div>
    </template>
  </main>
</template>

<style scoped>
.catalog {
  width: min(840px, 92%);
  margin: 0 auto;
  padding: 40px 0;
  overflow-wrap: anywhere;
}
.back {
  display: inline-flex;
  align-items: center;
  text-decoration: none;
  color: #315e87;
  font-size: 15px;
  min-height: 40px;
}
h1 {
  margin: 0;
  font-size: 28px;
}
header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 12px 0;
}
header button {
  flex-shrink: 0;
  font-size: 14px;
  gap: 4px;
}
button.add {
  background: #315e87;
  color: white;
}
button.add:hover {
  background: #214568;
}
.item-name {
  text-align: left;
  min-width: 0;
}
.personal {
  color: inherit;
  font-size: 12px;
  white-space: nowrap;
}
.notice {
  color: #146456;
}
.summary {
  margin: 0 0 24px;
  color: #506d87;
}
.panel {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr);
  background: white;
  border: 1px solid #dce7f0;
  border-radius: 16px;
}
.parents {
  display: grid;
  gap: 4px;
  align-content: start;
  padding: 16px;
  border-right: 1px solid #dce7f0;
}
button {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  min-height: 46px;
  border: 0;
  border-radius: 8px;
  background: #f0f6fc;
  color: #315e87;
  font: inherit;
  cursor: pointer;
}
.parents button {
  background: white;
}
button:hover {
  background: #e5eff8;
}
button[aria-pressed='true'] {
  background: #315e87;
  color: white;
  font-weight: 600;
}
button svg {
  flex-shrink: 0;
}
#children {
  padding: 28px;
}
h2 {
  flex: 1 1 120px;
  margin: 0;
  min-width: 0;
  font-size: 22px;
}
small {
  color: #506d87;
  font-size: 14px;
  font-weight: 400;
}
table {
  width: 100%;
  border-collapse: collapse;
  text-align: left;
}
thead {
  color: #506d87;
  font-size: 14px;
}
th,
td {
  padding: 14px 0;
  border-bottom: 1px solid #e5eff8;
}
tbody th {
  font-weight: 500;
}
th:last-child,
td {
  text-align: right;
  white-space: nowrap;
}
td span {
  display: inline-block;
  font-size: 13px;
  padding: 5px 10px;
  border-radius: 14px;
}
.FIXED {
  color: #285783;
  background: #e2effc;
}
.VARIABLE {
  color: #146456;
  background: #dff5ed;
}
@media (max-width: 660px) {
  h1 {
    font-size: 22px;
  }
  .parents button {
    flex-wrap: wrap;
  }
  .catalog {
    padding: 12px 0;
  }
  .panel {
    display: block;
  }
  .parents {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    border: 0;
    border-bottom: 1px solid #dce7f0;
    padding: 10px;
  }
  button {
    font-size: 14px;
    padding: 8px;
    gap: 6px;
  }
  #children {
    padding: 16px;
    font-size: 14px;
  }
}
</style>
