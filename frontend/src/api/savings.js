import api from './axios'

export const getSavingsGuide = (yearMonth, signal) => {
  const [year, month] = yearMonth.split('-').map(Number)
  return api.get('/savings/guide', { params: { year, month }, signal })
}
