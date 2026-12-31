<template>
  <!-- ================= 用户消息 ================= -->
  <div v-if="isUser" class="row row-user">
    <div class="user-col">
      <div v-if="msg.fileRef" class="file-chip user-file">
        <span class="file-badge">{{ fileExtLabel(msg.fileRef.name) }}</span>
        <div class="file-info">
          <span class="file-name" :title="msg.fileRef.name">{{ msg.fileRef.name }}</span>
          <span class="file-sub">{{ msg.fileRef.audio ? '音频附件' : '上传文件' }} · {{ fmtSize(msg.fileRef.size) }}</span>
        </div>
        <a class="icon-btn" :href="api.messageFileUrl(msg.id)" title="下载附件">
          <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"
               stroke-linecap="round" stroke-linejoin="round">
            <path d="M12 3v12" /><path d="M7 10l5 5 5-5" /><path d="M5 21h14" />
          </svg>
        </a>
      </div>
      <div v-if="msg.content" class="bubble-user">{{ msg.content }}</div>
      <div class="time">{{ fmtTime(msg.createdAt) }}</div>
    </div>
  </div>

  <!-- ================= 助手消息 ================= -->
  <div v-else class="row row-assistant">
    <div class="avatar">
      <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"
           stroke-linecap="round" stroke-linejoin="round">
        <path d="M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9L12 3z" />
        <path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8L19 15z" />
      </svg>
    </div>

    <div class="assistant-col">
      <!-- 推理进行中 -->
      <div v-if="isPending" class="bubble-assistant thinking">
        <span class="dots"><i></i><i></i><i></i></span>
        <span class="thinking-text">正在思考…</span>
        <span v-if="msg.task?.stage" class="thinking-stage">{{ msg.task.stage }}</span>
      </div>

      <!-- 推理失败 -->
      <div v-else-if="runFailed" class="bubble-assistant error-box">
        <div class="error-title">
          <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"
               stroke-linecap="round" stroke-linejoin="round">
            <circle cx="12" cy="12" r="9" /><path d="M12 8v5" /><path d="M12 16.5v.2" />
          </svg>
          本次处理失败
        </div>
        <div class="error-msg">{{ failureText }}</div>
        <div v-if="msg.task?.retryable" class="error-actions">
          <button class="btn btn-sm" type="button" @click="emit('retry', msg.task!.id)">
            <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.8"
                 stroke-linecap="round" stroke-linejoin="round">
              <path d="M3 12a9 9 0 1 0 3-6.7" /><path d="M3 4v5h5" />
            </svg>
            重试
          </button>
        </div>
      </div>

      <!-- 正常回答 -->
      <div v-else-if="msg.content" class="bubble-assistant">
        <div class="md-body" v-html="mdHtml"></div>
      </div>

      <!-- 运行摘要 -->
      <div v-if="msg.run" class="run-bar">
        <span class="tag" :class="runTagClass">{{ runStatusLabel }}</span>
        <span v-if="shortModel" class="run-meta">模型 {{ shortModel }}</span>
        <span v-if="msg.run.stepsCount" class="run-meta">{{ msg.run.stepsCount }} 步</span>
        <button v-if="msg.task && (msg.run.stepsCount || 0) > 0" class="link-btn" type="button"
                @click="emit('trace', msg.task.id)">
          查看推理过程
        </button>
      </div>

      <!-- 生成的文件（报告改写稿等产物） -->
      <div v-if="msg.run?.artifacts?.length" class="artifact-list">
        <div class="section-label">生成的文件</div>
        <div v-for="a in msg.run.artifacts" :key="a.id" class="file-chip artifact">
          <span class="file-badge docx">DOCX</span>
          <div class="file-info">
            <span class="file-name" :title="a.name">{{ a.name }}</span>
            <span class="file-sub">{{ fmtSize(a.sizeBytes) }} · 可下载 / 预览</span>
          </div>
          <button v-if="isDocx(a.name)" class="icon-btn" type="button" title="预览"
                  @click="emit('preview', { kind: 'artifact', id: a.id, name: a.name })">
            <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"
                 stroke-linecap="round" stroke-linejoin="round">
              <path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z" /><circle cx="12" cy="12" r="3" />
            </svg>
          </button>
          <a class="icon-btn" :href="api.artifactDownloadUrl(a.id)" title="下载">
            <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"
                 stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 3v12" /><path d="M7 10l5 5 5-5" /><path d="M5 21h14" />
            </svg>
          </a>
        </div>
      </div>

      <!-- 本次运行提交的后台任务 -->
      <div v-if="msg.run?.tasks?.length" class="task-list">
        <div class="section-label">后台任务</div>
        <div v-for="t in msg.run.tasks" :key="t.id" class="task-card" :class="'task-' + t.status">
          <div class="task-head">
            <div class="task-title">
              <span class="task-name">{{ TASK_LABELS[t.taskType] || t.taskType }}</span>
              <span v-if="t.enterpriseProjectId" class="task-ep">企业项目 #{{ t.enterpriseProjectId }}</span>
            </div>
            <span class="tag" :class="taskTagClass(t)">{{ taskStatusLabel(t) }}</span>
          </div>

          <div v-if="isTaskActive(t)" class="task-progress">
            <div class="bar"><i :style="{ width: Math.max(t.progress || 3, 3) + '%' }"></i></div>
            <span class="task-stage">{{ t.stage || '排队中' }}（{{ t.progress || 0 }}%）</span>
          </div>

          <div v-if="t.status === 'failed'" class="task-fail">
            <span>{{ t.errorMsg || '任务执行失败，请重试' }}</span>
            <button v-if="t.retryable" class="btn btn-sm" type="button" @click="emit('retry', t.id)">重试</button>
          </div>

          <div v-if="t.status === 'succeeded' && taskFileId(t)" class="task-result">
            <span class="file-badge docx">{{ fileExtLabel(taskFileName(t)) }}</span>
            <span class="file-name">{{ taskFileName(t) }}</span>
            <button v-if="isDocx(taskFileName(t))" class="link-btn" type="button"
                    @click="emit('preview', { kind: 'file', id: taskFileId(t)!, name: taskFileName(t) })">
              预览
            </button>
            <a class="link-btn" :href="api.fileDownloadUrl(taskFileId(t)!)">下载</a>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import api, { type ChatMessage, type RunTask } from '../api'
