<template>
  <teleport to="body">
    <transition name="fade">
      <div v-if="modelValue" class="preview-overlay" @click.self="close">
        <div class="preview-modal">
          <header class="preview-head">
            <div class="preview-title">
              <span class="file-badge">DOCX</span>
              <span class="name" :title="title">{{ title }}</span>
            </div>
            <div class="preview-actions">
              <a class="btn btn-sm" :href="downloadUrl">下载</a>
              <button class="btn btn-sm" type="button" @click="close">关闭</button>
            </div>
          </header>
          <div class="preview-body">
            <div v-if="loading" class="preview-state"><span class="spinner"></span> 正在渲染文档…</div>
            <div v-else-if="error" class="preview-state error">{{ error }}</div>
            <div ref="box" class="docx-box" :class="{ hidden: loading || !!error }"></div>
          </div>
        </div>
      </div>
    </transition>
  </teleport>
</template>

<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import { renderAsync } from 'docx-preview'

const props = defineProps<{
  modelValue: boolean
  src: string
  title: string
  downloadUrl: string
}>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const box = ref<HTMLElement>()
const loading = ref(false)
const error = ref('')

function close() {
  emit('update:modelValue', false)
}

async function load() {
  if (!props.src) return
  loading.value = true
  error.value = ''
  try {
    const resp = await fetch(props.src, { credentials: 'same-origin' })
    if (!resp.ok) {
      throw new Error(resp.status === 404 ? '文件不存在或已被删除' : '预览加载失败')
    }
    const blob = await resp.blob()
    await nextTick()
    if (!box.value) return
    box.value.innerHTML = ''
    await renderAsync(blob, box.value, undefined, {
      inWrapper: true,
      ignoreLastRenderedPageBreak: true
    })
  } catch (e) {
    error.value = (e as Error).message || '预览失败，请下载后查看'
  } finally {
    loading.value = false
  }
}

watch(() => [props.modelValue, props.src], () => {
  if (props.modelValue) load()
})
</script>

<style scoped>
.preview-overlay {
  position: fixed;
  inset: 0;
  z-index: 2100;
  background: rgba(15, 23, 42, 0.48);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}
.preview-modal {
  width: min(1000px, 96vw);
  height: min(86vh, 900px);
  display: flex;
  flex-direction: column;
  background: #fff;
  border-radius: 14px;
  overflow: hidden;
  box-shadow: 0 30px 70px -20px rgba(15, 23, 42, 0.45);
}
.preview-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--line);
  background: #fff;
}
.preview-title {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.preview-title .name {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.preview-actions {
  display: flex;
  gap: 8px;
}
.file-badge {
  flex: 0 0 auto;
  min-width: 44px;
  height: 26px;
  padding: 0 6px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.2px;
  color: #fff;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
}
.preview-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  background: #f1f5f9;
  padding: 18px;
}
.preview-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 40px 12px;
  color: var(--ink-500);
  font-size: 13.5px;
}
.preview-state.error {
  color: var(--err-600);
}
.docx-box {
  background: #fff;
  box-shadow: var(--shadow-sm);
  max-width: 820px;
  margin: 0 auto;
  padding: 8px 0;
}
.docx-box.hidden {
  display: none;
}
.spinner {
  width: 15px;
  height: 15px;
  border: 2px solid rgba(37, 99, 235, 0.2);
  border-top-color: var(--brand-600);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.18s ease;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
