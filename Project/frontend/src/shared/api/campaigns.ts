// 文件职责：营销活动模块的 API 封装，调用后端 /api/v1/campaigns 接口。
// 主要内容：导出 Campaign、CampaignInput 类型与 CampaignStatus 枚举，以及 campaignApi（活动列表查询、详情获取、新增/更新）。
import { http } from './http'
import type { CopyTone } from './generation'
import type { Page } from './catalog'

export type CampaignStatus = 'DRAFT' | 'ACTIVE' | 'COMPLETED' | 'ARCHIVED'

export interface Campaign {
  id: string
  name: string
  productId: string
  productName: string
  productDemo: boolean
  objective: string
  targetAudience: string
  channels: string[]
  theme: string
  copyTone: CopyTone
  requirements: string | null
  status: CampaignStatus
  startAt: string | null
  endAt: string | null
  createdAt: string
  updatedAt: string
}

export interface CampaignInput {
  name: string
  productId: string
  objective: string
  targetAudience: string
  channels: string[]
  theme: string
  copyTone: CopyTone
  requirements: string
  status: CampaignStatus
  startAt: string | null
  endAt: string | null
}

export const campaignApi = {
  async list(params: { keyword?: string; productId?: string; status?: string; page?: number; pageSize?: number } = {}) {
    const response = await http.get<Page<Campaign>>('/v1/campaigns', { params })
    return response.data
  },
  async get(id: string) {
    const response = await http.get<Campaign>(`/v1/campaigns/${encodeURIComponent(id)}`)
    return response.data
  },
  async save(id: string | null, payload: CampaignInput) {
    const response = id
      ? await http.put<Campaign>(`/v1/campaigns/${encodeURIComponent(id)}`, payload)
      : await http.post<Campaign>('/v1/campaigns', payload)
    return response.data
  },
}
