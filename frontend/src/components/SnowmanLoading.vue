<script setup>
defineProps({
  message: { type: String, default: '잠시만 기다려주세요' },
  description: { type: String, default: '' },
})
</script>

<template>
  <div class="snowman-loading" role="status" aria-live="polite">
    <div class="waiting-character" aria-hidden="true">
      <span class="waiting-snowman">☃️</span>
      <span class="waiting-shadow"></span>
    </div>
    <strong>{{ message }}</strong>
    <p v-if="description">{{ description }}</p>
    <span class="waiting-dots" aria-hidden="true"><span></span><span></span><span></span></span>
  </div>
</template>

<style scoped>
.snowman-loading {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  width: 100%;
  margin: 20px 0;
  padding: 28px 16px;
  border: 1px solid var(--border);
  border-radius: 20px;
  background: var(--surface-soft);
  text-align: center;
}
.snowman-loading strong {
  font-size: 14px;
  line-height: 1.6;
  color: var(--text);
}
.snowman-loading p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--text-secondary);
}
.waiting-character {
  position: relative;
  width: 100px;
  height: 96px;
}
.waiting-snowman {
  position: relative;
  z-index: 1;
  display: block;
  font-size: 64px;
  line-height: 1.2;
  animation: snowman-bounce 1.8s ease-in-out infinite;
}
.waiting-shadow {
  position: absolute;
  bottom: 4px;
  left: 25%;
  width: 50%;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
  opacity: 0.12;
  animation: snowman-shadow 1.8s ease-in-out infinite;
}
.waiting-dots {
  display: flex;
  gap: 7px;
}
.waiting-dots span {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--accent);
  animation: waiting-dot 1.2s ease-in-out infinite;
}
.waiting-dots span:nth-child(2) {
  animation-delay: 0.15s;
}
.waiting-dots span:nth-child(3) {
  animation-delay: 0.3s;
}
@keyframes snowman-bounce {
  0%,
  100% {
    transform: translateY(0) rotate(-5deg);
  }
  50% {
    transform: translateY(-12px) rotate(5deg);
  }
}
@keyframes snowman-shadow {
  0%,
  100% {
    transform: scaleX(1);
  }
  50% {
    transform: scaleX(0.7);
    opacity: 0.06;
  }
}
@keyframes waiting-dot {
  0%,
  80%,
  100% {
    opacity: 0.3;
    transform: translateY(0);
  }
  40% {
    opacity: 1;
    transform: translateY(-4px);
  }
}
@media (prefers-reduced-motion: reduce) {
  .waiting-snowman,
  .waiting-shadow,
  .waiting-dots span {
    animation: none;
  }
}
</style>
