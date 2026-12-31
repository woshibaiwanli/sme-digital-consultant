<template>
  <div class="workspace" @dragover.prevent="onDragOver" @dragleave="onDragLeave" @drop.prevent="onDrop">
    <!-- ================= 侧边栏 ================= -->
    <aside class="sidebar" :class="{ open: sidebarOpen }">
      <div class="brand">
        <div class="brand-mark">
          <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8"
               stroke-linecap="round" stroke-linejoin="round">
            <path d="M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9L12 3z" />
            <path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8L19 15z" />
          </svg>
        </div>
        <div class="brand-text">
          <strong>咨询智能体</strong>
          <span>智改数转工作台</span>
        </div>
      </div>

      <button class="new-btn" type="button" @click="newConversation">
        <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2"
             stroke-linecap="round">
          <path d="M12 5v14M5 12h14" />
        </svg>
        新建对话
      </button>

      <div class="conv-label">对话记录</div>
      <div v-if="convs.length" class="conv-list">
        <div v-for="c in convs" :key="c.id" class="conv-item" :class="{ active: c.id === currentId }"
             @click="openConversation(c.id)">
          <span class="conv-dot"></span>
          <span class="conv-title" :title="c.title">{{ c.title || '未命名对话' }}</span>
          <button class="conv-del" type="button" title="删除对话" @click.stop="removeConversation(c)">
            <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.8"
                 stroke-linecap="round" stroke-linejoin="round">
              <path d="M4 7h16" /><path d="M9 7V4h6v3" /><path d="M6 7l1 13h10l1-13" />
            </svg>
          </button>
        </div>
      </div>
      <div v-else class="conv-empty">
        还没有对话记录<br />在右侧直接提问或上传文件开始
      </div>

      <div class="sidebar-foot">
        <div class="user-card">
          <div class="user-avatar">{{ initial }}</div>
          <div class="user-meta">
            <strong>{{ auth.user?.displayName }}</strong>
            <span>{{ roleLabel }} · {{ auth.user?.orgName || '—' }}</span>
          </div>
        </div>
        <button class="logout-btn" type="button" title="退出登录" @click="logout">
          <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"
               stroke-linecap="round" stroke-linejoin="round">
            <path d="M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3" /><path d="M10 17l-5-5 5-5" /><path d="M5 12h11" />
          </svg>
        </button>
      </div>
    </aside>

    <div v-if="sidebarOpen" class="sidebar-mask" @click="sidebarOpen = false"></div>

    <!-- ================= 主区域 ================= -->
    <main class="main">
      <header class="topbar">
        <button class="menu-btn" type="button" aria-label="打开对话列表" @click="sidebarOpen = !sidebarOpen">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8"
               stroke-linecap="round">
            <path d="M4 7h16M4 12h16M4 17h16" />
          </svg>
        </button>
        <div class="topbar-title">{{ currentConv?.title || '新对话' }}</div>
        <div class="topbar-right">
          <span class="online"><i></i>Agent 在线</span>
        </div>
      </header>

      <section ref="scrollEl" class="chat-scroll">
        <div v-if="loadingMsgs" class="chat-loading">
          <span class="spinner"></span> 正在加载对话…
        </div>

        <!-- 欢迎页 -->
        <div v-else-if="!messages.length" class="welcome">
          <div class="welcome-badge">统一入口 · 对话即操作</div>
          <h1>{{ greeting }}，{{ auth.user?.displayName || '你好' }}</h1>
          <p class="welcome-sub">
            直接说出你要做什么，智能体会调用工具完成查询、文件处理与内容生成；需要上传文件时，点输入框左侧
            「上传文件」或把文件拖进来。
          </p>

          <div class="cap-grid">
            <button v-for="c in capabilities" :key="c.title" class="cap-card" type="button"
                    @click="usePrompt(c.prompt)">
              <div class="cap-top">
                <span class="cap-icon" :class="c.tone" v-html="c.icon"></span>
                <div class="cap-body">
                  <strong>{{ c.title }}</strong>
                  <span>{{ c.desc }}</span>
                </div>
              </div>
              <span class="cap-prompt">{{ c.prompt }}</span>
            </button>
          </div>

          <div class="welcome-steps">
            <div class="ws-title">典型流程（全程只需对话 + 上传文件）</div>
            <div class="ws-flow">
              <span>上传初筛调研表</span><i>→</i>
              <span>确认初筛结论</span><i>→</i>
              <span>上传评测表评分</span><i>→</i>
              <span>生成诊断报告</span><i>→</i>
              <span>生成解决方案</span><i>→</i>
              <span>设置信用代码</span><i>→</i>
              <span>生成申报书</span>
            </div>
          </div>
        </div>

        <!-- 消息列表 -->
        <div v-else class="message-list">
          <MessageItem v-for="m in messages" :key="m.id" :msg="m" @retry="retryTask" @trace="openTrace"
                       @preview="openPreview" />
        </div>
      </section>

      <!-- 输入区 -->
      <footer class="composer-wrap">
        <div class="composer" :class="{ 'is-dragging': dragActive }">
          <div v-if="uploadingName" class="uploading">
            <span class="spinner"></span> 正在上传 {{ uploadingName }}…
          </div>
          <textarea ref="taRef" v-model="input" class="composer-input" rows="1"
                    :placeholder="inputPlaceholder" :disabled="sending"
                    @input="autoGrow" @keydown="onKeydown"></textarea>
          <div class="composer-bar">
            <div class="composer-left">
              <button class="attach-btn" type="button" :disabled="!!uploadingName" @click="chooseFile">
                <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.8"
                     stroke-linecap="round" stroke-linejoin="round">
                  <path d="M21 11.5l-8.5 8.5a5 5 0 0 1-7-7l8.5-8.5a3.5 3.5 0 0 1 5 5l-8.5 8.5a2 2 0 0 1-3-3l7.8-7.8" />
                </svg>
                上传文件
              </button>
              <span class="composer-tip">Enter 发送，Shift + Enter 换行</span>
            </div>
            <button class="send-btn" type="button" :disabled="!input.trim() || sending" @click="send">
              <span v-if="sending" class="spinner"></span>
              <svg v-else viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor"
                   stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                <path d="M4 12l16-8-5 8 5 8-16-8z" />
              </svg>
              {{ sending ? '发送中' : '发送' }}
            </button>
          </div>
          <input ref="fileInput" class="hidden-file" type="file" multiple
                 accept=".doc,.docx,.xlsx,.pdf,.ppt,.pptx,.txt,.md,.wav,.mp3" @change="onFileChange" />
        </div>
        <div class="composer-hint">
          支持 docx / xlsx / pdf / pptx / txt / md / wav / mp3，单个 ≤ 50MB · 已接入 {{ tools.length }} 项业务能力
        </div>
      </footer>
    </main>

    <!-- 拖拽上传遮罩 -->
    <div v-if="dragActive" class="drop-overlay">
      <div class="drop-box">
        <svg viewBox="0 0 24 24" width="28" height="28" fill="none" stroke="currentColor" stroke-width="1.7"
             stroke-linecap="round" stroke-linejoin="round">
          <path d="M12 16V4" /><path d="M7 9l5-5 5 5" /><path d="M4 20h16" />
        </svg>
        <span>松开鼠标上传文件</span>
      </div>
    </div>

    <TraceDrawer v-model="traceVisible" :task-id="traceTaskId" />
    <DocPreviewDialog v-model="previewVisible" :src="previewSrc" :title="previewTitle"
                      :download-url="previewDownloadUrl" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import api, { type ChatMessage, type Conversation } from '../api'
