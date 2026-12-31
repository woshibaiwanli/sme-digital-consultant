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
            </div>
          </div>
        </div>
      </div>
      <div class="input-bar">
        <el-upload :show-file-list="false" accept=".doc,.docx" :before-upload="f => uploadReport(f)">
          <el-button>📄 上传报告</el-button>
        </el-upload>
        <el-upload :show-file-list="false" accept=".wav,.mp3" :before-upload="f => uploadAudio(f)">
          <el-button>🎙️ 上传音频（自动转写）</el-button>
        </el-upload>
        <el-input v-model="input" placeholder="输入优化要求（支持：润色 / 改写 / 扩写 / 总结 / 排版）"
                  @keyup.enter="send" />
        <el-button type="primary" :disabled="!input" @click="send">发送</el-button>
      </div>
    </el-main>
    <el-main v-else class="chat-pane">
      <el-empty description="选择或新建一个对话" />
    </el-main>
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
.bubble { max-width: 70%; padding: 10px 14px; border-radius: 10px; font-size: 14px; }
.msg.USER .bubble { background: #f0f2f5; }
.msg.ASSISTANT .bubble { background: #ecf5ff; }
.input-bar { display: flex; gap: 8px; padding: 12px; border-top: 1px solid #e4e7ed; }
</style>
