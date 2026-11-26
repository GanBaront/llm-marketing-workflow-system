import { http } from './http'

export interface ReviewItem {
  candidateId: string; taskId: string; productName: string; title: string | null
  body: string | null; hashtags: string; status: 'PENDING' | 'APPROVED' | 'REJECTED'
  comment: string | null; createdAt: string; reviewer: string | null; reviewedAt: string | null
}
export interface ReviewPage { items: ReviewItem[]; page: number; pageSize: number; total: number }

export async function getReviews(status = 'PENDING', page = 1): Promise<ReviewPage> {
  return (await http.get<ReviewPage>('/v1/reviews', { params: { status, page, pageSize: 20 } })).data
}
export async function decideReview(candidateId: string, status: 'APPROVED' | 'REJECTED', comment: string) {
  await http.put(`/v1/reviews/${candidateId}`, { status, comment })
}
