<script setup lang="ts">
import { retainWhileGenerating } from '../../shared/runningWorkbench'
import ProductAssetLibrary from "../studio/ProductAssetLibrary.vue"
// 组件职责：一键抠图工作台，上传商品照片后由 AI 生图模型把主体重绘到纯白背景出图——白底成图即"纯白底"输出，
// AI 服务同时把它转换出透明背景 PNG；右侧用 ComparePreview 对比原图与效果。
// 主要交互：点击/拖拽上传图片、选择透明背景或纯白底输出、开始抠图（约 1–2 分钟）、生成后可随时切换输出模式并按所选模式下载。
import { computed, onBeforeUnmount, ref } from 'vue'
import { isAxiosError } from 'axios'
import { Image as ImageIcon, Sparkles } from 'lucide-vue-next'
import { submitPhoto, waitForTool, outputUrls } from '../../shared/api/toolTasks'
import PhotoUpload from './PhotoUpload.vue'
import ProcessingPreview from './ProcessingPreview.vue'
import ComparePreview from './ComparePreview.vue'

type OutputMode = 'transparent' | 'white'

const file = ref<File>()
const libraryProduct = ref('')
const recent = ref<string[]>([])
const originalUrl = ref('')
const transparentUrl = ref('')
const whiteUrl = ref('')
const mode = ref<OutputMode>('transparent')
const running = ref(false)
retainWhileGenerating(running)
const status = ref('')
const error = ref('')
const ratio = ref(0)

const hasResult = computed(() => !!transparentUrl.value)
const canStart = computed(() => !!file.value && !running.value)
/** The preview always shows the chosen output against its natural backdrop; both modes come from one generation. */
const backdrop = computed(() => mode.value === 'white' ? 'white' as const : 'checker' as const)
const downloadUrl = computed(() => mode.value === 'white' ? whiteUrl.value : transparentUrl.value)
const downloadName = computed(() =>
  (file.value?.name.replace(/\.[^.]+$/, '') || '抠图结果')
  + (mode.value === 'white' ? '-纯白底.jpg' : '-透明背景.png'))

function loadRatio() {
  if (!originalUrl.value) return
  const image = new Image()
  image.onload = () => { ratio.value = image.naturalWidth / image.naturalHeight }
  image.src = originalUrl.value
}

function clearResult() {
  transparentUrl.value = ''
  whiteUrl.value = ''
}

function clearFile() {
  clearResult()
  if (originalUrl.value) URL.revokeObjectURL(originalUrl.value)
  originalUrl.value = ''
  file.value = undefined
  ratio.value = 0
  error.value = ''
}

function selectFile(next: File) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(next.type) || !next.size || next.size > 10 * 1024 * 1024) {
    error.value = '请选择 10 MB 以内的 JPG、PNG 或 WebP 图片。'
    return
  }
  clearFile()
  file.value = next
  originalUrl.value = URL.createObjectURL(next)
  loadRatio()
}



