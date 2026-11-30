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
