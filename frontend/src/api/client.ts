import axios from 'axios'

export interface ApiError extends Error {
  code?: string
  detail?: any
  requestId?: string
  retryable?: boolean
  status?: number
}

function getCsrfToken(): string {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/)
  return m ? decodeURIComponent(m[1]) : ''
}

const client = axios.create({
  baseURL: '/api',
  withCredentials: true,
  timeout: 120000
})

client.interceptors.request.use((config) => {
  const method = (config.method || 'get').toLowerCase()
  if (method !== 'get' && method !== 'head') {
    const token = getCsrfToken()
    if (token) {
      config.headers['X-XSRF-TOKEN'] = token
    }
  }
  return config
})

client.interceptors.response.use(
  (resp) => resp,
  (error) => {
    const data = error.response?.data || {}
    const err = new Error(data.message || error.message || '请求失败') as ApiError
    err.code = data.code
    err.detail = data.detail
    err.requestId = data.requestId
    err.retryable = data.retryable
    err.status = error.response?.status
    if (err.status === 401 && !location.pathname.startsWith('/login')) {
      location.href = '/login'
    }
    return Promise.reject(err)
  }
)

export default client
