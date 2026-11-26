import { http } from './http'

export type GenerationMode = 'TEXT_ONLY' | 'IMAGE_ONLY' | 'TEXT_AND_IMAGE'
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
}

export interface TaskCreated {
  taskId: string
  status: TaskStatus
  createdAt: string
}

export interface GenerationCandidate {
  id: string
  copyTitle: string
  copyBody: string
  hashtags: string[]
  imageUrl: string | null
}

export interface GenerationTask {
  taskId: string
  status: TaskStatus
  progress: number
  stage: string | null
  result: { candidates: GenerationCandidate[]; qualityChecks: { name: string; passed: boolean; message: string }[] } | null
  error: { errorCode: string; message: string } | null
  createdAt: string
  updatedAt: string
  workflowTrace: WorkflowTrace | null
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
  taskId: string
  productId: string
  productName: string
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
  async listProducts(page = 1, pageSize = 20) {
    const response = await http.get<ProductPage>('/v1/products', { params: { status: 'active', page, pageSize } })
    return response.data
  },
  async createTask(payload: CreateGenerationTask) {
    const response = await http.post<TaskCreated>('/v1/generation-tasks', payload)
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
