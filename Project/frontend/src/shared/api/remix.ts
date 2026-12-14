// 文件职责：参考样式模块的 API 封装，调用后端 /api/v1/remix 接口。
// 主要内容：导出 RemixMode/RemixKind 等类型与 remixApi（解析商品链接提取参考图 parseLink、按参考图生成商品图 generate），及 asDataUrl 工具函数。
import { http } from './http'

/** 参考样式：解析商品链接取参考图，再把选中的参考图与商家商品图逐张搭配生成新图。 */
export type RemixMode = 'STYLE' | 'FAITHFUL'
export type RemixKind = 'MAIN' | 'DETAIL'
export type RemixCanvas = 'AUTO' | 'SQUARE' | 'PORTRAIT'

export interface ParsedImage {
  kind: RemixKind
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
  /** 使用一张参考图和 1–5 张商品图生成新图，模型生成约需 1–2 分钟。 */
  async generate(payload: RemixGenerateRequest) {
    const response = await http.post<ReplicaPhoto>('/v1/remix/generate', payload, { timeout: 420_000 })
    return response.data
  },
}

export const asDataUrl = (jpeg: string) => `data:image/jpeg;base64,${jpeg}`