import type { ApiError } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { ROLE_LABELS } from '../utils/format'
import MessageItem from '../components/MessageItem.vue'
import TraceDrawer from '../components/TraceDrawer.vue'
import DocPreviewDialog from '../components/DocPreviewDialog.vue'

const auth = useAuthStore()
const router = useRouter()

const convs = ref<Conversation[]>([])
const currentId = ref<number | null>(null)
const messages = ref<ChatMessage[]>([])
const input = ref('')
const sending = ref(false)
const uploadingName = ref('')
const loadingMsgs = ref(false)
const sidebarOpen = ref(false)
const dragActive = ref(false)
const tools = ref<any[]>([])

const scrollEl = ref<HTMLElement>()
const taRef = ref<HTMLTextAreaElement>()
const fileInput = ref<HTMLInputElement>()

const traceVisible = ref(false)
const traceTaskId = ref<number>()
const previewVisible = ref(false)
const previewSrc = ref('')
const previewTitle = ref('')
const previewDownloadUrl = ref('')

let pollTimer: number | undefined

// ---------------------------------------------------------------- 展示信息

const roleLabel = computed(() => ROLE_LABELS[auth.user?.role] || auth.user?.role || '')
const initial = computed(() => (auth.user?.displayName || '我').slice(0, 1))
const currentConv = computed(() => convs.value.find(c => c.id === currentId.value))
const greeting = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '夜深了'
  if (h < 12) return '上午好'
  if (h < 14) return '中午好'
  if (h < 18) return '下午好'
  return '晚上好'
})
const inputPlaceholder = computed(() =>
  currentId.value
    ? '继续描述你的需求，例如：帮我生成这家企业的诊断报告 / 看看今年漏斗数据…'
    : '描述你需要的操作，例如：列出我的企业项目 / 看看今年数转项目漏斗数据…')

