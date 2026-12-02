<script setup lang="ts">
// 组件职责：一键抠图工作台，上传商品照片后在浏览器本地（Web Worker 加载模型）识别主体并去除背景，右侧用 ComparePreview 对比原图与效果。
// 主要交互：点击/拖拽上传图片、选择透明背景或纯白底输出、高级设置切换边缘处理方式、抠图完成后下载结果。
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ChevronRight, Image as ImageIcon, Sparkles, Upload } from 'lucide-vue-next'
import ComparePreview from './ComparePreview.vue'

type OutputMode = 'transparent' | 'white'

const file = ref<File>()
const originalUrl = ref('')
const transparentBlob = ref<Blob>()
const transparentUrl = ref('')
const whiteUrl = ref('')
const mode = ref<OutputMode>('transparent')
const edge = ref<'smooth' | 'sharp'>('smooth')
const advancedOpen = ref(false)
const running = ref(false)
const status = ref('')
const error = ref('')
let worker: Worker | undefined

const hasResult = computed(() => !!transparentUrl.value)
const downloadName = computed(() =>
  (file.value?.name.replace(/\.[^.]+$/, '') || '抠图结果') + (mode.value === 'white' ? '-纯白底.png' : '-透明背景.png'))
/** The preview always draws the transparent PNG over the chosen backdrop; the setting only swaps the file to download. */
const downloadUrl = computed(() => mode.value === 'white' ? whiteUrl.value : transparentUrl.value)

function clearResult() {
  if (transparentUrl.value) URL.revokeObjectURL(transparentUrl.value)
  if (whiteUrl.value) URL.revokeObjectURL(whiteUrl.value)
  transparentUrl.value = ''
  whiteUrl.value = ''
  transparentBlob.value = undefined
}

function stopWorker() {
  worker?.terminate()
  worker = undefined
  running.value = false
  status.value = ''
}

function selectFile(next: File) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(next.type) || !next.size || next.size > 10 * 1024 * 1024) {
    error.value = '请选择 10 MB 以内的 JPG、PNG 或 WebP 图片。'
    return
  }
  if (running.value) stopWorker()
  error.value = ''
  clearResult()
  if (originalUrl.value) URL.revokeObjectURL(originalUrl.value)
  file.value = next
  originalUrl.value = URL.createObjectURL(next)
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

function fail(message: string) {
  error.value = message
  stopWorker()
}

/** Flatten the transparent result onto white for the 纯白底 download; the preview just uses a white backdrop. */
async function flattenWhite(blob: Blob): Promise<Blob> {
  const bitmap = await createImageBitmap(blob)
  const canvas = document.createElement('canvas')
  canvas.width = bitmap.width
  canvas.height = bitmap.height
  const context = canvas.getContext('2d')!
  context.fillStyle = '#fff'
  context.fillRect(0, 0, canvas.width, canvas.height)
  context.drawImage(bitmap, 0, 0)
  bitmap.close()
  return new Promise((resolve, reject) =>
    canvas.toBlob(b => b ? resolve(b) : reject(new Error('导出纯白底失败')), 'image/png'))
}

async function ensureWhite() {
  if (!transparentBlob.value || whiteUrl.value) return
  try { whiteUrl.value = URL.createObjectURL(await flattenWhite(transparentBlob.value)) }
  catch { error.value = '生成纯白底图片失败，请重新抠图。' }
}
watch(mode, value => { if (value === 'white') void ensureWhite() })

function extract() {
  if (!file.value || running.value) return
  error.value = ''
  clearResult()
  running.value = true
  status.value = '正在加载抠图模型…'
  try {
    worker ??= new Worker(new URL('./cutout.worker.ts', import.meta.url), { type: 'module' })
    worker.onmessage = ({ data }) => {
      if (data.error) return fail(data.error)
      if (data.status) { status.value = data.status; return }
      transparentBlob.value = data.png
      transparentUrl.value = URL.createObjectURL(data.png)
      status.value = ''
      running.value = false
      if (mode.value === 'white') void ensureWhite()
    }
    worker.onerror = () => fail('抠图引擎加载失败，请刷新页面后重试。')
    worker.postMessage({ file: file.value, edge: edge.value })
  } catch { fail('无法启动抠图引擎，请使用支持 WebAssembly 的现代浏览器。') }
}

