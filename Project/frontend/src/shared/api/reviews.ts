// 文件职责：审核管理模块的 API 封装，调用后端 /api/v1/reviews 接口。
// 主要内容：导出 ReviewItem、ReviewPage 类型，及 getReviews（按状态分页查询待审内容）与 decideReview（通过/退回审核）两个函数。
import { http } from './http'

export interface ReviewItem {
  candidateId: string; taskId: string; productName: string; title: string | null
  body: string | null; hashtags: string; status: 'PENDING' | 'APPROVED' | 'REJECTED'
  comment: string | null; createdAt: string; reviewer: string | null; reviewedAt: string | null
}
export interface ReviewPage { items: ReviewItem[]; page: number; pageSize: number; total: number }

export async function getReviews(status = 'PENDING', page = 1, taskId?:string): Promise<ReviewPage> {
  return (await http.get<ReviewPage>('/v1/reviews', { params: { status, page, taskId, pageSize: 20 } })).data
}
export async function decideReview(candidateId: string, status: 'APPROVED' | 'REJECTED', comment: string) {
  await http.put(`/v1/reviews/${candidateId}`, { status, comment })
}
