<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { isAxiosError } from 'axios'
import { Image as ImageIcon, Sparkles, Upload } from 'lucide-vue-next'
import { imageToolsApi, type EditedPhoto } from '../../shared/api/imageTools'
import ComparePreview from './ComparePreview.vue'

/** Shared workbench for the one-shot photo tools (去除水印, 产品精修): upload a local photo, one click sends
 *  it to the image model, which identifies the overlays or flaws itself and answers with the edited photo.
 *  The two tools differ only in copy and in which endpoint their photo goes to. */
type ToolKind = 'watermark' | 'retouch'

const props = defineProps<{ kind: ToolKind }>()

const CONFIGS = {
  watermark: {
    title: '去除水印',
    lead: '上传商品图片，AI 自动识别并擦除画面中的宣传文字、水印、品牌名、LOGO 贴、角标等叠加元素，用周围纹理自然补全。',
    action: '开始擦除',
    redoAction: '重新擦除',
    fileLabel: '上传待擦除图片',
    desc: '点击「开始擦除」后，AI 生图模型会自动找出画面里的宣传标题、说明文字、促销文字、水印（含平铺水印）、品牌名、LOGO 贴、角标并擦除，用周围纹理自然补全；商品主体、包装原有文字和构图保持不变。全程约需 1–2 分钟。',
    soloHint: '点击「开始擦除」，AI 将自动识别并擦除水印与宣传文字',
    resultLabel: '擦除结果',
    downloadSuffix: '-去水印.jpg',
    run: (image: string, mimeType: string) => imageToolsApi.eraseWatermarks(image, mimeType),
  },
  retouch: {
    title: '产品精修',
    lead: '上传商品图片，AI 修复锈迹、污渍、划痕与磨损，提升光照层次、材质质感与细节锐度，商品外观配色完全不变。',
    action: '开始精修',
    redoAction: '重新精修',
    fileLabel: '上传待精修商品图',
    desc: '点击「开始精修」后，AI 生图模型会提升光照层次与通透感，修复斑驳锈迹、污渍、划痕与磨损，强化材质质感与细节锐度，让商品呈现干净崭新的货架状态；商品外观造型、整体配色与构图保持不变。全程约需 1–2 分钟。',
    soloHint: '点击「开始精修」，AI 将修复瑕疵并呈现干净质感',
    resultLabel: '精修结果',
    downloadSuffix: '-精修.jpg',
    run: (image: string, mimeType: string) => imageToolsApi.retouchProduct(image, mimeType),
  },
} as const

const config = computed(() => CONFIGS[props.kind])

const file = ref<File>()
const originalUrl = ref('')
const resultUrl = ref('')
const erasing = ref(false)
const eraseStatus = ref('')
const error = ref('')
const ratio = ref(0)

const canErase = computed(() => !!file.value && !erasing.value)

function loadRatio() {
  if (!originalUrl.value) return
  const image = new Image()
  image.onload = () => { ratio.value = image.naturalWidth / image.naturalHeight }
  image.src = originalUrl.value
}

function clearResult() {
  if (resultUrl.value) URL.revokeObjectURL(resultUrl.value)
  resultUrl.value = ''
}

function selectFile(next: File) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(next.type) || !next.size || next.size > 10 * 1024 * 1024) {
    error.value = '请选择 10 MB 以内的 JPG、PNG 或 WebP 图片。'
    return
  }
  error.value = ''
  clearResult()
  if (originalUrl.value) URL.revokeObjectURL(originalUrl.value)
  file.value = next
  originalUrl.value = URL.createObjectURL(next)
  ratio.value = 0
  loadRatio()
}

function onInput(event: Event) {
  const input = event.target as HTMLInputElement
  const next = input.files?.[0]
  input.value = ''
  if (next) selectFile(next)
}

function onDrop(event: DragEvent) {
  const next = event.dataTransfer?.files[0]
  if (next) selectFile(next)
}

