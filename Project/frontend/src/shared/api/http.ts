// 文件职责：全局 axios 实例封装，作为所有后端 API 请求的统一入口。
// 主要内容：导出 http 实例，配置 API baseURL（默认 /api）、15 秒超时与 JSON 请求头。
import axios from 'axios'

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 15_000,
  headers: { 'Content-Type': 'application/json' },
})

http.interceptors.response.use(
  (response) => response,
  (error: unknown) => Promise.reject(error),
)
