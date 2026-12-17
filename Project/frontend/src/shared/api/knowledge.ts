// 文件职责：类别知识库模块的 API 封装，调用后端 /api/v1/knowledge 接口。
// 主要内容：导出 Category/Status/Article/Version 等类型与 knowledgeApi（文章列表、详情、创建、编辑、修订及审核动作），另附 errorMessage 与 displayTime 工具函数。
import { isAxiosError } from 'axios'
import { http } from './http'

export const categoryNames = { fresh: '生鲜', digital: '数码', general: '通用' } as const
export function categoryOptions(categories: string[] = []) {
  return [...new Set([...Object.keys(categoryNames), ...categories])]
}
export function categoryLabel(value: string) {
  return Object.hasOwn(categoryNames, value) ? categoryNames[value as Category] : value
}
export const statusNames = {
  DRAFT: '草稿', PENDING: '待审核', APPROVED: '待发布', REJECTED: '已退回', PUBLISHED: '已发布', RETIRED: '已停用',
} as const
export type Category = keyof typeof categoryNames
export type Status = keyof typeof statusNames
export type Action = 'SUBMIT' | 'APPROVE' | 'REJECT' | 'PUBLISH' | 'RETIRE'
export interface Draft { title: string; channel: string | null; body: string }
export interface Viewer { userId: string; canReview: boolean; canPublish: boolean }
export interface Article {
  id: string; title: string; category: string; status: Status; demo: boolean
  latestVersion: number; publishedVersion?: number; updatedAt: string
}
export interface Version extends Omit<Draft, 'channel'> {
  channel?: string | null
  version: number; revision: number; status: Status; authorId: string; author: string; contributed: boolean
  reviewer?: string; reviewNote?: string; publisher?: string; retiredBy?: string
  submittedAt?: string; reviewedAt?: string; publishedAt?: string; retiredAt?: string; updatedAt: string
}
export interface Detail { article: Article; versions: Version[]; viewer: Viewer }
interface Page { categories: string[]; items: Article[]; total: number; viewer: Viewer }
const base = '/v1/knowledge'
const path = (id: string) => base + '/' + encodeURIComponent(id)
export const knowledgeApi = {
  async list(params: { keyword?: string; category?: string; status?: Status; page: number; pageSize: number }) {
    return (await http.get<Page>(base, { params })).data
  },
  async get(id: string) { return (await http.get<Detail>(path(id))).data },
  async create(requestId: string, category: string, draft: Draft) {
    return (await http.post<Detail>(base, { requestId, category, draft })).data
  },
  async edit(id: string, version: Version, draft: Draft) {
    return (await http.put<Detail>(path(id) + '/versions/' + version.version, { revision: version.revision, draft })).data
  },
  async revise(article: Article) {
    return (await http.post<Detail>(path(article.id) + '/versions', { expectedVersion: article.latestVersion })).data
  },
  async act(id: string, version: Version, action: Action, comment?: string) {
    return (await http.post<Detail>(path(id) + '/versions/' + version.version + '/actions',
      { action, revision: version.revision, comment })).data
  },
}

export function errorMessage(error: unknown) {
  return isAxiosError(error) && typeof error.response?.data?.message === 'string'
    ? error.response.data.message : '请求失败，请检查连接后重试'
}

export function displayTime(value?: string) { return value?.slice(0, 19).replace('T', ' ') ?? '—' }
