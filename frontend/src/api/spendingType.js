import api from './axios'

export const changeCategoryTag = (id, spendingType) =>
  api.put(`/categories/${id}/preference`, { spendingType })

export const getExpenseTags = (month) => api.get('/expenses/spending-types', { params: { month } })

export function changeExpenseTag({ expenseId, itemId }, spendingType) {
  const path = itemId == null ? `/expenses/${expenseId}` : `/expenses/${expenseId}/items/${itemId}`
  return api.patch(`${path}/spending-type`, { spendingType })
}
