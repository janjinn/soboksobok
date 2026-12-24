import api from './axios'

export const getMonthlyReport = (yearMonth, signal) => {
  const [year, month] = yearMonth.split('-').map(Number)
  return api.get('/reports/monthly', { params: { year, month }, signal })
}

export const generateSavingsReport = (month, signal) =>
  api.post('/savings-reports', { month }, { signal })
export const getLatestSavingsReport = (month, signal) =>
  api.get('/savings-reports', { params: { month }, signal })
export const getSavingsReport = (id, signal) => api.get(`/savings-reports/${id}`, { signal })
export const answerReportQuiz = (id, questionId, choice, signal) =>
  api.put(`/savings-reports/${id}/quiz/${questionId}/answer`, { choice }, { signal })
