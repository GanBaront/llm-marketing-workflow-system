// 文件职责：图片工具（去水印、产品精修）的 API 封装，调用后端 /api/v1/image-tools 接口。
// 主要内容：导出 EditedPhoto 类型与 imageToolsApi，提供 eraseWatermarks、retouchProduct 两个指令式图像编辑方法。
import { http } from './http'

export interface EditedPhoto {
  jpeg: string
  model: string
  width: number
  height: number
}

export const imageToolsApi = {
  /** Instruction-based edit by the image model: it identifies the overlays or flaws itself. The answer is the
   *  edited photo as base64 JPEG. Takes one to two minutes. */
  async eraseWatermarks(image: string, mimeType: string) {
    const response = await http.post<EditedPhoto>('/v1/image-tools/watermark-erase',
      { image, mimeType }, { timeout: 360000 })
    return response.data
  },
  async retouchProduct(image: string, mimeType: string) {
    const response = await http.post<EditedPhoto>('/v1/image-tools/product-retouch',
      { image, mimeType }, { timeout: 360000 })
    return response.data
  },
}
