// 文件职责：一键抠图的 Web Worker，在后台用 ONNX 模型（u2netp）执行图片主体分割。
// 主要内容：加载 onnxruntime-web WASM 会话，将图片预处理为模型输入张量，生成 alpha 蒙版合成透明背景 PNG 并通过 postMessage 回传结果。
import { env, InferenceSession, Tensor } from 'onnxruntime-web/wasm'
import wasmUrl from '../../../node_modules/onnxruntime-web/dist/ort-wasm-simd-threaded.wasm?url'
import moduleUrl from '../../../node_modules/onnxruntime-web/dist/ort-wasm-simd-threaded.mjs?url'

env.wasm.numThreads = 1
env.wasm.wasmPaths = {
  wasm: new URL(wasmUrl, self.location.origin).href,
  mjs: new URL(moduleUrl, self.location.origin).href,
}
const size = 320
const plane = size * size
const mean = [0.485, 0.456, 0.406]
const deviation = [0.229, 0.224, 0.225]
let session: InferenceSession | undefined

function modelInput(image: ImageBitmap) {
  const canvas = new OffscreenCanvas(size, size)
  const ctx = canvas.getContext('2d')!
  ctx.drawImage(image, 0, 0, size, size)
  const { data } = ctx.getImageData(0, 0, size, size)
  let peak = 1
  for (let i = 0; i < data.length; i += 4) peak = Math.max(peak, data[i], data[i+1], data[i+2])
  const input = new Float32Array(plane * 3)
  for (let i = 0; i < plane; i++) {
    for (let c = 0; c < 3; c++) input[c * plane + i] = (data[i * 4 + c] / peak - mean[c]) / deviation[c]
  }
  return new Tensor('float32', input, [1, 3, size, size])
}

async function applyMask(image: ImageBitmap, values: Float32Array, tighten: boolean) {
  let min = Infinity, max = -Infinity
  for (const value of values) { min = Math.min(value, min); max = Math.max(value, max) }
  if (!(max > min)) throw new Error('没有检测到清晰的主体，请更换图片。')
  const mask = new OffscreenCanvas(size, size)
  const ctx = mask.getContext('2d')!
  const alpha = ctx.createImageData(size, size)
  for (let i = 0; i < plane; i++) {
    let coverage = (values[i] - min) / (max - min)
    // 锐利: squaring the coverage narrows the soft transition, trading hair detail for a tighter edge.
    if (tighten) coverage *= coverage
    alpha.data[i * 4 + 3] = 255 * coverage
  }
  ctx.putImageData(alpha, 0, 0)
  const output = new OffscreenCanvas(image.width, image.height)
  const draw = output.getContext('2d')!
  draw.drawImage(image, 0, 0)
  draw.globalCompositeOperation = 'destination-in'
  draw.imageSmoothingQuality = 'high'
  draw.drawImage(mask, 0, 0, image.width, image.height)
  return output.convertToBlob({ type: 'image/png' })
}

self.onmessage = async ({ data }: MessageEvent<{ file: File; edge?: 'smooth' | 'sharp' }>) => {
  let image: ImageBitmap | undefined
  try {
    image = await createImageBitmap(data.file)
    if (image.width * image.height > 24_000_000) throw new Error('请使用 2400 万像素以内的图片。')
    if (!session) {
      self.postMessage({ status: '正在加载抠图模型…' })
      session = await InferenceSession.create(import.meta.env.BASE_URL + 'models/u2netp/u2netp.onnx', { executionProviders: ['wasm'] })
    }
    self.postMessage({ status: '正在提取图片主体…' })
    const input = modelInput(image)
    const name = session.outputNames[0]
    try {
      const result = await session.run({ [session.inputNames[0]]: input }, [name])
      try { self.postMessage({ png: await applyMask(image, result[name].data as Float32Array, data.edge === 'sharp') }) }
      finally { result[name].dispose() }
    } finally { input.dispose() }
  } catch (e) {
    const message = e instanceof Error ? e.message : ''
    self.postMessage({ error: ['请使用 2400 万像素以内的图片。','没有检测到清晰的主体，请更换图片。'].includes(message)
      ? message : '抠图失败，请确认图片可读取并重试。' })
  } finally { image?.close() }
}