/** A 2048-pixel JPEG is plenty for the image model and keeps the JSON payload small. */
async function downscaled(source: File): Promise<{ image: string; mimeType: string }> {
  const bitmap = await createImageBitmap(source)
  const scale = Math.min(1, 2048 / Math.max(bitmap.width, bitmap.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(bitmap.width * scale))
  canvas.height = Math.max(1, Math.round(bitmap.height * scale))
  const context = canvas.getContext('2d')!
  context.fillStyle = '#fff'
  context.fillRect(0, 0, canvas.width, canvas.height)
  context.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  bitmap.close()
  const url = canvas.toDataURL('image/jpeg', 0.92)
  return { image: url.slice(url.indexOf(',') + 1), mimeType: 'image/jpeg' }
}

async function erase() {
  if (!file.value || !canErase.value) return
  error.value = ''
  clearResult()
  erasing.value = true
  eraseStatus.value = 'AI 生图处理中，约需 1–2 分钟，请稍候…'
  try {
    const { image, mimeType } = await downscaled(file.value)
    const result: EditedPhoto = await config.value.run(image, mimeType)
    const blob = await (await fetch(`data:image/jpeg;base64,${result.jpeg}`)).blob()
    resultUrl.value = URL.createObjectURL(blob)
  } catch (e) {
    fail(isAxiosError(e) && typeof e.response?.data?.message === 'string'
      ? e.response.data.message : 'AI 处理失败，请稍后重试。')
  } finally {
    eraseStatus.value = ''
    erasing.value = false
  }
}

function fail(message: string) {
  error.value = message
}

const downloadName = computed(() =>
  (file.value?.name.replace(/\.[^.]+$/, '') || '处理结果') + config.value.downloadSuffix)

onBeforeUnmount(() => {
  clearResult()
  if (originalUrl.value) URL.revokeObjectURL(originalUrl.value)
})
</script>
<template>
  <main class="workbench">
    <h1>{{ config.title }}</h1>
    <p class="lead">{{ config.lead }}</p>
    <div class="columns">
      <section class="panel inputs">
        <h2><span class="step">1</span>上传图片</h2>
        <div class="field-label"><span class="required">*</span>{{ config.fileLabel }}<small>最多 1 张</small></div>
        <label class="dropzone" @dragover.prevent @drop.prevent="onDrop">
          <template v-if="!originalUrl">
            <Upload :size="22"/>
            <strong>点击上传或拖拽图片到这里</strong>
            <span class="state">未上传</span>
          </template>
          <template v-else>
            <img class="thumb" :src="originalUrl" alt="待处理图片预览">
            <strong>点击或拖拽更换图片</strong>
            <span class="state">{{ file?.name }}</span>
          </template>
          <input type="file" aria-label="上传待处理图片" accept="image/jpeg,image/png,image/webp" @change="onInput">
        </label>
        <p class="desc">{{ config.desc }}</p>

        <el-button type="primary" class="start" :disabled="!canErase" :loading="erasing" @click="erase">
          <Sparkles v-if="!erasing" :size="15"/>{{ resultUrl ? config.redoAction : config.action }}
        </el-button>
        <p v-if="error" role="alert">{{ error }}</p>
        <p v-else-if="eraseStatus" role="status">{{ eraseStatus }}</p>
      </section>

      <section class="panel preview" aria-live="polite">
        <div class="preview-head">
          <h2>效果图预览</h2>
          <span v-if="erasing" class="pill">AI 处理中…</span>
          <span v-else-if="resultUrl" class="pill muted">拖动竖线对比原图与效果</span>
        </div>

        <ComparePreview v-if="resultUrl && ratio" :original="originalUrl" :result="resultUrl"/>

        <div v-else-if="originalUrl && ratio" class="solo">
          <img :src="originalUrl" alt="待处理的原图">
          <span class="pill muted">{{ config.soloHint }}</span>
        </div>

        <div v-else-if="originalUrl" class="solo">
          <img :src="originalUrl" alt="待处理的原图">
        </div>

        <div v-else class="empty">
          <ImageIcon :size="32"/>
          <p>上传图片并点击开始按钮，<br>处理后的图片会显示在这里，可拖动竖线对比原图与效果。</p>
        </div>

        <div v-if="resultUrl" class="result-bar">
          <span class="result-label">{{ config.resultLabel }}<small>{{ file?.name }}</small></span>
          <a :href="resultUrl" :download="downloadName" :title="downloadName">下载</a>
        </div>
      </section>
    </div>
  </main>
</template>
<style scoped>
.workbench{max-width:1280px;margin:auto}
h1{font-size:26px;margin:0 0 6px}
.lead{color:#606a7b;line-height:1.65;margin:0 0 20px}
.columns{display:grid;grid-template-columns:minmax(300px,380px) minmax(0,1fr);gap:20px;align-items:start}
.panel{background:#fff;border:1px solid #dfe3ea;border-radius:12px;padding:22px;min-width:0}
h2{margin:0;font-size:17px;display:flex;align-items:center;gap:8px}
.inputs{display:grid;gap:10px;align-content:start}
.field-label{display:flex;align-items:baseline;gap:6px;font-size:13px;font-weight:600;color:#3b4352}
.field-label small{font-weight:400;font-size:12px;color:#8a93a3}
.required{color:#e05252}
.dropzone{position:relative;display:grid;justify-items:center;gap:5px;padding:16px 12px;border:1px dashed #a8a1de;background:#f8f7ff;border-radius:9px;cursor:pointer;text-align:center;overflow:hidden}
.dropzone:focus-within{outline:2px solid #6251e9}
.dropzone>svg{color:#6658d8}
.dropzone strong{font-size:13px;color:#2c3440}
.dropzone .state{font-size:12px;color:#657086;overflow-wrap:anywhere;max-width:100%}
.dropzone input{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer}
.thumb{max-width:100%;max-height:118px;border-radius:6px;background:repeating-conic-gradient(#eeeef3 0 25%,#fff 0 50%) 0/14px 14px}
.desc{margin:0;font-size:12px;line-height:1.7;color:#606a7b}
.start{width:100%}
[role=alert]{color:#a03430;margin:0;font-size:13px;line-height:1.6}
[role=status]{color:#606a7b;margin:0;font-size:13px;line-height:1.6}
.preview{display:grid;gap:14px;align-content:start}
.preview-head{display:flex;align-items:center;justify-content:space-between;gap:12px}
.pill{font-size:12px;padding:3px 10px;border-radius:999px;background:#eeebfb;color:#5044b7;font-weight:600;white-space:nowrap}
.pill.muted{background:#f1f2f5;color:#5c6470;font-weight:500}
.solo{display:grid;justify-items:center;gap:12px}
.solo img{max-width:100%;max-height:560px;border-radius:10px;box-shadow:0 1px 4px #29305414}
.empty{display:grid;justify-items:center;align-content:center;min-height:380px;background:#f7f8fb;border:1px dashed #d5dbe5;border-radius:10px;text-align:center;color:#8a93a3}
.empty p{margin:12px 0 0;font-size:13px;line-height:1.7}
.result-bar{display:flex;align-items:center;justify-content:space-between;gap:12px;border-top:1px solid #eef0f4;padding-top:12px}
.result-label{display:flex;align-items:baseline;gap:8px;min-width:0;font-size:13px;font-weight:600;color:#3b4352}
.result-label small{font-weight:400;font-size:12px;color:#8a93a3;overflow-wrap:anywhere}
.result-bar a{flex:none;color:#5044b7;font-size:13px;font-weight:600;text-decoration:none}
.result-bar a:hover{text-decoration:underline}
@media(max-width:850px){.columns{grid-template-columns:1fr}}
</style>