import { TASK_LABELS, extOf, fmtSize, fmtTime, renderMarkdown } from '../utils/format'

const props = defineProps<{ msg: ChatMessage }>()
const emit = defineEmits<{
  (e: 'retry', taskId: number): void
  (e: 'trace', taskId: number): void
  (e: 'preview', target: { kind: 'file' | 'artifact'; id: number; name: string }): void
}>()

const isUser = computed(() => props.msg.role === 'USER')
const isPending = computed(() => {
  const t = props.msg.task
  return !!t && t.taskType === 'AGENT_RUN' && (t.status === 'pending' || t.status === 'running')
})
const runFailed = computed(() => props.msg.task?.status === 'failed' && props.msg.task?.taskType === 'AGENT_RUN')
const mdHtml = computed(() => renderMarkdown(props.msg.content))
const failureText = computed(() => props.msg.task?.errorMsg || props.msg.content || '请稍后重试')

const shortModel = computed(() => {
  const m = props.msg.run?.modelId
  if (!m) return ''
  const parts = String(m).split('/')
  return parts[parts.length - 1]
})

const runStatusLabel = computed(() => {
  switch (props.msg.run?.status) {
    case 'SUCCEEDED': return '已完成'
    case 'MAX_STEPS': return '未收敛'
    case 'FAILED': return '失败'
    case 'RUNNING': return '推理中'
    default: return '处理中'
  }
})
const runTagClass = computed(() => {
  switch (props.msg.run?.status) {
    case 'SUCCEEDED': return 'tag-ok'
    case 'MAX_STEPS': return 'tag-warn'
    case 'FAILED': return 'tag-err'
    default: return 'tag-info'
  }
})

function fileExtLabel(name?: string) {
  const e = extOf(name)
  return (e || 'FILE').toUpperCase()
}
function isDocx(name?: string) {
  return extOf(name) === 'docx'
}
function isTaskActive(t: RunTask) {
  return t.status === 'pending' || t.status === 'running'
}
function taskStatusLabel(t: RunTask) {
  switch (t.status) {
    case 'pending': return '排队中'
    case 'running': return '执行中'
    case 'succeeded': return '已完成'
    case 'failed': return '失败'
    default: return t.status
  }
}
function taskTagClass(t: RunTask) {
  switch (t.status) {
    case 'succeeded': return 'tag-ok'
    case 'failed': return 'tag-err'
    case 'running': return 'tag-info'
    default: return 'tag-muted'
  }
}
function taskFileId(t: RunTask): number | undefined {
  const id = t.result?.fileId
  return typeof id === 'number' ? id : undefined
}
function taskFileName(t: RunTask): string {
  return (t.result?.fileName as string) || '生成文件.docx'
}
</script>

