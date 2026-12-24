import api from './axios'

// 회원가입
export const signupUser = (userData) => {
  return api.post('/users', userData)
}

// 로그인
export const loginUser = (loginData) => {
  return api.post('/users/login', loginData)
}

// 로그아웃
export const logoutUser = () => {
  return api.post('/users/logout')
}

// 내 정보 조회
export const getMyInfo = () => {
  return api.get('/users/me')
}

// 비밀번호와 삭제 동의를 본문으로 전달한다. CSRF는 공통 인터셉터에서 처리한다.
export const withdrawUser = (password) =>
  api.delete('/users/me', {
    data: { password, confirmed: true },
  })

export const checkLoginId = (loginId) => api.get('/users/availability', { params: { loginId } })
