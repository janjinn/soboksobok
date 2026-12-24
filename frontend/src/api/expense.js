import api from './axios'

export const getExpenses = (month) => api.get('/expenses', { params: { month } })
export const getExpenseMonths = (signal) => api.get('/expenses/months', { signal })
export const getRecentExpenses = (signal) =>
  api.get('/expenses', { params: { sort: 'createdAt,desc', size: 5 }, signal })
export const getExpense = (id) => api.get(`/expenses/${id}`)
export const updateExpense = (id, body) => api.put(`/expenses/${id}`, body)
export const deleteExpense = (id) => api.delete(`/expenses/${id}`)
export const adjustExpense = (originalExpenseId, body) =>
  api.post('/expenses', { ...body, originalExpenseId })
export const undoAdjustment = (originalId, id) =>
  api.delete(`/expenses/${originalId}/adjustments/${id}`)

// AI 검수와 수기 입력 모두 같은 거래 등록 API를 호출한다.
export const createExpense = (body, requestKey) =>
  api.post('/expenses', body, { headers: { 'Idempotency-Key': requestKey } })