<style scoped>
.row {
  display: flex;
  gap: 12px;
  margin-bottom: 22px;
}
.row-user {
  justify-content: flex-end;
}
.user-col {
  max-width: min(78%, 640px);
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}
.bubble-user {
  padding: 10px 14px;
  border-radius: 14px 14px 4px 14px;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
  color: #fff;
  font-size: 14px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
  box-shadow: 0 8px 20px -12px rgba(37, 99, 235, 0.75);
}
.time {
  font-size: 11px;
  color: var(--ink-400);
}
.row-user .time {
  text-align: right;
}

/* ---------- assistant ---------- */
.row-assistant {
  align-items: flex-start;
}
.avatar {
  flex: 0 0 auto;
  width: 32px;
  height: 32px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  background: linear-gradient(135deg, #0ea5e9, #2563eb 60%, #7c3aed);
  box-shadow: 0 8px 18px -10px rgba(37, 99, 235, 0.9);
  margin-top: 2px;
}
.assistant-col {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.bubble-assistant {
  max-width: 100%;
  padding: 12px 16px;
  border-radius: 4px 14px 14px 14px;
  background: #fff;
  border: 1px solid var(--line);
  box-shadow: var(--shadow-xs);
}

/* thinking */
.thinking {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ink-500);
}
.dots {
  display: inline-flex;
  gap: 4px;
}
.dots i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand-500);
  animation: bounce 1.2s infinite ease-in-out;
}
.dots i:nth-child(2) {
  animation-delay: 0.15s;
}
.dots i:nth-child(3) {
  animation-delay: 0.3s;
}
@keyframes bounce {
  0%, 80%, 100% {
    transform: translateY(0);
    opacity: 0.45;
  }
  40% {
    transform: translateY(-4px);
    opacity: 1;
  }
}
.thinking-text {
  font-size: 13.5px;
  color: var(--ink-600);
}
.thinking-stage {
  font-size: 12px;
  color: var(--ink-400);
}

/* error */
.error-box {
  border-color: #fecaca;
  background: var(--err-50);
}
.error-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  color: var(--err-600);
  font-size: 13.5px;
}
.error-msg {
  margin-top: 4px;
  font-size: 13px;
  color: #991b1b;
  word-break: break-word;
}
.error-actions {
  margin-top: 9px;
}

/* run bar */
.run-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: var(--ink-500);
  padding-left: 2px;
}
.run-meta {
  color: var(--ink-400);
}
.link-btn {
  border: none;
  background: transparent;
  padding: 0;
  color: var(--brand-600);
  font-size: 12px;
  cursor: pointer;
}
.link-btn:hover {
  text-decoration: underline;
}

/* file chip */
.section-label {
  font-size: 12px;
  color: var(--ink-400);
  margin: 2px 0 6px;
  letter-spacing: 0.3px;
}
.file-chip {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 10px;
  max-width: 420px;
  box-shadow: var(--shadow-xs);
}
.file-chip + .file-chip {
  margin-top: 6px;
}
.artifact-list,
.task-list {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}
.user-file {
  background: #fff;
}
.file-badge {
  flex: 0 0 auto;
  min-width: 38px;
  height: 30px;
  padding: 0 5px;
  border-radius: 7px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.2px;
  color: #fff;
  background: #64748b;
}
.file-badge.docx {
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
}
.file-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}
.file-name {
  font-size: 13px;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 260px;
}
.file-sub {
  font-size: 11.5px;
  color: var(--ink-400);
}
.icon-btn {
  flex: 0 0 auto;
  width: 28px;
  height: 28px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 8px;
  color: var(--ink-500);
  border: none;
  background: transparent;
  cursor: pointer;
}
.icon-btn:hover {
  background: var(--brand-50);
  color: var(--brand-600);
  text-decoration: none;
}

/* task cards */
.task-card {
  width: 100%;
  max-width: 560px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: #fff;
  box-shadow: var(--shadow-xs);
}
.task-card + .task-card {
  margin-top: 8px;
}
.task-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.task-title {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}
.task-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink-800);
}
.task-ep {
  font-size: 12px;
  color: var(--ink-400);
}
.task-progress {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 10px;
}
.bar {
  flex: 1;
  height: 6px;
  border-radius: 999px;
  background: #e2e8f0;
  overflow: hidden;
}
.bar i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #60a5fa, #2563eb);
  transition: width 0.4s ease;
}
.task-stage {
  font-size: 12px;
  color: var(--ink-500);
  white-space: nowrap;
}
.task-fail {
  margin-top: 8px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 12.5px;
  color: var(--err-600);
}
.task-result {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--line);
  font-size: 12.5px;
}
.task-result .file-name {
  flex: 1;
  font-size: 12.5px;
}

@media (max-width: 720px) {
  .user-col {
    max-width: 92%;
  }
  .file-name {
    max-width: 180px;
  }
}
</style>