onBeforeUnmount(() => {
  stopWorker()
  clearResult()
  if (originalUrl.value) URL.revokeObjectURL(originalUrl.value)
})
</script>
<template>
  <main class="workbench">
    <h1>一键抠图</h1>
    <p class="lead">上传商品照片，在浏览器本地识别主体并抠除背景，输出透明背景 PNG 或纯白底图。</p>
    <div class="columns">
      <section class="panel inputs">
        <h2><span class="step">1</span>上传图片</h2>
        <div class="field-label"><span class="required">*</span>上传待抠图片<small>最多 1 张</small></div>
        <label class="dropzone" @dragover.prevent @drop.prevent="onDrop">
          <template v-if="!originalUrl">
            <Upload :size="22"/>
            <strong>点击上传或拖拽图片到这里</strong>
            <span class="state">未上传</span>
          </template>
          <template v-else>
            <img class="thumb" :src="originalUrl" alt="待抠图片预览">
            <strong>点击或拖拽更换图片</strong>
            <span class="state">{{ file?.name }}</span>
          </template>
          <input type="file" aria-label="上传待抠图片" accept="image/jpeg,image/png,image/webp" @change="onInput">
        </label>
        <p class="desc">自动识别图片主体并去除背景，边缘干净并保留发丝级过渡；抠图全程在浏览器本地完成，图片不会上传到服务器。</p>

        <h2><span class="step">2</span>输出设置</h2>
        <div class="segment" role="radiogroup" aria-label="输出设置">
          <button type="button" role="radio" :aria-checked="mode === 'transparent'" :class="{ on: mode === 'transparent' }" @click="mode = 'transparent'">透明背景 PNG</button>
          <button type="button" role="radio" :aria-checked="mode === 'white'" :class="{ on: mode === 'white' }" @click="mode = 'white'">纯白底</button>
        </div>

        <button type="button" class="advanced" :aria-expanded="advancedOpen" @click="advancedOpen = !advancedOpen">
          <ChevronRight :size="15" class="chevron" :class="{ open: advancedOpen }"/>高级设置
        </button>
        <div v-show="advancedOpen" class="advanced-body">
          <div class="field-label">边缘处理</div>
          <div class="segment" role="radiogroup" aria-label="边缘处理">
            <button type="button" role="radio" :aria-checked="edge === 'smooth'" :class="{ on: edge === 'smooth' }" @click="edge = 'smooth'">平滑</button>
            <button type="button" role="radio" :aria-checked="edge === 'sharp'" :class="{ on: edge === 'sharp' }" @click="edge = 'sharp'">锐利</button>
          </div>
          <small class="hint">锐利会收紧主体边缘、减少浅色光晕，适合边缘发虚的照片；平滑保留发丝级的柔和过渡。</small>
        </div>

        <el-button type="primary" class="start" :disabled="!file || running" :loading="running" @click="extract">
          <Sparkles v-if="!running" :size="15"/>{{ hasResult ? '重新抠图' : '开始抠图' }}
        </el-button>
        <p v-if="error" role="alert">{{ error }}</p>
        <p v-else-if="status" role="status">{{ status }}</p>
      </section>

      <section class="panel preview" aria-live="polite">
        <div class="preview-head">
          <h2>效果图预览</h2>
          <span v-if="running" class="pill">抠图中…</span>
          <span v-else-if="hasResult" class="pill muted">拖动竖线对比原图与效果</span>
        </div>

        <ComparePreview v-if="hasResult" :original="originalUrl" :result="transparentUrl"
                        :backdrop="mode === 'white' ? 'white' : 'checker'"/>

        <div v-else-if="originalUrl" class="solo">
          <img :src="originalUrl" alt="待抠的原图">
          <span class="pill muted">已选择图片，点击「开始抠图」生成效果</span>
        </div>

        <div v-else class="empty">
          <ImageIcon :size="32"/>
          <p>上传图片并点击「开始抠图」，<br>抠图效果会显示在这里，可拖动竖线对比原图与效果。</p>
        </div>

        <div v-if="hasResult" class="result-bar">
          <span class="result-label">抠图结果<small>{{ file?.name }}</small></span>
          <a v-if="downloadUrl" :href="downloadUrl" :download="downloadName" :title="downloadName">下载</a>
          <span v-else class="hint">正在生成纯白底图片…</span>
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
.inputs h2:not(:first-child){margin-top:10px}
.step{display:inline-grid;place-items:center;width:20px;height:20px;border-radius:50%;background:#5044b7;color:#fff;font-size:12px;font-weight:700}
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
.segment{display:grid;grid-template-columns:1fr 1fr;gap:3px;background:#f1f2f5;border-radius:8px;padding:3px}
.segment button{border:0;background:transparent;border-radius:6px;padding:8px;font:inherit;font-size:13px;color:#5c6470;cursor:pointer}
.segment button.on{background:#fff;color:#202338;font-weight:600;box-shadow:0 1px 3px #29305421}
.advanced{justify-self:start;display:flex;align-items:center;gap:5px;border:0;background:none;padding:0;font:inherit;font-size:13px;font-weight:600;color:#3b4352;cursor:pointer}
.advanced .chevron{color:#8a93a3;transition:transform .15s}
.advanced .chevron.open{transform:rotate(90deg)}
.advanced-body{display:grid;gap:8px}
.hint{font-size:12px;line-height:1.6;color:#606a7b}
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
