<template>
  <el-container class="ai-page">
    <el-aside width="260px" class="conv-list">
      <el-button type="primary" style="width: 100%; margin-bottom: 8px" @click="createConv">新建对话</el-button>
      <div v-for="c in convs" :key="c.id" class="conv-item" :class="{ active: c.id === currentId }"
           @click="openConv(c.id)">
        <span class="conv-title">{{ c.title }}</span>
        <el-button link type="danger" size="small" @click.stop="removeConv(c.id)">删除</el-button>
      </div>
    </el-aside>
    <el-main class="chat-pane" v-if="currentId">
      <div class="messages" ref="msgBox">
        <div v-for="m in messages" :key="m.id" class="msg" :class="m.role">
          <div class="bubble">
            <template v-if="m.fileRef?.key && !m.fileRef?.audio && m.role === 'USER'">
              📄 已上传报告：{{ m.fileRef.name }}
            </template>
            <template v-else-if="m.fileRef?.audio && m.role === 'USER'">🎙️ 已上传音频：{{ m.fileRef.name }}</template>
            <template v-if="m.content">{{ m.content }}</template>
            <div v-if="m.fileRef?.key && m.role === 'ASSISTANT'" style="margin-top: 6px">
              <el-button size="small" type="primary" link @click="downloadFile(m.id)">下载修改后报告</el-button>
            </div>
            <div v-if="m.task" style="margin-top: 6px">
              <el-tag v-if="['pending','running'].includes(m.task.status)" type="info" size="small">
                {{ m.task.stage || '处理中' }}（{{ m.task.progress }}%）
              </el-tag>
              <el-tag v-else-if="m.task.status === 'failed'" type="danger" size="small">
                失败：{{ m.task.errorCode }} {{ m.task.errorMsg }}
              </el-tag>
              <el-button v-if="m.task.status === 'failed' && m.task.retryable" size="small"
                         type="danger" plain style="margin-left: 6px" @click="retry(m.task.id)">重试</el-button>
              <el-button v-if="m.task.taskType === 'AGENT_RUN' && m.task.status === 'succeeded'"
                         size="small" type="primary" link style="margin-left: 6px"
                         @click="showSteps(m.task.id)">查看推理过程</el-button>
            </div>
          </div>
        </div>
      </div>
      <div class="input-bar">
        <el-upload :show-file-list="false" accept=".doc,.docx" :before-upload="f => uploadReport(f)">
          <el-button>📄 上传报告</el-button>
        </el-upload>
        <el-upload :show-file-list="false" accept=".wav,.mp3" :before-upload="f => uploadAudio(f)">
          <el-button>🎙️ 上传音频</el-button>
        </el-upload>
        <el-input v-model="input"
                  placeholder="直接提问（如：查一下楚天云溪的进度 / 政策对设备联网有什么要求 / 看下今年漏斗数据）；上传报告后输入 润色 / 改写 / 扩写 / 总结 / 排版 可修改报告"
                  @keyup.enter="send" />
        <el-button type="primary" :disabled="!input" @click="send">发送</el-button>
      </div>
    </el-main>
    <el-main v-else class="chat-pane">
      <el-empty description="选择或新建一个对话" />
    </el-main>

    <!-- 智能体推理过程（ReAct 步骤时间线，数据来自 agent_step 表） -->
    <el-dialog v-model="stepsVisible" title="智能体推理过程（ReAct）" width="72%" top="6vh">
      <div v-if="stepsRun" class="run-meta">
        <el-tag size="small" :type="stepsRun.status === 'SUCCEEDED' ? 'success' : 'warning'">
          {{ stepsRun.status }}
        </el-tag>
        <span>模型：{{ stepsRun.modelId || '-' }}</span>
        <span>步数：{{ stepsRun.stepsCount }}</span>
        <span v-if="stepsRun.errorCode">标记：{{ stepsRun.errorCode }}</span>
      </div>
      <div v-loading="stepsLoading" class="steps-box">
        <div v-for="s in steps" :key="s.id" class="step" :class="'step-' + s.type">
          <div class="step-head">
            <span class="step-badge">{{ badgeOf(s.type) }}</span>
            <span v-if="s.type === 'ACTION'" class="step-tool">工具：{{ s.toolName }}</span>
            <el-tag v-if="s.type === 'OBSERVATION' && s.success === false" type="danger" size="small">失败</el-tag>
            <el-tag v-if="s.type === 'OBSERVATION' && s.success === true" type="success" size="small">成功</el-tag>
            <span v-if="s.latencyMs !== null && s.latencyMs !== undefined" class="step-cost">{{ s.latencyMs }} ms</span>
          </div>
          <div v-if="s.thought" class="step-text">{{ s.thought }}</div>
          <pre v-if="s.toolArgs" class="step-pre">参数：{{ s.toolArgs }}</pre>
          <pre v-if="s.observation" class="step-pre">{{ s.observation }}</pre>
        </div>
        <el-empty v-if="!stepsLoading && !steps.length" description="暂无步骤" />
      </div>
    </el-dialog>
  </el-container>
</template>

<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref } from 'vue'
import { api } from '../api'
import type { ApiError } from '../api/client'
import { ElMessage } from 'element-plus'

const convs = ref<any[]>([])
const currentId = ref<number>()
const messages = ref<any[]>([])
const input = ref('')
const msgBox = ref<HTMLElement>()
let timer: any = null

