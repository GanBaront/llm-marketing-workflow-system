import { http } from './http'

/** 爆款复刻：解析爆款商品链接取参考图，再把选中的参考图逐张复刻到商家的商品上。 */
export type RemixMode = 'STYLE' | 'FAITHFUL'
export type RemixKind = 'MAIN' | 'DETAIL'
export type RemixCanvas = 'AUTO' | 'SQUARE' | 'PORTRAIT'

export interface ParsedImage {
  jpeg: string
  width: number
  height: number
}

export interface ParsedImages {
  images: ParsedImage[]
}

export interface RemixGenerateRequest {
  reference: string
  products: string[]
  mode: RemixMode
  kind: RemixKind
  canvas: RemixCanvas
  requirements?: string
}

export interface ReplicaPhoto {
  jpeg: string
  model: string
  width: number
  height: number
}

export const remixApi = {
  /** 拉取商品页并提取图片。动态站点会先无头渲染；被登录墙拦下时弹出真实浏览器窗口并等待扫码登录
   *  （约 2 分钟），登录态存入专用档案后自动继续。每张已压缩为 JPEG，最长边 1536。 */
  async parseLink(url: string) {
    const response = await http.post<ParsedImages>('/v1/remix/parse-link', { url }, { timeout: 420_000 })
    return response.data
  },
  /** 一张参考图 + 1–5 张商品图的复刻，模型生成约需 1–2 分钟。 */
  async generate(payload: RemixGenerateRequest) {
    const response = await http.post<ReplicaPhoto>('/v1/remix/generate', payload, { timeout: 420_000 })
    return response.data
  },
}

export const asDataUrl = (jpeg: string) => `data:image/jpeg;base64,${jpeg}`