const svg = (paths: string) =>
  `<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${paths}</svg>`

const capabilities = [
  {
    title: '知识问答',
    desc: '政策口径、评测指标、申报流程，先检索知识库再回答',
    prompt: '知识库里关于设备联网改造有哪些要求？',
    tone: 'blue',
    icon: svg('<path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H20v15H6.5A2.5 2.5 0 0 0 4 20.5V5.5z"/><path d="M4 20.5A2.5 2.5 0 0 1 6.5 18H20v3H6.5A2.5 2.5 0 0 1 4 20.5z"/><path d="M8 7h8M8 11h5"/>')
  },
  {
    title: '企业项目',
    desc: '查询进度、新建企业项目、查看各环节文件与评测得分',
    prompt: '列出所有企业项目及当前进度',
    tone: 'indigo',
    icon: svg('<path d="M4 21V6a1 1 0 0 1 1-1h9a1 1 0 0 1 1 1v15"/><path d="M15 10h4a1 1 0 0 1 1 1v10"/><path d="M2 21h20"/><path d="M8 8h3M8 12h3M8 16h3"/>')
  },
  {
    title: '四步流程',
    desc: '初筛 → 深度访谈 → 解决方案 → 申报书，全程代你操作',
    prompt: '帮我把一家企业推进到已出申报书，需要哪些步骤？',
    tone: 'green',
    icon: svg('<path d="M4 7h6M4 17h6"/><path d="M14 7h6M14 17h6"/><path d="M10 7a4 4 0 0 1 4 4v2"/><path d="M14 17a4 4 0 0 0-4-4"/><circle cx="7" cy="7" r="2"/><circle cx="17" cy="17" r="3"/>')
  },
  {
    title: '数据看板',
    desc: '转化漏斗、等级分布、跟进趋势、申报周期一句话查',
    prompt: '看看今年数转项目的漏斗和等级分布',
    tone: 'amber',
    icon: svg('<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>')
  },
  {
    title: '政策项目',
    desc: '查看政策项目，项目经理 / 管理员可新建',
    prompt: '列出当前的政策项目',
    tone: 'purple',
    icon: svg('<path d="M3 7a2 2 0 0 1 2-2h5l2 2h7a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7z"/>')
  },
  {
    title: '报告改写 / 语音转文字',
    desc: '上传报告后可润色、总结、扩写；上传音频自动转写',
    prompt: '怎么用你帮我润色或总结一份诊断报告？',
    tone: 'pink',
    icon: svg('<path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z"/>')
  }
]

