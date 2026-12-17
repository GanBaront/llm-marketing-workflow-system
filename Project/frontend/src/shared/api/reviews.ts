import { http } from './http'

export type ReviewKind = 'copy' | 'images'
export type ReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'
export interface ReviewItem {
  candidateId: string
  taskId: string | null
  productName: string | null
  title: string | null
  body: string | null
  hashtags: string | null
  imageUrl?: string | null
  status: ReviewStatus
  published: boolean
  canDecide: boolean
  comment: string | null
  createdAt: string
  reviewer: string | null
  reviewedAt: string | null
}
export interface ReviewPage { items: ReviewItem[]; page: number; pageSize: number; total: number }

const path = (kind: ReviewKind) => kind === 'images' ? '/v1/reviews/images' : '/v1/reviews'

export async function getReviews(kind: ReviewKind, status: ReviewStatus | 'ALL', page: number, taskId?: string) {
  return (await http.get<ReviewPage>(path(kind), { params: { status, page, taskId, pageSize: 20 } })).data
}
export async function decideReview(kind: ReviewKind, id: string, status: 'APPROVED' | 'REJECTED', comment: string) {
  await http.put(path(kind) + '/' + encodeURIComponent(id), { status, comment })
}
export async function registerPublication(kind: ReviewKind, id: string) {
  await http.post(path(kind) + '/' + encodeURIComponent(id) + '/publish')
}
