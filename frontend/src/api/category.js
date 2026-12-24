import api from './axios'

// 공통 axios의 baseURL이 /api이므로 실제 요청은 GET /api/categories
export const getCategories = () => api.get('/categories')

// POST 요청의 CSRF 토큰은 axios.js에서 자동으로 붙인다.
export const createCategory = (payload) => api.post('/categories', payload)

export const updateCategory = (id, payload) => api.put(`/categories/${id}`, payload)
export const deleteCategory = (id) => api.delete(`/categories/${id}`)