// ---------------------------------------------------------------- 数据加载

async function loadConvs() {
  try {
    const r = await api.conversations()
    convs.value = r.data
  } catch (e) {
    toastError(e)
  }
}

async function loadTools() {
  try {
    const r = await api.tools()
    tools.value = r.data
  } catch {
    tools.value = []
  }
}

async function openConversation(id: number, closeSidebar = true) {
  if (closeSidebar) sidebarOpen.value = false
  clearTimeout(pollTimer)
  currentId.value = id
  messages.value = []
  await loadMessages({ initial: true })
}

function newConversation() {
  clearTimeout(pollTimer)
  currentId.value = null
  messages.value = []
  input.value = ''
  sidebarOpen.value = false
  resetTextarea()
  focusInput()
}

async function ensureConversation(): Promise<number> {
  if (currentId.value) return currentId.value
  const r = await api.createConversation({})
  currentId.value = r.data.id
  return currentId.value
}

interface LoadOpts {
  initial?: boolean
  silent?: boolean
}

async function loadMessages(opts: LoadOpts = {}) {
  if (!currentId.value) return
  const targetId = currentId.value
  if (opts.initial) loadingMsgs.value = true
  try {
    const r = await api.messages(targetId)
    if (currentId.value !== targetId) return
    const prevLen = messages.value.length
    const nearBottom = isNearBottom()
    messages.value = r.data
    await nextTick()
    if (opts.initial || prevLen === 0 || nearBottom || messages.value.length > prevLen) {
      scrollToBottom('smooth')
    }
    schedulePoll()
  } catch (e) {
    if (!opts.silent) toastError(e)
  } finally {
    if (opts.initial) loadingMsgs.value = false
  }
}

function hasActiveWork(): boolean {
  return messages.value.some(m => {
    if (m.task && (m.task.status === 'pending' || m.task.status === 'running')) return true
    return (m.run?.tasks || []).some(t => t.status === 'pending' || t.status === 'running')
  })
}

function schedulePoll() {
  clearTimeout(pollTimer)
  if (hasActiveWork()) {
    pollTimer = window.setTimeout(() => {
      void loadMessages({ silent: true })
    }, 2500)
  }
}

// ---------------------------------------------------------------- 消息操作

async function send() {
  const text = input.value.trim()
  if (!text || sending.value) return
  sending.value = true
  try {
    const cid = await ensureConversation()
    await api.postMessage(cid, text)
    input.value = ''
    resetTextarea()
    await Promise.all([loadConvs(), loadMessages()])
  } catch (e) {
    toastError(e)
  } finally {
    sending.value = false
  }
}

async function retryTask(taskId: number) {
  try {
    await api.retryTask(taskId)
    ElMessage.success('已重新提交，正在处理')
    await loadMessages()
  } catch (e) {
    toastError(e)
  }
}