// 推理过程弹窗
const stepsVisible = ref(false)
const stepsLoading = ref(false)
const stepsRun = ref<any>(null)
const steps = ref<any[]>([])

async function loadConvs() {
  const r = await api.aiConversations()
  convs.value = r.data
}

async function createConv() {
  const r = await api.aiCreateConversation({})
  await loadConvs()
  openConv(r.data.id)
}

async function openConv(id: number) {
  currentId.value = id
  await loadMessages()
}

async function loadMessages() {
  if (!currentId.value) return
  const r = await api.aiMessages(currentId.value)
  messages.value = r.data
  scheduleRefresh()
  await nextTick()
  msgBox.value?.scrollTo(0, msgBox.value.scrollHeight)
}

function scheduleRefresh() {
  clearTimeout(timer)
  const hasRunning = messages.value.some(m =>
    m.task && ['pending', 'running'].includes(m.task.status))
  if (hasRunning) {
    timer = setTimeout(loadMessages, 3000)
  }
}

async function send() {
  if (!currentId.value || !input.value.trim()) return
  try {
    await api.aiPostMessage(currentId.value, input.value.trim())
    input.value = ''
    await loadMessages()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '发送失败')
  }
}

async function uploadReport(file: File) {
  if (!currentId.value) return false
  try {
    await api.aiUploadReport(currentId.value, file)
    ElMessage.success('报告已上传')
    await loadMessages()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '上传失败')
  }
  return false
}

async function uploadAudio(file: File) {
  if (!currentId.value) return false
  try {
    await api.aiUploadAudio(currentId.value, file)
    ElMessage.success('音频已上传，正在转写，可稍后回来查看结果')
    await loadMessages()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '上传失败')
  }
  return false
}

async function retry(taskId: number) {
  try {
    await api.retryTask(taskId)
    ElMessage.success('已重新提交')
    await loadMessages()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '重试失败')
  }
}

async function downloadFile(messageId: number) {
  window.open(api.aiMessageFileUrl(messageId), '_blank')
}

async function removeConv(id: number) {
  await api.aiDeleteConversation(id)
  if (currentId.value === id) {
    currentId.value = undefined
    messages.value = []
  }
  await loadConvs()
}

async function showSteps(taskId: number) {
  stepsVisible.value = true
  stepsLoading.value = true
  stepsRun.value = null
  steps.value = []
  try {
    const r = await api.agentRunByTask(taskId)
    stepsRun.value = r.data.run
    steps.value = r.data.steps || []
  } catch (e) {
    ElMessage.error((e as ApiError).message || '加载推理过程失败')
  } finally {
    stepsLoading.value = false
  }
}

function badgeOf(type: string) {
  switch (type) {
    case 'THOUGHT': return '💭 思考'
    case 'ACTION': return '🔧 行动'
    case 'OBSERVATION': return '👁 观察'
    case 'FINAL': return '✅ 最终回答'
    case 'ERROR': return '⚠️ 异常'
    default: return type
  }
}

onMounted(loadConvs)
onUnmounted(() => clearTimeout(timer))
</script>

<style scoped>
.ai-page { height: calc(100vh - 100px); background: #fff; }
.conv-list { border-right: 1px solid #e4e7ed; padding: 12px; overflow: auto; }
.conv-item { display: flex; justify-content: space-between; align-items: center;
  padding: 8px; border-radius: 6px; cursor: pointer; font-size: 13px; }
.conv-item:hover { background: #f5f7fa; }
.conv-item.active { background: #ecf5ff; }
.conv-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1; }
.chat-pane { display: flex; flex-direction: column; }
.messages { flex: 1; overflow: auto; padding: 12px; }
.msg { display: flex; margin-bottom: 10px; }
.msg.USER { justify-content: flex-start; }
.msg.ASSISTANT { justify-content: flex-end; }
.bubble { max-width: 70%; padding: 10px 14px; border-radius: 10px; font-size: 14px; white-space: pre-wrap; }
.msg.USER .bubble { background: #f0f2f5; }
.msg.ASSISTANT .bubble { background: #ecf5ff; }
.input-bar { display: flex; gap: 8px; padding: 12px; border-top: 1px solid #e4e7ed; }

.run-meta { display: flex; gap: 12px; align-items: center; color: #606266; font-size: 13px; margin-bottom: 10px; }
.steps-box { max-height: 64vh; overflow: auto; }
.step { border-left: 3px solid #dcdfe6; padding: 6px 10px; margin: 10px 0; background: #fafbfc; border-radius: 0 6px 6px 0; }
.step-THOUGHT { border-left-color: #909399; }
.step-ACTION { border-left-color: #409eff; }
.step-OBSERVATION { border-left-color: #67c23a; }
.step-FINAL { border-left-color: #67c23a; background: #f0f9eb; }
.step-ERROR { border-left-color: #f56c6c; background: #fef0f0; }
.step-head { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.step-badge { font-weight: 600; }
.step-tool { color: #409eff; font-family: Consolas, monospace; }
.step-cost { color: #909399; font-size: 12px; margin-left: auto; }
.step-text { margin-top: 4px; font-size: 13px; white-space: pre-wrap; }
.step-pre { margin: 6px 0 0; padding: 6px 8px; background: #fff; border: 1px solid #ebeef5; border-radius: 4px;
  font-size: 12px; white-space: pre-wrap; word-break: break-all; max-height: 200px; overflow: auto; }
</style>
