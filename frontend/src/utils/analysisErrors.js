const wonGuide = '글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.'
const messages = {
  UNSUPPORTED_CURRENCY: `외화로 표시된 거래는 지원하지 않습니다. ${wonGuide}`,
  CURRENCY_UNCERTAIN: `거래 금액의 통화를 확인할 수 없습니다. ${wonGuide}`,
  UNSUPPORTED_IMAGE: '지원하지 않는 이미지입니다. 거래 정보가 있는 영수증·카드 내역·결제 문자 사진을 업로드해주세요.',
  IMAGE_UNREADABLE: `이미지의 글자나 거래 정보를 선명하게 읽지 못했습니다. ${wonGuide}`,
  RECEIPT_PAYMENT_AMBIGUOUS: '단일 영수증의 결제 정보를 구분하지 못했습니다. 영수증 한 장이 온전히 보이도록 다시 올리거나 직접 입력해주세요.',
  SOURCE_TYPE_MISMATCH: '선택한 등록 방식과 이미지 종류가 다릅니다. 이미지에 맞는 유형을 선택해주세요.',
  NON_PAYMENT_SMS: '결제 승인 내역을 찾지 못했습니다. 분실 접수 등 안내 문자는 거래로 등록하지 않습니다.',
  SMS_PAYMENT_UNCONFIRMED: '결제 승인 문자인지 확인하지 못했습니다. 승인 문구·금액·거래 일시가 보이는 이미지를 올려주세요.',
  INVALID_AI_RESPONSE: 'AI가 반환한 분석 응답의 형식이 올바르지 않습니다. 다시 분석하거나 직접 입력해주세요.',
  AI_REQUEST_FAILED: 'AI 서버와 통신하지 못했습니다. 잠시 후 다시 시도하거나 직접 입력해주세요.',
  AI_OUTPUT_LIMIT: '거래 정보가 출력 한도를 초과해 결과가 잘렸습니다. 이미지를 나누어 올리거나 직접 입력해주세요.',
  MULTIPLE_DOCUMENTS: '선택한 방식으로 처리할 수 없는 여러 문서가 있습니다. 영수증은 한 장씩, 카드 내역·결제 문자는 해당 유형으로 올려주세요.',
  CARD_NO_COMPLETE_TRANSACTIONS: '화면에 온전히 보이는 거래가 없습니다. 잘린 거래 전체가 보이도록 다시 올려주세요.',
  SMS_NO_COMPLETE_TRANSACTIONS: '화면에 온전히 보이는 결제 문자가 없습니다. 문자 전체가 보이도록 다시 올려주세요.',
  CARD_ANALYSIS_INCOMPLETE: '카드 거래 정보를 인식하지 못했습니다. 거래가 보이는 이미지를 다시 올리거나 직접 입력해주세요.',
  SMS_ANALYSIS_INCOMPLETE: '결제 문자 정보를 인식하지 못했습니다. 승인 문구·금액·일시가 보이도록 다시 올려주세요.',
  CATEGORY_NOT_READY: '기본 카테고리 설정이 완료되지 않았습니다. 카테고리 설정을 확인하거나 직접 입력해주세요.',
}

export function analysisErrorMessage(code, status, serverMessage) {
  // Preserve the server's specific cause (e.g. USD) instead of replacing it with a generic notice.
  if (typeof serverMessage === 'string' && serverMessage.trim()) return serverMessage.trim()
  if (messages[code]) return messages[code]
  if (status === 401) return '로그인이 만료되었습니다. 다시 로그인해주세요.'
  if (status === 413) return '이미지 파일은 10MB 이하만 업로드할 수 있습니다.'
  return '분석 요청을 완료하지 못했습니다. 연결 상태를 확인하고 다시 시도해주세요.'
}