async function removeConversation(c: Conversation) {
  try {
    await ElMessageBox.confirm(
      '删除后将清空该对话记录（不可恢复）；已生成的文件与后台任务记录会保留。',
      '删除对话',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  try {
    await api.deleteConversation(c.id)
    if (currentId.value === c.id) {
      currentId.value = null
      messages.value = []
      clearTimeout(pollTimer)
    }
    await loadConvs()
    ElMessage.success('对话已删除')
  } catch (e) {
    toastError(e)
  }
}

async function logout() {
  await auth.logout()
  router.push('/login')
}

// ---------------------------------------------------------------- 附件

function chooseFile() {
  fileInput.value?.click()
}

async function onFileChange(e: Event) {
  const target = e.target as HTMLInputElement
  const files = Array.from(target.files || [])
  target.value = ''
  if (!files.length) return
  await handleFiles(files)
}

async function handleFiles(files: File[]) {
  for (const f of files) {
    await uploadFile(f)
  }
}

async function uploadFile(file: File) {
  if (uploadingName.value) return
  if (file.size > 50 * 1024 * 1024) {
    ElMessage.error('文件大小超过限制（单个文件不超过 50MB）')
    return
  }
  uploadingName.value = file.name
  try {
    const cid = await ensureConversation()
    const r = await api.uploadAttachment(cid, file)
    ElMessage.success(`已上传「${r.data.name}」，请输入你的处理要求`)
    await Promise.all([loadConvs(), loadMessages()])
    focusInput()
  } catch (e) {
    toastError(e)
  } finally {
    uploadingName.value = ''
  }
}

// ---------------------------------------------------------------- 拖拽上传

function onDragOver(e: DragEvent) {
  if (e.dataTransfer?.types?.includes('Files')) {
    dragActive.value = true
  }
}
function onDragLeave(e: DragEvent) {
  if (!e.relatedTarget) dragActive.value = false
}
function onDrop(e: DragEvent) {
  dragActive.value = false
  const files = Array.from(e.dataTransfer?.files || [])
  if (files.length) void handleFiles(files.slice(0, 5))
}

// ---------------------------------------------------------------- 推理轨迹 / 预览

function openTrace(taskId: number) {
  traceTaskId.value = taskId
  traceVisible.value = true
}

function openPreview(t: { kind: 'file' | 'artifact'; id: number; name: string }) {
  previewTitle.value = t.name
  if (t.kind === 'file') {
    previewSrc.value = api.filePreviewUrl(t.id)
    previewDownloadUrl.value = api.fileDownloadUrl(t.id)
  } else {
    previewSrc.value = api.artifactPreviewUrl(t.id)
    previewDownloadUrl.value = api.artifactDownloadUrl(t.id)
  }
  previewVisible.value = true
}

// ---------------------------------------------------------------- 输入框

function usePrompt(prompt: string) {
  input.value = prompt
  focusInput()
}

function focusInput() {
  nextTick(() => taRef.value?.focus())
}

function autoGrow() {
  const ta = taRef.value
  if (!ta) return
  ta.style.height = 'auto'
  ta.style.height = `${Math.min(ta.scrollHeight, 168)}px`
}

function resetTextarea() {
  nextTick(() => {
    const ta = taRef.value
    if (ta) {
      ta.style.height = 'auto'
    }
  })
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    void send()
  }
}

// ---------------------------------------------------------------- 滚动 / 错误

function isNearBottom(): boolean {
  const el = scrollEl.value
  if (!el) return true
  return el.scrollHeight - el.scrollTop - el.clientHeight < 140
}

function scrollToBottom(behavior: ScrollBehavior = 'smooth') {
  const el = scrollEl.value
  if (!el) return
  el.scrollTo({ top: el.scrollHeight, behavior })
}

function errText(e: unknown): string {
  const err = e as ApiError
  let msg = err?.message || '操作失败，请稍后重试'
  if (err?.requestId) msg += `（request_id: ${err.requestId}）`
  return msg
}

function toastError(e: unknown) {
  ElMessage.error({ message: errText(e), duration: 4000, showClose: true })
}

// ---------------------------------------------------------------- 生命周期

onMounted(async () => {
  await Promise.all([loadConvs(), loadTools()])
  if (convs.value.length) {
    await openConversation(convs.value[0].id, false)
  }
})

onUnmounted(() => clearTimeout(pollTimer))
</script>

<style scoped>
.workspace {
  height: 100vh;
  display: flex;
  background: var(--bg);
  overflow: hidden;
  position: relative;
}

/* ============ 侧边栏 ============ */
.sidebar {
  flex: 0 0 276px;
  width: 276px;
  height: 100%;
  display: flex;
  flex-direction: column;
  padding: 18px 14px 14px;
  color: #cbd5e1;
  background:
    radial-gradient(600px 300px at -20% -10%, rgba(59, 130, 246, 0.28), transparent 60%),
    linear-gradient(180deg, #0b1220 0%, #0f172a 55%, #0b1220 100%);
  z-index: 1200;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 2px 4px 16px;
}
.brand-mark {
  width: 36px;
  height: 36px;
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 11px;
  color: #fff;
  background: linear-gradient(135deg, #3b82f6, #1d4ed8);
  box-shadow: 0 10px 24px -10px rgba(59, 130, 246, 0.9);
}
.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}
.brand-text strong {
  font-size: 14.5px;
  color: #f1f5f9;
  letter-spacing: 0.3px;
}
.brand-text span {
  font-size: 11.5px;
  color: #7c8ca3;
}
.new-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  width: 100%;
  height: 40px;
  border-radius: 11px;
  border: 1px solid rgba(148, 163, 184, 0.22);
  background: rgba(255, 255, 255, 0.06);
  color: #e2e8f0;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.15s;
}
.new-btn:hover {
  background: rgba(59, 130, 246, 0.24);
  border-color: rgba(96, 165, 250, 0.45);
  color: #fff;
}
.conv-label {
  margin: 18px 6px 8px;
  font-size: 11px;
  letter-spacing: 0.8px;
  color: #64748b;
}
.conv-list {
  flex: 1;
  overflow-y: auto;
  padding-right: 2px;
  margin-right: -4px;
}
.conv-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 9px;
  border-radius: 10px;
  cursor: pointer;
  font-size: 13px;
  color: #b6c2d4;
  transition: background 0.15s, color 0.15s;
}
.conv-item:hover {
  background: rgba(255, 255, 255, 0.06);
  color: #e2e8f0;
}
.conv-item.active {
  background: rgba(59, 130, 246, 0.2);
  color: #fff;
  box-shadow: inset 2px 0 0 #60a5fa;
}
.conv-dot {
  flex: 0 0 auto;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #475569;
}
.conv-item.active .conv-dot {
  background: #60a5fa;
  box-shadow: 0 0 0 3px rgba(96, 165, 250, 0.2);
}
.conv-title {
  flex: 1;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.conv-del {
  flex: 0 0 auto;
  width: 24px;
  height: 24px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: #7c8ca3;
  opacity: 0;
  cursor: pointer;
  transition: all 0.15s;
}
.conv-item:hover .conv-del {
  opacity: 1;
}
.conv-del:hover {
  background: rgba(248, 113, 113, 0.16);
  color: #f87171;
}
.conv-empty {
  flex: 1;
  padding: 28px 10px;
  text-align: center;
  font-size: 12.5px;
  line-height: 1.9;
  color: #5b6b82;
}
.sidebar-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid rgba(148, 163, 184, 0.14);
}
.user-card {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 9px;
}
.user-avatar {
  flex: 0 0 auto;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #0ea5e9, #6366f1);
}
.user-meta {
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}
.user-meta strong {
  font-size: 13px;
  color: #e2e8f0;
  font-weight: 600;
}
.user-meta span {
  font-size: 11px;
  color: #7c8ca3;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.logout-btn {
  flex: 0 0 auto;
  width: 30px;
  height: 30px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #7c8ca3;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.logout-btn:hover {
  background: rgba(248, 113, 113, 0.16);
  color: #f87171;
}
.sidebar-mask {
  display: none;
}

