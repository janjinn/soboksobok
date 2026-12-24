<script setup>
import { ref, onUnmounted } from 'vue'

const props = defineProps({
  disabled: {
    type: Boolean,
    default: false,
  },
})

const emit = defineEmits(['select'])

const fileInput = ref(null)
const selectedFile = ref(null)
const previewUrl = ref('')
const errorMessage = ref('')

// 허용할 이미지 MIME Type
const allowedTypes = ['image/jpeg', 'image/png']

// 최대 파일 용량: 10MB
const MAX_FILE_SIZE = 10 * 1024 * 1024

// 기존 미리보기 URL 해제
const releasePreview = () => {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = ''
  }
}

// 이미지 선택 초기화
const clearImage = () => {
  releasePreview()

  selectedFile.value = null
  errorMessage.value = ''

  if (fileInput.value) {
    fileInput.value.value = ''
  }

  emit('select', null)
}

// 프론트엔드 이미지 검증
const validateFile = (file) => {
  if (!file || file.size === 0) {
    return '이미지 파일을 선택해주세요.'
  }

  // 파일 확장자 검증
  if (!/\.(jpg|jpeg|png)$/i.test(file.name)) {
    return 'JPG, JPEG, PNG 파일만 업로드할 수 있습니다.'
  }

  // MIME Type 검증
  if (file.type && !allowedTypes.includes(file.type)) {
    return '지원하지 않는 이미지 파일 형식입니다.'
  }

  // 파일 용량 검증
  if (file.size > MAX_FILE_SIZE) {
    return '이미지 파일은 10MB 이하만 업로드할 수 있습니다.'
  }

  return null
}

// 파일 선택창 열기
const openFilePicker = () => {
  if (!props.disabled) {
    fileInput.value?.click()
  }
}

// 이미지 선택
const handleFileChange = (event) => {
  const file = event.target.files?.[0]

  if (!file) return

  // 기존 파일 초기화
  clearImage()

  // 파일 검증
  const validationError = validateFile(file)

  if (validationError) {
    errorMessage.value = validationError
    return
  }

  // 선택한 파일 저장
  selectedFile.value = file

  // 이미지 미리보기 생성
  previewUrl.value = URL.createObjectURL(file)

  // 부모 컴포넌트로 파일 전달
  emit('select', file)
}

// 미리보기 표시 실패
const handlePreviewError = () => {
  clearImage()

  errorMessage.value = '이미지를 읽을 수 없습니다. 다른 파일을 선택해주세요.'
}

// 컴포넌트 제거 시 메모리 해제
onUnmounted(releasePreview)
</script>

<template>
  <section class="image-uploader">
    <!-- 실제 파일 입력창 -->
    <input
      ref="fileInput"
      type="file"
      accept=".jpg,.jpeg,.png,image/jpeg,image/png"
      :disabled="disabled"
      hidden
      @change="handleFileChange"
    />

    <!-- 파일 선택 전 -->
    <div v-if="!selectedFile" class="upload-area">
      <div class="upload-icon">＋</div>

      <p>이미지 파일을 선택해주세요.</p>

      <span class="upload-description"> JPG, JPEG, PNG · 최대 10MB </span>

      <button type="button" class="select-button" :disabled="disabled" @click="openFilePicker">
        파일 선택
      </button>
    </div>

    <!-- 파일 선택 후 -->
    <div v-else class="preview-area">
      <img
        :src="previewUrl"
        alt="업로드 이미지 미리보기"
        class="preview-image"
        @error="handlePreviewError"
      />

      <div class="file-information">
        <strong>{{ selectedFile.name }}</strong>

        <span> {{ (selectedFile.size / 1024 / 1024).toFixed(2) }} MB </span>
      </div>

      <div class="file-actions">
        <button type="button" class="select-button" :disabled="disabled" @click="openFilePicker">
          이미지 변경
        </button>

        <button type="button" class="remove-button" :disabled="disabled" @click="clearImage">
          삭제
        </button>
      </div>
    </div>

    <!-- 오류 메시지 -->
    <p v-if="errorMessage" class="upload-error" role="alert">
      {{ errorMessage }}
    </p>
  </section>
</template>

<style scoped>
.image-uploader {
  width: 100%;
}

.upload-area {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  min-height: 240px;
  padding: 24px;
  border: 2px dashed var(--input-border);
  border-radius: 12px;
  background: var(--surface-soft);
  text-align: center;
}

.upload-icon {
  font-size: 42px;
  color: var(--accent);
}

.upload-area p {
  margin: 0;
  color: var(--accent);
  font-weight: 600;
}

.upload-description {
  font-size: 13px;
  color: var(--text-muted);
}

.select-button,
.remove-button {
  border: none;
  padding: 10px 18px;
  border-radius: 8px;
  cursor: pointer;
  font-weight: 600;
}

.select-button {
  background: var(--accent-soft);
  color: var(--accent);
}

.remove-button {
  background: var(--danger-soft);
  color: var(--danger);
}

.preview-area {
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-soft);
}

.preview-image {
  display: block;
  width: 100%;
  max-height: 340px;
  object-fit: contain;
  border-radius: 8px;
}

.file-information {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin: 16px 0;
  overflow-wrap: anywhere;
  font-size: 14px;
}

.file-information span {
  color: var(--text-muted);
}

.file-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}

.upload-error {
  color: var(--danger);
  font-size: 14px;
}

button:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}
</style>