function fail(message: string) {
  error.value = message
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

async function extract() {
  if (!file.value || !canStart.value) return
  error.value = ''
  clearResult()
  running.value = true
  status.value = 'AI 生图提取主体中，约需 1–2 分钟，请稍候…'
  try {
    const { image, mimeType } = await downscaled(file.value)
    const queued = await submitPhoto('cutout', image, mimeType, undefined, libraryProduct.value)
    const task = await waitForTool(queued.taskId, () => mounted)
    if (!task) return
    const urls = outputUrls(task)
    if (!libraryProduct.value) recent.value.unshift(...urls)
    const [transparent, white] = urls
    if (!transparent || !white) throw new Error('抠图结果不完整')
    transparentUrl.value = transparent
    whiteUrl.value = white
  } catch (e) {
    fail(isAxiosError(e) && typeof e.response?.data?.message === 'string'
      ? e.response.data.message : 'AI 抠图失败，请稍后重试。')
  } finally {
    status.value = ''
    running.value = false
  }
}

let mounted = true
onBeforeUnmount(() => { mounted = false; clearFile() })
</script>
<template>
  <main class="workbench">
    <h1>一键抠图</h1>
    <p class="lead">上传商品照片，AI 生图模型自动提取主体并重绘出图，输出透明背景 PNG 或纯白底商品图。</p>
    <div class="columns">
      <section class="panel inputs">
        <h2><span class="step">1</span>上传图片</h2>
        <div class="field-label"><span class="required">*</span>上传待抠图片<small>最多 1 张</small></div>
        <PhotoUpload :src="originalUrl" :filename="file?.name" :busy="running"
                    label="上传待抠图片" @select="selectFile" @remove="clearFile" />
        <p class="desc">AI 生图模型会把商品主体重新绘制在纯净的纯白背景上，颜色、形状与包装保持一致；透明背景 PNG 由白底成图自动转换。全程约需 1–2 分钟，生成后可随时切换两种输出对比与下载。</p>

        <h2><span class="step">2</span>输出设置</h2>
        <div class="segment" role="radiogroup" aria-label="输出设置">
          <button type="button" role="radio" :aria-checked="mode === 'transparent'" :class="{ on: mode === 'transparent' }" @click="mode = 'transparent'">透明背景 PNG</button>
          <button type="button" role="radio" :aria-checked="mode === 'white'" :class="{ on: mode === 'white' }" @click="mode = 'white'">纯白底</button>
        </div>

        <el-button type="primary" class="start" :disabled="!canStart" :loading="running" @click="extract">
          <Sparkles v-if="!running" :size="15"/>{{ hasResult ? '重新抠图' : '开始抠图' }}
        </el-button>
        <p v-if="error" role="alert">{{ error }}</p>
        <p v-else-if="status" role="status">{{ status }}</p>
      </section>

      <section class="panel preview" aria-live="polite">
        <div class="preview-head">
          <h2>效果图预览</h2>
          <span v-if="running" class="pill">AI 抠图中…</span>
          <span v-else-if="hasResult" class="pill muted">拖动竖线对比原图与效果</span>
        </div>

        <ProcessingPreview v-if="running && originalUrl" :src="originalUrl" />
        <ComparePreview v-else-if="hasResult && ratio" :original="originalUrl" :result="downloadUrl"
                        :backdrop="backdrop"/>

        <div v-else-if="originalUrl && ratio" class="solo">
          <img :src="originalUrl" alt="待抠的原图">
          <span class="pill muted">已选择图片，点击「开始抠图」生成效果</span>
        </div>

        <div v-else-if="originalUrl" class="solo">
          <img :src="originalUrl" alt="待抠的原图">
        </div>

        <div v-else class="empty">
          <ImageIcon :size="32"/>
          <p>上传图片并点击「开始抠图」，<br>抠图效果会显示在这里，可拖动竖线对比原图与效果。</p>
        </div>

        <div v-if="hasResult" class="result-bar">
          <span class="result-label">抠图结果<small>{{ file?.name }}</small></span>
          <a :href="downloadUrl" :download="downloadName" :title="downloadName">下载</a>
        </div>
      </section>
    </div>
    <ProductAssetLibrary v-model="libraryProduct" :disabled="running" :recent="recent" :revision="transparentUrl" />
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
.inputs h2:not(:first-child){margin-top:10px}
.step{display:inline-grid;place-items:center;width:20px;height:20px;border-radius:50%;background:#5044b7;color:#fff;font-size:12px;font-weight:700}
.field-label{display:flex;align-items:baseline;gap:6px;font-size:13px;font-weight:600;color:#3b4352}
.field-label small{font-weight:400;font-size:12px;color:#8a93a3}
.required{color:#e05252}
.desc{margin:0;font-size:12px;line-height:1.7;color:#606a7b}
.segment{display:grid;grid-template-columns:1fr 1fr;gap:3px;background:#f1f2f5;border-radius:8px;padding:3px}
.segment button{border:0;background:transparent;border-radius:6px;padding:8px;font:inherit;font-size:13px;color:#5c6470;cursor:pointer}
.segment button.on{background:#fff;color:#202338;font-weight:600;box-shadow:0 1px 3px #29305421}
.start{width:100%}
[role=alert]{color:#a03430;margin:0;font-size:13px}
[role=status]{color:#606a7b;margin:0;font-size:13px}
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
