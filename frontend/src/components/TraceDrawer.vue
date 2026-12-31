<template>
  <teleport to="body">
    <transition name="trace">
      <div v-if="modelValue" class="trace-overlay" @click.self="close">
        <aside class="trace-panel">
          <header class="trace-head">
            <div>
              <h3>智能体推理过程</h3>
              <p>ReAct 循环：思考 → 调用工具 → 观察结果 → 最终回答（每一步均已落库）</p>
            </div>
            <button class="close-btn" type="button" aria-label="关闭" @click="close">
              <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"
                   stroke-linecap="round">
                <path d="M6 6l12 12M18 6L6 18" />
              </svg>
            </button>
          </header>

          <div v-if="loading" class="trace-state">
            <span class="spinner"></span> 正在加载推理轨迹…
          </div>
          <div v-else-if="error" class="trace-state error">
            <p>{{ error }}</p>
            <button class="btn btn-sm" type="button" @click="load">重新加载</button>
          </div>
          <div v-else-if="trace" class="trace-body">
            <div class="run-meta">
              <span class="tag" :class="runTagClass">{{ runLabel }}</span>
              <span v-if="trace.run?.modelId" class="meta-item">模型：{{ trace.run.modelId }}</span>
              <span class="meta-item">步数：{{ trace.steps.length }}</span>
              <span v-if="trace.run?.errorCode" class="meta-item">标记：{{ trace.run.errorCode }}</span>
            </div>

            <div v-if="!trace.steps.length" class="trace-state">暂无步骤记录</div>

            <div class="timeline">
              <div v-for="s in trace.steps" :key="s.id" class="step" :class="'type-' + s.type.toLowerCase()">
                <div class="rail">
                  <span class="dot"></span>
                </div>
                <div class="step-card">
                  <div class="step-head">
                    <span class="step-type">{{ typeLabel(s.type) }}</span>
                    <span v-if="s.toolName" class="tool-name">{{ s.toolName }}</span>
                    <span v-if="s.type === 'OBSERVATION'" class="tag" :class="s.success ? 'tag-ok' : 'tag-err'">
                      {{ s.success ? '成功' : '失败' }}
                    </span>
                    <span v-if="s.latencyMs !== null && s.latencyMs !== undefined" class="latency">{{ s.latencyMs }} ms</span>
                  </div>
                  <div v-if="s.thought" class="thought">{{ s.thought }}</div>
                  <template v-if="s.toolArgs">
                    <div class="block-label">调用参数</div>
                    <pre class="code">{{ prettyJson(s.toolArgs) }}</pre>
                  </template>
                  <template v-if="s.observation">
                    <div class="block-label">{{ s.type === 'FINAL' ? '最终回答' : '观察结果' }}</div>
                    <pre class="code">{{ prettyJson(s.observation) }}</pre>
                  </template>
                </div>
              </div>
            </div>
          </div>
        </aside>
      </div>
    </transition>
  </teleport>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import api, { type RunTrace } from '../api'
import type { ApiError } from '../api/client'
import { prettyJson } from '../utils/format'

const props = defineProps<{ modelValue: boolean; taskId?: number }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const loading = ref(false)
const error = ref('')
const trace = ref<RunTrace | null>(null)

const runLabel = computed(() => {
  switch (trace.value?.run?.status) {
    case 'SUCCEEDED': return '已完成'
    case 'MAX_STEPS': return '达到最大步数'
    case 'FAILED': return '失败'
    case 'RUNNING': return '推理中'
    default: return trace.value?.run?.status || '—'
  }
})
const runTagClass = computed(() => {
  switch (trace.value?.run?.status) {
    case 'SUCCEEDED': return 'tag-ok'
    case 'MAX_STEPS': return 'tag-warn'
    case 'FAILED': return 'tag-err'
    default: return 'tag-info'
  }
})

function typeLabel(t: string) {
  switch (t) {
    case 'THOUGHT': return '思考'
    case 'ACTION': return '行动'
    case 'OBSERVATION': return '观察'
    case 'FINAL': return '最终回答'
    case 'ERROR': return '异常'
    default: return t
  }
}

function close() {
  emit('update:modelValue', false)
}

async function load() {
  if (!props.taskId) return
  loading.value = true
  error.value = ''
  trace.value = null
  try {
    const r = await api.runByTask(props.taskId)
    trace.value = r.data
  } catch (e) {
    error.value = (e as ApiError).message || '加载推理轨迹失败'
  } finally {
    loading.value = false
  }
}

