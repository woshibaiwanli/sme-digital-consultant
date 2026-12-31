import { marked } from 'marked'
import DOMPurify from 'dompurify'

marked.setOptions({ gfm: true, breaks: true })

/** 渲染智能体返回的 Markdown（防止 XSS：DOMPurify 白名单净化）。 */
export function renderMarkdown(text?: string | null): string {
  if (!text) return ''
  const html = marked.parse(text, { async: false }) as string
  return DOMPurify.sanitize(html)
}

/** 时间：今天显示 HH:mm，其他显示 MM-DD HH:mm。 */
export function fmtTime(iso?: string | null): string {
  if (!iso) return ''
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 16)
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  const hm = `${pad(d.getHours())}:${pad(d.getMinutes())}`
  if (d.toDateString() === now.toDateString()) return hm
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${hm}`
}

export function fmtSize(bytes?: number | null): string {
  if (bytes === null || bytes === undefined) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

/** 把 JSON 字符串格式化为缩进文本（解析失败时原样返回）。 */
export function prettyJson(raw?: string | null): string {
  if (!raw) return ''
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
}

export function extOf(name?: string | null): string {
  if (!name) return ''
  const i = name.lastIndexOf('.')
  return i < 0 ? '' : name.slice(i + 1).toLowerCase()
}

export const ROLE_LABELS: Record<string, string> = {
  ADMIN: '系统管理员',
  CUSTOMER_MANAGER: '客户经理',
  SOLUTION_MANAGER: '解决方案经理',
  PROJECT_MANAGER: '项目经理'
}

/** 后端任务类型 → 用户可读名称。 */
export const TASK_LABELS: Record<string, string> = {
  SCREEN_EXTRACT: '初筛调研表识别',
  SURVEY_PARSE: '评测调研表解析',
  REPORT_GENERATE: '诊断报告生成',
  SOLUTION_GENERATE: '解决方案生成',
  DECLARATION_GENERATE: '申报书生成',
  AGENT_RUN: '智能推理'
}
