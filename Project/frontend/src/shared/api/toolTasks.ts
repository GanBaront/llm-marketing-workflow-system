import { generationApi, type GenerationTask, type TaskCreated } from './generation'
import { http } from './http'
import type { RemixGenerateRequest } from './remix'

export async function submitPhoto(tool: 'retouch' | 'watermark' | 'cutout', image: string, mimeType: string, workflowProject?: string, productId?: string) {
  return (await http.post<TaskCreated>(`/v1/tool-tasks/${tool}`, { image, mimeType }, {params:{workflowProject, productId: productId || undefined}})).data
}

export async function submitReplicas(batch: Omit<RemixGenerateRequest, 'reference'> & { references: string[] }, workflowProject?: string, productId?: string) {
  return (await http.post<TaskCreated[]>('/v1/tool-tasks/remix', batch, {params:{workflowProject, productId: productId || undefined}})).data
}

export async function cancelReplicas(ids: string[]) {
  await http.post('/v1/tool-tasks/remix/cancel', ids)
}

export async function waitForTool(id: string, mounted: () => boolean): Promise<GenerationTask | undefined> {
  while (mounted()) {
    const task = await generationApi.getTask(id)
    if (!mounted()) return
    if (task.status !== 'QUEUED' && task.status !== 'PROCESSING') return task
    await new Promise(resolve => setTimeout(resolve, 2000))
  }
}

export function outputUrls(task: GenerationTask) {
  const urls = task.result?.candidates.map(item => item.imageUrl).filter((url): url is string => !!url)
  if (task.status !== 'SUCCEEDED' || !urls?.length) throw new Error(task.error?.message || '生成结果不可用')
  return urls
}
