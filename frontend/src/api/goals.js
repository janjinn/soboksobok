import api from './axios'

export const getMonthlyGoal = (yearMonth) => api.get(`/goals/${yearMonth}`)
export const getGoalHistory = () => api.get('/goals')
export const putMonthlyGoal = (yearMonth, targetAmount) =>
  api.put(`/goals/${yearMonth}`, { targetAmount })
