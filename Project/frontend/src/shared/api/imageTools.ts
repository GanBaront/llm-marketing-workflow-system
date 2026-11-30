import { http } from './http'

export interface EraseResult {
  jpeg: string
  model: string
  width: number
  height: number
}

export const imageToolsApi = {
  /** Instruction-based erase by the image model: it identifies and removes the overlaid marketing elements
   *  itself. The answer is the edited photo as base64 JPEG. Takes one to two minutes. */
  async eraseWatermarks(image: string, mimeType: string) {
    const response = await http.post<EraseResult>('/v1/image-tools/watermark-erase',
      { image, mimeType }, { timeout: 360000 })
    return response.data
  },
}
