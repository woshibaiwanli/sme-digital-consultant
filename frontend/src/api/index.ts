import client from './client'

// ---------------------------------------------------------------- 类型

export interface Conversation {
  id: number
  title: string
  createdAt?: string
  deleted?: boolean
}

export interface AttachmentRef {
  name: string
  size?: number
  ext?: string
  audio?: boolean
}

export interface RunTask {
  id: number
  taskType: string
  enterpriseProjectId?: number | null
  status: string
  progress?: number
  stage?: string
  errorCode?: string
  errorMsg?: string
  retryable?: boolean
  createdAt?: string
  finishedAt?: string
  result?: Record<string, any>
}

export interface TaskInfo extends RunTask {
  startedAt?: string
}

export interface Artifact {
  id: number
  name: string
  mime?: string
  sizeBytes?: number
  createdAt?: string
}

export interface RunInfo {
  runId: number
  status: string
  errorCode?: string
  errorMsg?: string
  stepsCount?: number
  modelId?: string
  startedAt?: string
  finishedAt?: string
  artifacts: Artifact[]
  tasks: RunTask[]
}

export interface ChatMessage {
  id: number
  role: 'USER' | 'ASSISTANT'
  content?: string
  createdAt?: string
  fileRef?: AttachmentRef
  task?: TaskInfo
  run?: RunInfo
}

export interface TraceStep {
  id: number
  seq: number
  type: string
  thought?: string
  toolName?: string
  toolArgs?: string
  observation?: string
  success?: boolean
  latencyMs?: number
  createdAt?: string
}

export interface RunTrace {
  run: any
  steps: TraceStep[]
  artifacts?: Artifact[]
  tasks?: RunTask[]
}

// ---------------------------------------------------------------- 接口（唯一业务入口：/api/agent）

export const api = {
  login: (username: string, password: string) =>
    client.post('/auth/login', { username, password }),
  logout: () => client.post('/auth/logout'),
  me: () => client.get('/auth/me'),

  // 会话
  conversations: () => client.get<Conversation[]>('/agent/conversations'),
  createConversation: (body: { title?: string } = {}) =>
    client.post<{ id: number }>('/agent/conversations', body),
  deleteConversation: (id: number) => client.delete(`/agent/conversations/${id}`),

  // 消息
  messages: (convId: number) => client.get<ChatMessage[]>(`/agent/conversations/${convId}/messages`),
  postMessage: (convId: number, content: string) =>
    client.post<{ messageId: number; replyId: number; taskId: number; runId: number }>(
      `/agent/conversations/${convId}/messages`, { content }),

  // 附件
  uploadAttachment: (convId: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return client.post<{ messageId: number; attachmentId: number; name: string; ext: string; size: number }>(
      `/agent/conversations/${convId}/attachments`, form)
  },

  // 运行轨迹 / 任务
  runByTask: (taskId: number) => client.get<RunTrace>(`/agent/runs/by-task/${taskId}`),
  task: (id: number) => client.get<TaskInfo>(`/agent/tasks/${id}`),
  retryTask: (id: number) => client.post<{ taskId: number }>(`/agent/tasks/${id}/retry`),
  tools: () => client.get<{ name: string; description: string; argsSpec: string }[]>('/agent/tools'),

  // 文件地址（浏览器直接打开/下载，依赖同源 Cookie）
  messageFileUrl: (messageId: number) => `/api/agent/messages/${messageId}/file`,
  artifactDownloadUrl: (id: number) => `/api/agent/artifacts/${id}/download`,
  artifactPreviewUrl: (id: number) => `/api/agent/artifacts/${id}/preview`,
  fileDownloadUrl: (fileId: number) => `/api/agent/files/${fileId}/download`,
  filePreviewUrl: (fileId: number) => `/api/agent/files/${fileId}/preview`
}

export default api
