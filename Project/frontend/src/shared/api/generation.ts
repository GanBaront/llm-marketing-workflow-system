// 文件职责：AI 内容生成模块的 API 封装，调用后端生成任务与商品图片分析接口。
// 主要内容：导出 GenerationMode/CopyTone/TaskStatus 等类型及 GenerationTask、WorkflowTrace 等数据结构，generationApi 提供图片分析、任务创建/查询/列表与图片重试。
import { http } from './http'
import type { ImageRole } from '../imageRoles'

export const COPY_REQUIREMENTS_LIMIT = 2000

export type GenerationMode = 'TEXT_ONLY' | 'IMAGE_ONLY' | 'TEXT_AND_IMAGE' | 'REMIX' | 'RETOUCH' | 'WATERMARK' | 'CUTOUT'
export type CopyTone = 'FRESH_NATURAL' | 'PLAYFUL' | 'PROFESSIONAL' | 'WARM'
export type ImageRatio = 'SQUARE_1_1' | 'PORTRAIT_3_4' | 'LANDSCAPE_16_9'
export type TaskStatus = 'QUEUED' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'

export interface ProductSummary {
  id: string
  name: string
  brandName: string
  imageUrl: string | null
  demo?: 'DEMO'
}

export interface ProductPage {
  items: ProductSummary[]
  page: number
  pageSize: number
  total: number
}

export interface CreateGenerationTask {
  productId: string
  campaignId?: string
  mode: GenerationMode
  copyTone: CopyTone
  imageRatio: ImageRatio
  requirements?: string
  referenceAssetId?: string
  imageDescription?: string
  imageShots?: ImageShotRequest[]
}

/** The part of the photo a close-up module zooms into: `box` in thousandths of the photo's width and height as
 *  left, top, right, bottom, and the part's name. The analysis proposes it; the merchant may rename or drop it. */
export interface ImageFocus {
  box: number[]
  subject: string
}

export interface ImageShotRequest {
  role: ImageRole
  title: string
  text?: string
  confirmedFactIds: string[]
  composition?: string
  focus?: ImageFocus | null
}

/** What the vision model proposes after "AI 分析"; the merchant turns it into the final plan. */
export interface ImagePlanShot {
  role: ImageRole
  title: string
  text: string
  factIds: string[]
  composition: string
  focus?: ImageFocus | null
}

export interface ImageAnalysis {
  description: string
  composition: string
  shots: ImagePlanShot[]
  model: string
}

export interface TaskCreated {
  taskId: string
  status: TaskStatus
  createdAt: string
}

export interface GenerationCandidate {
  published: boolean
  id: string
  copyTitle: string
  copyBody: string
  hashtags: string[]
  imageUrl: string | null
  images?: ProductImage[]
}

export interface ProductImage {
  role: ImageRole
  assetId: string
  fileUrl: string
  model: string
  durationMs: number
  width: number
  height: number
}

/** One shot as saved with the task: the backend stores the resolved facts, plans made in this page store their ids. */
export interface ImageBriefShot extends Omit<ImagePlanShot, 'factIds'> {
  factIds?: string[]
  facts?: { id: string | number; name: string; value: string }[]
}

export interface ImageBrief {
  productId: string
  productName: string
  referenceAssetId: string
  referenceUrl: string
  description?: string
  shots?: ImageBriefShot[]
}

export interface GenerationTask {
  editable: boolean
  mode?: GenerationMode
  taskId: string
  status: TaskStatus
  progress: number
  stage: string | null
  result: { candidates: GenerationCandidate[]; qualityChecks: { name: string; passed: boolean; message: string }[] } | null
  error: { errorCode: string; message: string } | null
  createdAt: string
  updatedAt: string
  workflowTrace: WorkflowTrace | null
  imageInput?: ImageBrief
  imageRetryCount?: number
}

export interface WorkflowTrace {
  context: {
    category: 'fresh' | 'digital' | 'general'
    templateVersion: string
    channels: string[]
    selectedFacts: { id: string; name: string; value: string }[]
    knowledgeSources?: { articleId: string; version: number; chunkIndex: number; title: string; category: string; channel?: string; text: string }[]
    omittedFactCount: number
    citedFactIds: string[]
    model: { name: string | null; temperature: number | null; timeoutSeconds: number | null }
    rewriteReasons: string[]
  }
  nodes: { nodeKey: string; status: string; durationMs: number; errorCode: string | null }[]
}

export interface GenerationTaskSummary {
  editable: boolean
  taskId: string
  productId: string | null
  productName: string | null
  productDemo: boolean
  campaignId: string | null
  campaignName: string | null
  mode: GenerationMode
  status: TaskStatus
  progress: number
  stage: string | null
  errorCode: string | null
  createdAt: string
  updatedAt: string
}

export interface GenerationTaskPage {
  items: GenerationTaskSummary[]
  page: number
  pageSize: number
  total: number
}

export const generationApi = {
  async deletionPreview(id: string) {
    return (await http.get<number>(`/v1/generation-tasks/${encodeURIComponent(id)}/deletion-preview`)).data
  },
  async deleteTask(id: string) {
    await http.delete(`/v1/generation-tasks/${encodeURIComponent(id)}`)
  },
  /** Sends the merchant's wording (e.g. "女士拖鞋") and the selected modules; the vision model expands it into an image prompt and one shot per module. */
  async analyzeImage(productId: string, referenceAssetId: string, description: string, roles: ImageRole[]) {
    const response = await http.post<ImageAnalysis>('/v1/product-images/analysis',
      { productId, referenceAssetId, description, roles }, { timeout: 150000 })
    return response.data
  },
  async retryImages(taskId: string) {
    return (await http.post<TaskCreated>(`/v1/generation-tasks/${encodeURIComponent(taskId)}/retry-images`)).data
  },
  async listProducts(page = 1, pageSize = 20) {
    const response = await http.get<ProductPage>('/v1/products', { params: { status: 'active', page, pageSize } })
    return response.data
  },
  async createTask(payload: CreateGenerationTask, workflowProject?: string) {
    const response = await http.post<TaskCreated>('/v1/generation-tasks', payload, {params:{workflowProject}})
    return response.data
  },
  async getTask(taskId: string) {
    const response = await http.get<GenerationTask>(`/v1/generation-tasks/${encodeURIComponent(taskId)}`)
    return response.data
  },
  async listTasks(params: { status?: string; productId?: string; keyword?: string; page?: number; pageSize?: number } = {}) {
    const response = await http.get<GenerationTaskPage>('/v1/generation-tasks', { params })
    return response.data
  },
}
