import api from './axios'

// multipart FormData 생성
const createImageFormData = (image, sourceType) => {
  const formData = new FormData()

  formData.append('image', image)

  formData.append('sourceType', sourceType)

  return formData
}

// 기존 F101, F102 이미지 검증 API
export const validateExpenseImage = (image, sourceType) => {
  return api.post('/expenses/validate-image', createImageFormData(image, sourceType))
}

// 신규 F103 AI 이미지 분석 API
export const analyzeExpenseImage = (image, sourceType) => {
  return api.post('/expenses/analyze', createImageFormData(image, sourceType))
}

// AI 이미지 분석 사용 가능 상태 조회
export const getExpenseAiStatus = () => {
  return api.get('/expenses/ai-status')
}

// AI 분석 결과 수정용 카테고리 목록 조회
export const getReviewCategories = () => {
  return api.get('/expenses/analysis-categories')
}