watch(() => [props.modelValue, props.taskId], () => {
  if (props.modelValue) load()
})

function onKey(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.modelValue) close()
}
onMounted(() => window.addEventListener('keydown', onKey))
onUnmounted(() => window.removeEventListener('keydown', onKey))
</script>

<style scoped>
.trace-overlay {
  position: fixed;
  inset: 0;
  z-index: 2000;
  background: rgba(15, 23, 42, 0.42);
  backdrop-filter: blur(2px);
  display: flex;
  justify-content: flex-end;
}
.trace-panel {
  width: min(680px, 94vw);
  height: 100%;
  background: #f8fafc;
  display: flex;
  flex-direction: column;
  box-shadow: -20px 0 50px -20px rgba(15, 23, 42, 0.35);
}
.trace-head {
  flex: 0 0 auto;
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  padding: 20px 22px 16px;
  background: #fff;
  border-bottom: 1px solid var(--line);
}
.trace-head h3 {
  margin: 0 0 4px;
  font-size: 17px;
  color: var(--ink-900);
}
.trace-head p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ink-500);
}
.close-btn {
  flex: 0 0 auto;
  width: 32px;
  height: 32px;
  border-radius: 9px;
  border: 1px solid var(--line);
  background: #fff;
  color: var(--ink-500);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.close-btn:hover {
  background: #f1f5f9;
  color: var(--ink-800);
}
.trace-state {
  padding: 36px 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-500);
  font-size: 13.5px;
}
.trace-state.error {
  flex-direction: column;
  color: var(--err-600);
}
.trace-body {
  flex: 1;
  overflow: auto;
  padding: 16px 22px 28px;
}
.run-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: #fff;
  font-size: 12px;
  color: var(--ink-500);
}
.meta-item {
  color: var(--ink-500);
}
.timeline {
  display: flex;
  flex-direction: column;
}
.step {
  display: flex;
  gap: 10px;
}
.rail {
  flex: 0 0 18px;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding-top: 14px;
}
.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #94a3b8;
  box-shadow: 0 0 0 4px rgba(148, 163, 184, 0.16);
}
.step:not(:last-child) .rail::after {
  content: '';
  flex: 1;
  width: 2px;
  margin-top: 6px;
  background: #e2e8f0;
}
.type-thought .dot { background: #64748b; }
.type-action .dot { background: #2563eb; box-shadow: 0 0 0 4px rgba(37, 99, 235, 0.16); }
.type-observation .dot { background: #16a34a; box-shadow: 0 0 0 4px rgba(22, 163, 74, 0.16); }
.type-final .dot { background: #16a34a; box-shadow: 0 0 0 4px rgba(22, 163, 74, 0.2); }
.type-error .dot { background: #dc2626; box-shadow: 0 0 0 4px rgba(220, 38, 38, 0.16); }
.step-card {
  flex: 1;
  min-width: 0;
  margin: 8px 0;
  padding: 11px 13px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: #fff;
  box-shadow: var(--shadow-xs);
}
.type-final .step-card {
  border-color: #bbf7d0;
  background: #f6fef9;
}
.type-error .step-card {
  border-color: #fecaca;
  background: #fff8f8;
}
.step-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
}
.step-type {
  font-weight: 600;
  color: var(--ink-800);
}
.tool-name {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--brand-700);
  background: var(--brand-50);
  padding: 1px 6px;
  border-radius: 5px;
}
.latency {
  margin-left: auto;
  color: var(--ink-400);
  font-size: 11.5px;
}
.thought {
  margin-top: 6px;
  font-size: 13px;
  color: var(--ink-700);
  white-space: pre-wrap;
  line-height: 1.65;
}
.block-label {
  margin-top: 8px;
  font-size: 11.5px;
  color: var(--ink-400);
}
.code {
  margin: 6px 0 0;
  padding: 9px 11px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid var(--line-soft);
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.55;
  color: var(--ink-700);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 220px;
  overflow: auto;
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

.trace-enter-active,
.trace-leave-active {
  transition: opacity 0.2s ease;
}
.trace-enter-active .trace-panel,
.trace-leave-active .trace-panel {
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}
.trace-enter-from,
.trace-leave-to {
  opacity: 0;
}
.trace-enter-from .trace-panel,
.trace-leave-to .trace-panel {
  transform: translateX(28px);
}
</style>
