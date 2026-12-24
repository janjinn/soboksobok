import axios from 'axios'

const api = axios.create({
  baseURL: '/api',
  withCredentials: true,
})

let redirecting = false
api.interceptors.response.use(
  (response) => response,
  (error) => {
    const path = window.location.pathname
    if (error.response?.status === 401 && !['/login', '/signup'].includes(path) && !redirecting) {
      redirecting = true
      window.alert('로그인 시간이 만료되었습니다. 다시 로그인해주세요.')
      window.location.replace('/login')
    }
    return Promise.reject(error)
  },
)

// 요청 전 CSRF 토큰 추가
api.interceptors.request.use(async (config) => {
  const method = config.method?.toUpperCase()

  const protectedMethods = ['POST', 'PUT', 'PATCH', 'DELETE']

  if (protectedMethods.includes(method)) {
    const response = await api.get('/users/csrf')

    const { headerName, token } = response.data.data

    config.headers.set(headerName, token)
  }

  return config
})

export default api
