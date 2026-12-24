import api from './axios'

function getMonthlyDashboard(path, yearMonth, signal) {
  const [year, month] = yearMonth.split('-').map(Number)
  return api.get(path, { params: { year, month }, signal })
}

export const getDashboardSummary = (yearMonth, signal) =>
  getMonthlyDashboard('/dashboard/summary', yearMonth, signal)

export const getDashboardCategories = (yearMonth, signal) =>
  getMonthlyDashboard('/dashboard/categories', yearMonth, signal)

export const getDashboardDaily = (yearMonth, signal) =>
  getMonthlyDashboard('/dashboard/daily', yearMonth, signal)

export const getDashboardSpendingTypes = (yearMonth, signal) =>
  getMonthlyDashboard('/dashboard/spending-types', yearMonth, signal)

export const getConsumptionAnalysis = (yearMonth, signal) =>
  getMonthlyDashboard('/dashboard/analysis', yearMonth, signal)
