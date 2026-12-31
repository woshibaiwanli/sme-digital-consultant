import client from './client'

// ---- 类型 ----
export interface Policy { id: number; code: string; name: string; type: string; region?: string }
export interface EpListItem {
  id: number; enterpriseName: string; creditCode?: string; industry?: string
  policyName: string; policyType: string; status: string
  screeningConclusion?: string; surveyDate?: string; diagnosisLevel?: string
  createdAt?: string
}
export interface FileItem {
  id: number; stage: string; kind: string; source: string; fileName: string
  mime?: string; sizeBytes: number; effectiveAt?: string; current: boolean
  missingReason?: string
}
export interface EpDetail {
  id: number
  enterprise: any
  policy: any
  surveyDate?: string
  digitalStage?: string
  willingness?: string
  priority?: string
  existingSystem?: string
  conclusion?: string
  conclusionEffective: string
  diagnosisLevel?: string
  status: string
  stages: Record<string, FileItem[]>
  hasValid: Record<string, boolean>
  missingCount: Record<string, number>
  canEnterInterview: boolean
  canEnterSolution: boolean
  canEnterDeclaration: boolean
  canGenerateSolution: boolean
  latestSurvey?: any
  screeningExtract?: any
}
export interface Task {
  id: number; taskType: string; status: string; progress: number; stage?: string
  errorCode?: string; errorMsg?: string; retryable?: boolean; resultJson?: string
}

export const STATUS_LABELS: Record<string, string> = {
  TO_SCREENING: '待初筛',
  TO_INTERVIEW: '待诊断',
  TO_SOLUTION: '待出方案',
  TO_DECLARATION: '待出申报书',
  DECLARED: '已出申报书'
}

// ---- 接口 ----
export const api = {
  login: (username: string, password: string) =>
    client.post('/auth/login', { username, password }),
  logout: () => client.post('/auth/logout'),
  me: () => client.get('/auth/me'),

  policies: () => client.get('/policy-projects'),
  createPolicy: (body: any) => client.post('/policy-projects', body),

  listEps: (params: any) => client.get('/enterprise-projects', { params }),
  epDetail: (id: number) => client.get(`/enterprise-projects/${id}`),
  createEp: (body: any) => client.post('/enterprise-projects', body),

  uploadScreening: (id: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return client.post(`/enterprise-projects/${id}/screening/file`, form)
  },
  applyScreening: (id: number, body: any) =>
    client.patch(`/enterprise-projects/${id}/screening/fields`, body),

  uploadSurvey: (id: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return client.post(`/enterprise-projects/${id}/interview/file`, form)
  },
  generateReport: (id: number) =>
    client.post(`/enterprise-projects/${id}/interview/report`),

  generateSolution: (id: number) =>
    client.post(`/enterprise-projects/${id}/solution/generate`),
  uploadSolution: (id: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return client.post(`/enterprise-projects/${id}/solution/file`, form)
  },

  setCreditCode: (id: number, creditCode: string) =>
    client.patch(`/enterprise-projects/${id}/declaration/credit-code`, { creditCode }),
  generateDeclaration: (id: number) =>
    client.post(`/enterprise-projects/${id}/declaration/generate`),
  uploadDeclarationFiles: (id: number, files: File[]) => {
    const form = new FormData()
    files.forEach(f => form.append('files', f))
    return client.post(`/enterprise-projects/${id}/declaration/files`, form)
  },

  task: (id: number) => client.get(`/tasks/${id}`),
  retryTask: (id: number) => client.post(`/tasks/${id}/retry`),

  fileUrl: (epId: number, fileId: number, preview = false) =>
    `/api/enterprise-projects/${epId}/files/${fileId}/${preview ? 'preview' : 'download'}`,
  deleteFile: (epId: number, fileId: number) =>
    client.delete(`/enterprise-projects/${epId}/files/${fileId}`),

  funnel: (params: any) => client.get('/dashboard/funnel', { params }),
  levels: (params: any) => client.get('/dashboard/levels', { params }),
  trend: (params: any) => client.get('/dashboard/trend', { params }),
  cycle: (params: any) => client.get('/dashboard/cycle', { params }),

  // AI 助手
  aiConversations: () => client.get('/ai/conversations'),
  aiCreateConversation: (body?: any) => client.post('/ai/conversations', body || {}),
  aiDeleteConversation: (id: number) => client.delete(`/ai/conversations/${id}`),
  aiMessages: (id: number) => client.get(`/ai/conversations/${id}/messages`),
  aiPostMessage: (id: number, content: string, sourceFileId?: number) =>
    client.post(`/ai/conversations/${id}/messages`, { content, sourceFileId }),
  aiUploadReport: (id: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return client.post(`/ai/conversations/${id}/report`, form)
  },
  aiUploadAudio: (id: number, file: File) => {
    const form = new FormData()
    form.append('file', file)
    return client.post(`/ai/conversations/${id}/audio`, form)
  },
  aiMessageFileUrl: (messageId: number) => `/api/ai/messages/${messageId}/file`,

  // 知识库
  kbDocuments: () => client.get('/kb/documents'),
  kbAddText: (body: { title: string; category?: string; content: string }) =>
    client.post('/kb/documents', body),
  kbUpload: (file: File, title?: string, category?: string) => {
    const form = new FormData()
    form.append('file', file)
    if (title) form.append('title', title)
    if (category) form.append('category', category)
    return client.post('/kb/documents/upload', form)
  },
  kbDelete: (id: number) => client.delete(`/kb/documents/${id}`),
  kbChunks: (id: number) => client.get(`/kb/documents/${id}/chunks`),
  kbSearch: (q: string, topK = 4) => client.get('/kb/search', { params: { q, topK } }),

  // 智能体（ReAct）
  agentRunByTask: (taskId: number) => client.get(`/agent/runs/by-task/${taskId}`),
  agentRun: (id: number) => client.get(`/agent/runs/${id}`),
  agentTools: () => client.get('/agent/tools')
}
