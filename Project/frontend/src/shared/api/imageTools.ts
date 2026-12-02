// 文件职责：图片工具（去水印、产品精修、一键抠图）的 API 封装，调用后端 /api/v1/image-tools 接口。
// 主要内容：导出 EditedPhoto、CutoutPhoto 类型与 imageToolsApi，提供 eraseWatermarks、retouchProduct 两个指令式图像编辑方法和 cutout 白底重绘抠图方法。
import { http } from './http'

export interface EditedPhoto {
  jpeg: string
  model: string
  width: number
  height: number
}

export interface CutoutPhoto {
  /** The transparent PNG the service derived from the white-background answer, as base64. */
  png: string
  /** The white-background photo the image model drew, as base64 JPEG. */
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
  /** Cutout: the model redraws the product on a seamless pure-white background; the service also derives a
   *  transparent PNG from it, so switching 输出设置 never re-runs the model. Takes one to two minutes. */
  async cutout(image: string, mimeType: string) {
    const response = await http.post<CutoutPhoto>('/v1/image-tools/cutout',
      { image, mimeType }, { timeout: 360000 })
    return response.data
  },
}
