import {
  House,
  LayoutGrid,
  ScanLine,
  ReceiptText,
  Target,
  ChartPie,
  FileText,
  UserRound,
} from '@lucide/vue'

// 로그인 후 사용하는 화면은 이 목록에 추가한다. meta.menu가 있는 화면만 메뉴에 표시한다.
export const ledgerPages = [
  {
    path: '',
    name: 'home',
    component: () => import('@/views/HomeView.vue'),
    meta: { menu: '홈', icon: House, tone: 'home' },
  },
  {
    path: 'expenses',
    alias: 'expenses/tags',
    name: 'expense-tags',
    component: () => import('@/views/ExpenseTagsView.vue'),
    meta: { menu: '지출 내역', icon: ReceiptText, tone: 'expenses' },
  },
  {
    path: 'expenses/upload',
    name: 'expense-upload',
    component: () => import('@/views/ExpenseUploadView.vue'),
    meta: { menu: '지출 등록', icon: ScanLine, tone: 'entry' },
  },
  {
    path: 'expenses/manual',
    name: 'expense-manual',
    component: () => import('@/views/ExpenseManualView.vue'),
    meta: { activeMenu: 'expense-upload', tone: 'entry' },
  },
  {
    path: 'categories',
    name: 'categories',
    component: () => import('@/views/CategoryView.vue'),
    meta: { menu: '카테고리', icon: LayoutGrid, tone: 'categories' },
  },
  {
    path: 'goals',
    name: 'goals',
    component: () => import('@/views/GoalView.vue'),
    meta: { menu: '목표 관리', icon: Target, tab: '월별 목표', tone: 'goals' },
  },
  {
    path: 'stats',
    name: 'expense-stats',
    redirect: { name: 'home' },
  },
  {
    path: 'analysis',
    name: 'consumption-analysis',
    component: () => import('@/views/ConsumptionAnalysisView.vue'),
    meta: { menu: '소비 분석', icon: ChartPie, tone: 'analysis' },
  },
  {
    path: 'savings',
    name: 'savings-guide',
    redirect: (to) => ({ name: 'monthly-report', query: to.query }),
  },
  {
    path: 'goals/performance',
    name: 'goal-performance',
    component: () => import('@/views/GoalPerformanceView.vue'),
    meta: { activeMenu: 'goals', tab: '목표 성과', tone: 'goals' },
  },
  {
    path: 'reports/monthly',
    name: 'monthly-report',
    component: () => import('@/views/SavingsReportView.vue'),
    meta: { menu: '절약 리포트', icon: FileText, tone: 'reports' },
  },
  {
    path: 'account',
    name: 'account',
    component: () => import('@/views/AccountView.vue'),
    meta: { menu: '계정 설정', icon: UserRound, tone: 'account' },
  },
]
