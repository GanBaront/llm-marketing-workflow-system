// 文件职责：全局 axios 实例封装，作为所有后端 API 请求的统一入口。
// 主要内容：导出 http 实例，配置 API baseURL（默认 /api）、15 秒超时与 JSON 请求头。
import axios from 'axios'
import { clearWorkspace, currentWorkspace, requestedWorkspace, switchWorkspace, type Workspace } from '../workspace'
import { canonicalJson, scopeFileUrls } from './materialUrls'

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 15_000,
  headers: { 'Content-Type': 'application/json' },
})

const workspacePath = '/v1/workspace'
http.interceptors.request.use(config => {
  if (!config.url?.startsWith('/v1/auth/')) config.headers.set('X-Workspace-Id', requestedWorkspace)
  if (config.data && /^\/v1\/(management\/products|creative-projects)(\/|$)/.test(config.url ?? '')) {
    config.data = canonicalJson(config.data)
  }
  return config
})

export async function loadWorkspace() {
  const { data } = await http.get<Workspace>(workspacePath)
  const current = currentWorkspace.value
  if (current.userId && current.userId !== data.userId) {
    switchWorkspace('personal')
    return false
  }
  // 降权后清空已缓存的业务页，包括打开中的审核结果、画布与组织名单。
  if (current.userId && (current.permissions.some(p => !data.permissions.includes(p))
    || (current.permissions.includes('manage') && current.departmentId !== data.departmentId))) {
    switchWorkspace(data.id)
    return false
  }
  currentWorkspace.value = data
  return true
}

let checking = false
http.interceptors.response.use(response => {
  if (['/v1/auth/login', '/v1/auth/logout'].includes(response.config.url ?? '')) clearWorkspace()
  if (response.config.headers.has('X-Workspace-Id')) scopeFileUrls(response.data, requestedWorkspace)
  return response
}, async (error: unknown) => {
  if (axios.isAxiosError(error) && error.response?.status === 403 && requestedWorkspace !== 'personal') {
    if (error.config?.url === workspacePath) {
      switchWorkspace('personal')
    } else if (!checking) {
      // 服务端拒绝访问后复核成员身份，退出或移除后回个人空间。
      checking = true
      try { await loadWorkspace() }
      catch { /* 保留原请求错误 */ }
      finally { checking = false }
    }
  }
  return Promise.reject(error)
})
