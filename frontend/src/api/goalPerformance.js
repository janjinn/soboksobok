import api from './axios'

export const getGoalPerformance = (yearMonth, signal) => {
  const [year, month] = yearMonth.split('-').map(Number)
  return api.get('/goals/performance', { params: { year, month }, signal })
}