/* ============ 主区域 ============ */
.main {
  flex: 1;
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #f8fafc 0%, #f1f5f9 100%);
}
.topbar {
  flex: 0 0 auto;
  height: 56px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 22px;
  background: rgba(255, 255, 255, 0.86);
  border-bottom: 1px solid var(--line);
  backdrop-filter: blur(8px);
  z-index: 5;
}
.menu-btn {
  display: none;
  width: 34px;
  height: 34px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #fff;
  color: var(--ink-600);
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.topbar-title {
  flex: 1;
  min-width: 0;
  font-size: 14.5px;
  font-weight: 600;
  color: var(--ink-800);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.topbar-right {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 10px;
}
.online {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  background: #ecfdf5;
  color: #047857;
  font-size: 12px;
  font-weight: 500;
}
.online i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #10b981;
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.18);
}

.chat-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 26px 24px 8px;
  scroll-behavior: smooth;
}
.chat-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 60px 0;
  color: var(--ink-500);
  font-size: 13.5px;
}
.message-list {
  max-width: 940px;
  margin: 0 auto;
  width: 100%;
}

/* ---------- 欢迎页 ---------- */
.welcome {
  max-width: 880px;
  margin: 3vh auto 0;
  text-align: center;
  padding: 0 6px 20px;
}
.welcome-badge {
  display: inline-flex;
  align-items: center;
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--brand-50);
  border: 1px solid #dbeafe;
  color: var(--brand-700);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.3px;
}
.welcome h1 {
  margin: 16px 0 10px;
  font-size: 28px;
  font-weight: 650;
  color: var(--ink-900);
  letter-spacing: 0.3px;
}
.welcome-sub {
  max-width: 640px;
  margin: 0 auto 26px;
  color: var(--ink-500);
  font-size: 14.5px;
  line-height: 1.75;
}
.cap-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  text-align: left;
}
.cap-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: #fff;
  box-shadow: var(--shadow-xs);
  cursor: pointer;
  text-align: left;
  transition: transform 0.15s ease, box-shadow 0.15s ease, border-color 0.15s ease;
}
.cap-card:hover {
  transform: translateY(-2px);
  border-color: #cbd5e1;
  box-shadow: var(--shadow-md);
}
.cap-top {
  display: flex;
  gap: 10px;
  align-items: flex-start;
}
.cap-icon {
  flex: 0 0 auto;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.cap-icon.blue { background: #eff6ff; color: #2563eb; }
.cap-icon.indigo { background: #eef2ff; color: #4f46e5; }
.cap-icon.green { background: #ecfdf5; color: #059669; }
.cap-icon.amber { background: #fffbeb; color: #d97706; }
.cap-icon.purple { background: #f5f3ff; color: #7c3aed; }
.cap-icon.pink { background: #fdf2f8; color: #db2777; }
.cap-body {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.cap-body strong {
  font-size: 13.5px;
  color: var(--ink-900);
  font-weight: 600;
}
.cap-body span {
  font-size: 12px;
  color: var(--ink-500);
  line-height: 1.55;
}
.cap-prompt {
  display: block;
  padding: 6px 9px;
  border-radius: 8px;
  background: var(--brand-50);
  color: var(--brand-700);
  font-size: 12px;
  line-height: 1.5;
}
.cap-prompt::before {
  content: '→ ';
  color: var(--brand-500);
}
.welcome-steps {
  margin-top: 24px;
  padding-top: 16px;
  border-top: 1px dashed var(--line);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}
.ws-title {
  font-size: 12px;
  color: var(--ink-400);
}
.ws-flow {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
  align-items: center;
}
.ws-flow span {
  padding: 4px 10px;
  border-radius: 999px;
  background: #fff;
  border: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-600);
}
.ws-flow i {
  font-style: normal;
  color: var(--ink-300);
  font-size: 12px;
}

/* ---------- 输入区 ---------- */
.composer-wrap {
  flex: 0 0 auto;
  padding: 8px 24px 14px;
  background: linear-gradient(180deg, rgba(244, 246, 251, 0), #f1f5f9 34%);
}
.composer {
  max-width: 940px;
  margin: 0 auto;
  padding: 10px 12px 8px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 16px;
  box-shadow: 0 12px 30px -20px rgba(15, 23, 42, 0.35);
  transition: border-color 0.15s, box-shadow 0.15s;
}
.composer:focus-within {
  border-color: #93c5fd;
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.12), 0 12px 30px -20px rgba(15, 23, 42, 0.35);
}
.composer.is-dragging {
  border-color: var(--brand-500);
  background: var(--brand-50);
}
.uploading {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px 4px 6px;
  font-size: 12px;
  color: var(--brand-700);
}
.composer-input {
  display: block;
  width: 100%;
  border: none;
  outline: none;
  resize: none;
  padding: 4px 6px;
  background: transparent;
  color: var(--ink-900);
  font-size: 14.5px;
  line-height: 1.6;
  max-height: 168px;
  overflow-y: auto;
}
.composer-input::placeholder {
  color: var(--ink-400);
}
.composer-input:disabled {
  opacity: 0.7;
}
.composer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 6px;
}
.composer-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.attach-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 10px;
  border: none;
  border-radius: 9px;
  background: #f1f5f9;
  color: var(--ink-600);
  font-size: 12.5px;
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.15s;
}
.attach-btn:hover:not(:disabled) {
  background: #e2e8f0;
  color: var(--ink-800);
}
.attach-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.composer-tip {
  font-size: 11.5px;
  color: var(--ink-400);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.send-btn {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 34px;
  padding: 0 16px;
  border: none;
  border-radius: 10px;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 8px 16px -8px rgba(37, 99, 235, 0.85);
  transition: filter 0.15s, opacity 0.15s;
}
.send-btn:hover:not(:disabled) {
  filter: brightness(1.06);
}
.send-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
  box-shadow: none;
}
.composer-hint {
  max-width: 940px;
  margin: 8px auto 0;
  text-align: center;
  font-size: 11.5px;
  color: var(--ink-400);
}
.hidden-file {
  display: none;
}
.spinner {
  width: 14px;
  height: 14px;
  border: 2px solid rgba(37, 99, 235, 0.2);
  border-top-color: var(--brand-600);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
  flex: 0 0 auto;
}
.send-btn .spinner {
  border-color: rgba(255, 255, 255, 0.45);
  border-top-color: #fff;
}
@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ---------- 拖拽遮罩 ---------- */
.drop-overlay {
  position: fixed;
  inset: 0;
  z-index: 3000;
  background: rgba(37, 99, 235, 0.08);
  backdrop-filter: blur(2px);
  display: flex;
  align-items: center;
  justify-content: center;
  pointer-events: none;
}
.drop-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 28px 40px;
  border-radius: 18px;
  border: 2px dashed #60a5fa;
  background: #fff;
  color: var(--brand-700);
  font-size: 15px;
  font-weight: 600;
  box-shadow: var(--shadow-md);
}

/* ============ 响应式 ============ */
@media (max-width: 1080px) {
  .cap-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 960px) {
  .sidebar {
    position: fixed;
    left: 0;
    top: 0;
    bottom: 0;
    transform: translateX(-102%);
    transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
    box-shadow: 20px 0 50px -20px rgba(15, 23, 42, 0.5);
  }
  .sidebar.open {
    transform: translateX(0);
  }
  .sidebar-mask {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 1100;
    background: rgba(15, 23, 42, 0.45);
  }
  .menu-btn {
    display: inline-flex;
  }
  .topbar {
    padding: 0 14px;
  }
  .chat-scroll {
    padding: 18px 14px 8px;
  }
  .composer-wrap {
    padding: 8px 12px 12px;
  }
  .welcome {
    margin-top: 2vh;
  }
  .welcome h1 {
    font-size: 23px;
  }
  .composer-tip {
    display: none;
  }
}

@media (max-width: 640px) {
  .cap-grid {
    grid-template-columns: 1fr;
  }
  .welcome-sub {
    font-size: 13.5px;
  }
  .topbar-right .online {
    display: none;
  }
}
</style>
