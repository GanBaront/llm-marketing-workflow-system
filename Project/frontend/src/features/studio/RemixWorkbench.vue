<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElImageViewer, ElMessage } from 'element-plus'
import { isAxiosError } from 'axios'
import {
  Ban, ChevronDown, Download, Image as ImageIcon, Link2, Plus, RefreshCw, Sparkles, Upload, X,
} from 'lucide-vue-next'
import { remixApi, asDataUrl, type ParsedImage, type RemixCanvas, type RemixKind, type RemixMode } from '../../shared/api/remix'

/** 爆款复刻工作台：第一步拿到参考图（导入链接解析或直接上传）并选择复刻类型，
 *  第二步上传自己的商品图，第三步设置复刻程度与要求，右侧逐张预览复刻结果并沉淀到资产库。 */

interface Photo {
  jpeg: string
  width: number
  height: number
}

interface ReplicaItem {
  id: string
  jpeg: string
  width: number
  height: number
  model: string
  createdAt: number
  sourcePreview: string
  failed?: string
}

const MAX_MAIN_REFERENCES = 5
const MAX_DETAIL_REFERENCES = 12
const MAX_PRODUCT_IMAGES = 5

const sourceTab = ref<'upload' | 'link'>('link')
const link = ref('')
const linkValid = computed(() => {
  try { return ['http:', 'https:'].includes(new URL(link.value).protocol) } catch { return false }
})
const parsing = ref(false)
const parseError = ref('')
const allParsedImages = ref<ParsedImage[]>([])
const selectedParsed = ref<number[]>([])
const uploadedReference = ref<Photo | null>(null)
const kind = ref<RemixKind>('MAIN')

const parsedImages = computed(() => allParsedImages.value.filter(image => image.kind === kind.value))
const products = ref<Photo[]>([])
const mode = ref<RemixMode>('STYLE')
const requirements = ref('')
const canvas = ref<RemixCanvas>('AUTO')
const advancedOpen = ref(false)

const running = ref(false)
const runTotal = ref(0)
const runDone = ref(0)
const runItems = ref<ReplicaItem[]>([])
const activeId = ref('')
const library = ref<ReplicaItem[]>([])
let cancelRequested = false
let seq = 0

const maxReferences = computed(() => (kind.value === 'MAIN' ? MAX_MAIN_REFERENCES : MAX_DETAIL_REFERENCES))
const references = computed<Photo[]>(() => {
  if (sourceTab.value === 'upload') return uploadedReference.value ? [uploadedReference.value] : []
  return selectedParsed.value
    .filter(index => index < parsedImages.value.length)
    .map(index => parsedImages.value[index])
})
const canStart = computed(() => !running.value && references.value.length > 0 && products.value.length > 0)
const activeItem = computed(() => runItems.value.find(item => item.id === activeId.value)
  ?? library.value.find(item => item.id === activeId.value) ?? null)
const runningStatus = computed(() => cancelRequested
  ? '正在等待当前一张完成，之后停止…'
  : `正在复刻第 ${Math.min(runDone.value + 1, runTotal.value)} 张，共 ${runTotal.value} 张…`)
const progressPercent = computed(() => (runTotal.value === 0 ? 0 : Math.round((runDone.value / runTotal.value) * 100)))

/** 参考图上传与解析结果的选择共用一套数量规则；主图最多 5 张，详情页最多 12 张。 */
watch(kind, () => {
  selectedParsed.value = []
})

async function downscaled(file: File, side = 1600): Promise<Photo> {
  const bitmap = await createImageBitmap(file)
  const scale = Math.min(1, side / Math.max(bitmap.width, bitmap.height))
  const canvasEl = document.createElement('canvas')
  canvasEl.width = Math.max(1, Math.round(bitmap.width * scale))
  canvasEl.height = Math.max(1, Math.round(bitmap.height * scale))
  const context = canvasEl.getContext('2d')!
  context.fillStyle = '#fff'
  context.fillRect(0, 0, canvasEl.width, canvasEl.height)
  context.drawImage(bitmap, 0, 0, canvasEl.width, canvasEl.height)
  bitmap.close()
  const url = canvasEl.toDataURL('image/jpeg', 0.9)
  return { jpeg: url.slice(url.indexOf(',') + 1), width: canvasEl.width, height: canvasEl.height }
}

function errorMessage(error: unknown, fallback: string): string {
  return isAxiosError(error) && typeof error.response?.data?.message === 'string'
    ? error.response.data.message : fallback
}

async function acceptUpload(files: FileList | File[], target: 'reference' | 'products') {
  const list = Array.from(files).filter(file => ['image/jpeg', 'image/png', 'image/webp'].includes(file.type))
  if (!list.length) {
    ElMessage.error('请选择 JPG、PNG 或 WebP 图片')
    return
  }
  const room = target === 'reference' ? 1 : MAX_PRODUCT_IMAGES - products.value.length
  const batch = list.slice(0, room)
  if (list.length > room) ElMessage.info(target === 'reference' ? '参考图只需上传 1 张' : `商品图最多 ${MAX_PRODUCT_IMAGES} 张`)
  try {
    const photos = await Promise.all(batch.map(file => downscaled(file)))
    if (target === 'reference') uploadedReference.value = photos[0] ?? null
    else products.value.push(...photos)
  } catch {
    ElMessage.error('图片读取失败，请重新选择')
  }
}

function onReferenceInput(event: Event) {
  const input = event.target as HTMLInputElement
  // 先快照文件再清空 input：清空 value 会连带清空 FileList，之后就读不到选中的图片了。
  const files = input.files ? Array.from(input.files) : []
  input.value = ''
  if (files.length) void acceptUpload(files, 'reference')
}

function onReferenceDrop(event: DragEvent) {
  if (running.value || !event.dataTransfer?.files.length) return
  void acceptUpload(event.dataTransfer.files, 'reference')
}

function onProductInput(event: Event) {
  const input = event.target as HTMLInputElement
  const files = input.files ? Array.from(input.files) : []
  input.value = ''
  if (files.length) void acceptUpload(files, 'products')
}

function onProductDrop(event: DragEvent) {
  if (running.value || !event.dataTransfer?.files.length) return
  void acceptUpload(event.dataTransfer.files, 'products')
}

function removeProduct(index: number) {
  products.value.splice(index, 1)
}

async function parseLink() {
  if (!linkValid.value || parsing.value) return
  parsing.value = true
  parseError.value = ''
  allParsedImages.value = []
  selectedParsed.value = []
  try {
    const result = await remixApi.parseLink(link.value)
    allParsedImages.value = result.images
    if (result.images.length) ElMessage.success(`解析出 ${result.images.length} 张商品图片，点击图片选择参考`)
  } catch (error) {
    parseError.value = errorMessage(error, '链接解析失败，请确认链接有效或改用上传参考图。')
  } finally {
    parsing.value = false
  }
}

const previewUrl = ref('')
let selectionBeforeClick: number[] = []

function removeParsed(index: number) {
  const removed = parsedImages.value[index]
  allParsedImages.value = allParsedImages.value.filter(image => image !== removed)
  selectedParsed.value = selectedParsed.value.filter(i => i !== index).map(i => i > index ? i - 1 : i)
}

function clickParsed(event: MouseEvent, index: number) {
  if (event.detail > 1) return
  selectionBeforeClick = [...selectedParsed.value]
  toggleParsed(index)
}

function previewParsed(image: Photo) {
  selectedParsed.value = selectionBeforeClick
  previewUrl.value = asDataUrl(image.jpeg)
}

function toggleParsed(index: number) {
  if (running.value) return
  const position = selectedParsed.value.indexOf(index)
  if (position >= 0) {
    selectedParsed.value.splice(position, 1)
    return
  }
  if (selectedParsed.value.length >= maxReferences.value) {
    ElMessage.info(`复刻${kind.value === 'MAIN' ? '主图' : '详情页'}最多选择 ${maxReferences.value} 张参考图`)
    return
  }
  selectedParsed.value.push(index)
}

function selectAllParsed() {
  if (running.value) return
  selectedParsed.value = parsedImages.value
    .slice(0, maxReferences.value)
    .map((_, index) => index)
}

function clearSelection() {
  if (running.value) return
  selectedParsed.value = []
}

function switchSourceTab(tab: 'upload' | 'link') {
  if (running.value || sourceTab.value === tab) return
  sourceTab.value = tab
}

function cancelRun() {
  cancelRequested = true
}

async function startRemix() {
  if (!canStart.value) return
  const targets = [...references.value]
  const productJpegs = products.value.map(photo => photo.jpeg)
  cancelRequested = false
  running.value = true
  runTotal.value = targets.length
  runDone.value = 0
  runItems.value = []
  activeId.value = ''
  for (const target of targets) {
    if (cancelRequested) break
    const stamp = ++seq
    try {
      const replica = await remixApi.generate({
        reference: target.jpeg,
        products: productJpegs,
        mode: mode.value,
        kind: kind.value,
        canvas: canvas.value,
        requirements: requirements.value.trim() || undefined,
      })
      const item: ReplicaItem = {
        id: `remix-${stamp}`,
        jpeg: replica.jpeg,
        width: replica.width,
        height: replica.height,
        model: replica.model,
        createdAt: Date.now(),
        sourcePreview: asDataUrl(target.jpeg),
      }
      runItems.value.push(item)
      library.value.unshift(item)
      activeId.value = item.id
    } catch (error) {
      runItems.value.push({
        id: `remix-${stamp}`,
        jpeg: '',
        width: 0,
        height: 0,
        model: '',
        createdAt: Date.now(),
        sourcePreview: asDataUrl(target.jpeg),
        failed: errorMessage(error, '这张参考图复刻失败，其余将继续。'),
      })
    }
    runDone.value += 1
  }
  running.value = false
  const failed = runItems.value.filter(item => item.failed).length
  if (cancelRequested) ElMessage.info('已停止复刻，已生成的结果保留在资产库')
  else if (failed === 0) ElMessage.success(`已复刻 ${runItems.value.length} 张图片，可在任务中心和素材管理查看`)
  else if (failed < runItems.value.length) ElMessage.warning(`完成 ${runItems.value.length - failed} 张，${failed} 张失败`)
}

function downloadName(item: ReplicaItem) {
  const order = library.value.length - library.value.indexOf(item)
  return `爆款复刻-${order}.jpg`
}

function dayLabel(timestamp: number) {
  const date = new Date(timestamp)
  const now = new Date()
  if (date.toDateString() === now.toDateString()) return '今天'
  return `${date.getMonth() + 1}月${date.getDate()}日 周${'日一二三四五六'[date.getDay()]}`
}

const libraryGroups = computed(() => {
  const groups: { label: string; items: ReplicaItem[] }[] = []
  for (const item of library.value) {
    const label = dayLabel(item.createdAt)
    const group = groups.find(candidate => candidate.label === label)
    if (group) group.items.push(item)
    else groups.push({ label, items: [item] })
  }
  return groups
})

onBeforeUnmount(() => { cancelRequested = true })
</script>

<template>
  <main class="remix-page">
    <div class="columns">
      <section class="config panel" :class="{ locked: running }">
        <div class="step">
          <div class="step-head"><i>1</i><h2>复刻参考图</h2></div>
          <div class="tab-row" role="tablist" aria-label="参考图来源">
            <button type="button" role="tab" :aria-selected="sourceTab === 'upload'" :class="{ active: sourceTab === 'upload' }" @click="switchSourceTab('upload')">
              <Upload :size="14" />上传参考图
            </button>
            <button type="button" role="tab" :aria-selected="sourceTab === 'link'" :class="{ active: sourceTab === 'link' }" @click="switchSourceTab('link')">
              <Link2 :size="14" />导入链接
            </button>
          </div>

          <div v-if="sourceTab === 'link'" class="source-area">
            <div class="link-row">
              <input
                v-model.trim="link"
                type="url"
                aria-label="商品链接"
                placeholder="粘贴爆款商品链接，如 https://detail.tmall.com/item.htm?id=…"
                :disabled="running"
                @keyup.enter="parseLink"
              >
              <button class="parse-button" type="button" :disabled="!linkValid || parsing || running" @click="parseLink">
                <RefreshCw v-if="parsing" :size="14" class="spin" />{{ parsing ? '解析中…' : '开始解析' }}
              </button>
            </div>
            <p v-if="parsing" class="status" role="status">正在以桌面模式读取商品图片… 如出现桌面验证窗口，请按平台提示完成验证。</p>
            <p v-else-if="parseError" class="error" role="alert">{{ parseError }}</p>
            <p v-else-if="allParsedImages.length && !parsedImages.length" class="status muted">
              未识别到{{ kind === 'MAIN' ? '顶部图集的主图' : '图文详情区的图片' }}，可切换复刻类型查看。
            </p>
            <p v-else-if="!parsedImages.length" class="status muted">解析后点击图片选择参考，选几张就复刻几张。</p>
            <template v-if="parsedImages.length">
              <div class="select-bar">
                <span>已选 <strong>{{ selectedParsed.length }}</strong> 张 · 最多 {{ maxReferences }} 张</span>
                <div class="select-actions">
                  <button type="button" :disabled="running" @click="selectAllParsed">全选</button>
                  <button type="button" :disabled="running || !selectedParsed.length" @click="clearSelection">清空</button>
                </div>
              </div>
              <div class="parsed-grid">
                <div v-for="(image, index) in parsedImages" :key="index" class="reference-card">
                  <button type="button" class="parsed-thumb" :class="{ selected: selectedParsed.includes(index) }"
                    :aria-label="`选择第 ${index + 1} 张参考图`" :aria-pressed="selectedParsed.includes(index)"
                    title="单击选择，双击预览" @click="clickParsed($event, index)" @dblclick="previewParsed(image)">
                    <img :src="asDataUrl(image.jpeg)" alt="参考图候选">
                    <span v-if="selectedParsed.includes(index)" class="pick-order">{{ selectedParsed.indexOf(index) + 1 }}</span>
                  </button>
                  <button class="remove" type="button" :disabled="running" :aria-label="`移除第 ${index + 1} 张参考图`" @click="removeParsed(index)"><X :size="13" /></button>
                </div>
              </div>
            </template>
          </div>

          <div v-else class="source-area">
            <div class="dropzone" @dragover.prevent @drop.prevent="onReferenceDrop">
              <div v-if="uploadedReference" class="reference-card">
                <img class="thumb" :src="asDataUrl(uploadedReference.jpeg)" alt="已上传的参考图" title="双击预览"
                  @dblclick="previewUrl = asDataUrl(uploadedReference.jpeg)">
                <button type="button" class="remove" :disabled="running" aria-label="移除上传的参考图" @click="uploadedReference = null"><X :size="13" /></button>
              </div>
              <label class="upload-action">
                <Upload v-if="!uploadedReference" :size="20" />
                <strong>{{ uploadedReference ? '更换参考图' : '点击上传或拖拽参考图' }}</strong>
                <span v-if="!uploadedReference" class="state">支持 JPG、PNG、WebP</span>
                <input type="file" :disabled="running" aria-label="上传参考图" accept="image/jpeg,image/png,image/webp" @change="onReferenceInput">
              </label>
            </div>
          </div>

          <div class="field">
            <span class="field-label">复刻类型</span>
            <div class="kind-row">
              <button type="button" :disabled="running" :class="{ active: kind === 'MAIN' }" :aria-pressed="kind === 'MAIN'" @click="kind = 'MAIN'">复刻主图</button>
              <button type="button" :disabled="running" :class="{ active: kind === 'DETAIL' }" :aria-pressed="kind === 'DETAIL'" @click="kind = 'DETAIL'">复刻详情页</button>
            </div>
            <small class="hint">参考图{{ sourceTab === 'link' ? '解析后由下往上选择，选几张就复刻几张；' : '' }}{{ kind === 'MAIN' ? `主图最多 ${MAX_MAIN_REFERENCES} 张` : `详情页可多选，最多 ${MAX_DETAIL_REFERENCES} 张` }}。</small>
          </div>
        </div>

        <div class="step">
          <div class="step-head"><i>2</i><h2>我的商品图</h2><small>上传我的商品图 · 最多 {{ MAX_PRODUCT_IMAGES }} 张</small></div>
          <div class="product-grid" @dragover.prevent @drop.prevent="onProductDrop">
            <div v-for="(photo, index) in products" :key="index" class="product-thumb">
              <img :src="asDataUrl(photo.jpeg)" alt="我的商品图" title="双击预览" @dblclick="previewUrl = asDataUrl(photo.jpeg)">
              <button class="remove" type="button" aria-label="移除这张商品图" :disabled="running" @click="removeProduct(index)"><X :size="13" /></button>
            </div>
            <label v-if="products.length < MAX_PRODUCT_IMAGES" class="product-add" aria-label="添加商品图">
              <Plus :size="20" />
              <input type="file" multiple accept="image/jpeg,image/png,image/webp" @change="onProductInput">
            </label>
          </div>
          <small class="hint">商品外观、配色和包装会与这些实拍图保持一致。</small>
        </div>

        <div class="step">
          <div class="step-head"><i>3</i><h2>复刻设置</h2></div>
          <span class="field-label">复刻程度</span>
          <div class="mode-row">
            <button type="button" :class="{ active: mode === 'STYLE' }" :aria-pressed="mode === 'STYLE'" @click="mode = 'STYLE'">
              <strong>参考风格</strong>
              <span>参考整体风格与结构，根据我的商品类型、风格、配色自动匹配适合的色系、背景和道具。</span>
            </button>
            <button type="button" :class="{ active: mode === 'FAITHFUL' }" :aria-pressed="mode === 'FAITHFUL'" @click="mode = 'FAITHFUL'">
              <strong>高度复刻</strong>
              <span>参照参考图的视觉结构转换为我的商品与匹配文案，元素位置、光影构图、细节尽量贴近参照。</span>
            </button>
          </div>
          <div class="field">
            <div class="label-row"><span class="field-label">统一复刻要求</span><small class="optional">选填</small></div>
            <el-input
              v-model="requirements"
              type="textarea"
              :rows="3"
              :maxlength="300"
              show-word-limit
              resize="none"
              :disabled="running"
              placeholder="如：保留参考图的文字结构但替换为我的卖点 / 不要出现人物 / 配色改为品牌蓝…"
            />
          </div>
          <div class="advanced">
            <button type="button" class="advanced-toggle" :aria-expanded="advancedOpen" @click="advancedOpen = !advancedOpen">
              <ChevronDown :size="15" class="chevron" :class="{ expanded: advancedOpen }" />高级设置
            </button>
            <div v-show="advancedOpen" class="advanced-body">
              <span class="field-label">输出画幅</span>
              <div class="kind-row">
                <button type="button" :class="{ active: canvas === 'AUTO' }" @click="canvas = 'AUTO'">跟随参考图</button>
                <button type="button" :class="{ active: canvas === 'SQUARE' }" @click="canvas = 'SQUARE'">1:1 主图</button>
                <button type="button" :class="{ active: canvas === 'PORTRAIT' }" @click="canvas = 'PORTRAIT'">3:4 竖版</button>
              </div>
            </div>
          </div>
        </div>

        <div class="launch">
          <button class="remix-button" type="button" :disabled="!canStart" @click="startRemix">
            <el-icon v-if="running" class="is-loading"><RefreshCw :size="16" /></el-icon>
            <Sparkles v-else :size="16" />
            {{ running ? `复刻中 ${runDone}/${runTotal}…` : '一键复刻爆款图' }}
          </button>
          <button v-if="running" class="cancel-button" type="button" @click="cancelRun"><Ban :size="14" />取消</button>
          <p v-if="running" class="status" role="status">{{ runningStatus }}</p>
          <p v-else-if="!references.length" class="status muted">先完成第 1 步拿到参考图，再上传商品图即可开始。</p>
        </div>
      </section>

      <div class="results">
        <section class="panel preview-panel" aria-live="polite">
          <h2>效果图预览</h2>
          <div v-if="running" class="preview-stage busy">
            <div v-if="products[0]" class="busy-photo">
              <img :src="asDataUrl(products[0].jpeg)" alt="正在制作的商品图">
              <span class="busy-overlay" aria-hidden="true"><RefreshCw class="spin" :size="30" /></span>
            </div>
            <div class="busy-badge">{{ runningStatus }}</div>
            <el-progress :percentage="progressPercent" :show-text="false" />
          </div>
          <div v-else-if="activeItem" class="preview-stage">
            <img :src="asDataUrl(activeItem.jpeg)" alt="复刻结果">
            <div class="result-bar">
              <span><ImageIcon :size="14" />{{ activeItem.width }} × {{ activeItem.height }} · {{ activeItem.model }}</span>
              <a :href="asDataUrl(activeItem.jpeg)" :download="downloadName(activeItem)"><Download :size="14" />下载</a>
            </div>
          </div>
          <div v-else class="preview-stage empty">
            <div class="empty-icon"><ImageIcon :size="26" /></div>
            <p>提交任务后，生成结果将在此处展示</p>
          </div>
          <div v-if="runItems.length" class="run-strip">
            <button
              v-for="item in runItems"
              :key="item.id"
              type="button"
              class="strip-thumb"
              :class="{ active: item.id === activeId, failed: !!item.failed }"
              :title="item.failed || '查看这张复刻结果'"
              @click="!item.failed && (activeId = item.id)"
            >
              <img v-if="!item.failed" :src="asDataUrl(item.jpeg)" alt="复刻结果缩略图">
              <span v-else class="failed-mark"><X :size="14" /></span>
            </button>
          </div>
        </section>

        <section class="panel library-panel">
          <div class="library-head">
            <h2>资产库</h2>
            <span v-if="library.length" class="library-count">{{ library.length }} 张</span>
          </div>
          <div v-if="!library.length" class="library-empty">本会话生成的复刻图会按日期保存在这里。</div>
          <div v-for="group in libraryGroups" :key="group.label" class="library-group">
            <div class="group-head"><strong>{{ group.label }}</strong></div>
            <div class="library-grid">
              <button
                v-for="item in group.items"
                :key="item.id"
                type="button"
                class="library-thumb"
                :class="{ active: item.id === activeId }"
                :aria-label="`查看 ${dayLabel(item.createdAt)} 的复刻结果`"
                @click="activeId = item.id"
              >
                <img :src="asDataUrl(item.jpeg)" alt="资产库复刻图">
              </button>
            </div>
          </div>
        </section>
      </div>
    </div>
    <ElImageViewer v-if="previewUrl" :url-list="[previewUrl]" teleported hide-on-click-modal @close="previewUrl = ''" />
  </main>
</template>

<style scoped>
.remix-page { max-width: 1440px; margin: 0 auto; }
.columns { display: grid; grid-template-columns: minmax(340px, 420px) minmax(0, 1fr); gap: 16px; align-items: start; }
.panel { background: #fff; border: 1px solid #e8eaf0; border-radius: 10px; box-shadow: 0 2px 12px #1e28500a; }
.config { padding: 20px; display: grid; gap: 22px; }
.config.locked .step { opacity: .72; pointer-events: none; }
.step { display: grid; gap: 10px; }
.step-head { display: flex; align-items: center; gap: 8px; }
.step-head i { font-style: normal; width: 20px; height: 20px; border-radius: 50%; background: #f0eeff; color: #6558f5; display: grid; place-items: center; font-size: 12px; font-weight: 600; }
.step-head h2 { font-size: 15px; font-weight: 600; margin: 0; }
.step-head small { margin-left: auto; font-size: 12px; color: #9aa2b1; }
.tab-row { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.tab-row button { height: 36px; border: 1px solid #e8eaf0; border-radius: 8px; background: #fff; color: #697386; font-size: 13px; display: flex; align-items: center; justify-content: center; gap: 6px; }
.tab-row button.active { border-color: #6558f5; background: #f0eeff; color: #6558f5; font-weight: 600; }
.source-area { display: grid; gap: 9px; }
.link-row { display: flex; gap: 8px; }
.link-row input { flex: 1; min-width: 0; height: 36px; padding: 0 11px; border: 1px solid #dde1ea; border-radius: 8px; font-size: 13px; color: #202338; }
.link-row input:focus { outline: 2px solid #6558f5; outline-offset: -1px; }
.parse-button { flex: 0 0 auto; height: 36px; padding: 0 14px; border: 0; border-radius: 8px; background: #6558f5; color: #fff; font-size: 13px; display: flex; align-items: center; gap: 6px; }
.parse-button:disabled { opacity: .65; }
.spin { animation: rotate 1s linear infinite; }
@keyframes rotate { to { transform: rotate(360deg); } }
.status { margin: 0; font-size: 12px; color: #697386; line-height: 1.6; }
.status.muted { color: #9aa2b1; }
.error { margin: 0; font-size: 12px; color: #e05252; line-height: 1.6; }
.select-bar { display: flex; align-items: center; justify-content: space-between; font-size: 12px; color: #697386; }
.select-bar strong { color: #6558f5; }
.select-actions { display: flex; gap: 6px; }
.select-actions button { height: 26px; padding: 0 10px; border: 1px solid #e8eaf0; border-radius: 6px; background: #fff; color: #697386; font-size: 12px; }
.select-actions button:disabled { opacity: .5; }
.parsed-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; max-height: 300px; overflow: auto; padding: 2px; }
.reference-card { position: relative; min-width: 0; max-width: 100%; }
.upload-action { position: relative; width: 100%; display: grid; justify-items: center; gap: 5px; cursor: pointer; }
.thumb, .product-thumb img { cursor: zoom-in; }
.parsed-thumb { width: 100%; display: block; position: relative; aspect-ratio: 1; border: 2px solid transparent; border-radius: 8px; padding: 0; background: repeating-conic-gradient(#f0f1f5 0 25%, #fff 0 50%) 0/12px 12px; overflow: hidden; cursor: pointer; }
.parsed-thumb img { width: 100%; height: 100%; object-fit: cover; display: block; }
.parsed-thumb.selected { border-color: #6558f5; }
.pick-order { position: absolute; top: 4px; left: 4px; width: 18px; height: 18px; border-radius: 50%; background: #6558f5; color: #fff; font-size: 11px; display: grid; place-items: center; }
.dropzone { position: relative; display: grid; justify-items: center; gap: 5px; padding: 16px 12px; border: 1px dashed #a8a1de; background: #f8f7ff; border-radius: 9px; cursor: pointer; text-align: center; color: #6658d8; }
.dropzone:focus-within { outline: 2px solid #6558f5; }
.dropzone strong { font-size: 13px; color: #2c3440; }
.dropzone .state { font-size: 12px; color: #9aa2b1; }
.dropzone input { position: absolute; inset: 0; width: 100%; height: 100%; opacity: 0; cursor: pointer; }
.thumb { max-width: 100%; max-height: 120px; border-radius: 6px; }
.field { display: grid; gap: 8px; margin-top: 2px; }
.field-label { font-size: 13px; font-weight: 600; color: #3b4352; }
.label-row { display: flex; align-items: center; justify-content: space-between; }
.optional { font-size: 12px; color: #9aa2b1; }
.kind-row { display: flex; gap: 8px; }
.kind-row button { flex: 1; height: 34px; border: 1px solid #e8eaf0; border-radius: 8px; background: #fff; color: #697386; font-size: 13px; }
.kind-row button.active { border-color: #6558f5; background: #f0eeff; color: #6558f5; font-weight: 600; }
.hint { font-size: 12px; color: #9aa2b1; line-height: 1.6; }
.product-grid { display: grid; grid-template-columns: repeat(5, 1fr); gap: 8px; }
.product-thumb { position: relative; aspect-ratio: 1; border-radius: 8px; overflow: hidden; border: 1px solid #e8eaf0; background: repeating-conic-gradient(#f0f1f5 0 25%, #fff 0 50%) 0/12px 12px; }
.product-thumb img { width: 100%; height: 100%; object-fit: cover; display: block; }
.reference-card .remove, .product-thumb .remove { position: absolute; top: 3px; right: 3px; width: 20px; height: 20px; border: 0; border-radius: 50%; background: #202338cc; color: #fff; display: grid; place-items: center; cursor: pointer; }
.product-add { aspect-ratio: 1; border: 1px dashed #b9b1f2; border-radius: 8px; background: #faf9ff; color: #6658d8; display: grid; place-items: center; cursor: pointer; position: relative; }
.product-add input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
.mode-row { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.mode-row button { border: 1px solid #e8eaf0; border-radius: 9px; background: #fff; padding: 11px 12px; text-align: left; display: grid; gap: 5px; }
.mode-row button.active { border-color: #6558f5; background: #f8f7ff; box-shadow: 0 0 0 1px #6558f5 inset; }
.mode-row strong { font-size: 13px; color: #202338; }
.mode-row span { font-size: 11.5px; color: #697386; line-height: 1.6; }
.advanced { border-top: 1px dashed #e8eaf0; padding-top: 10px; display: grid; gap: 8px; }
.advanced-toggle { display: flex; align-items: center; gap: 4px; border: 0; background: transparent; padding: 0; font-size: 13px; color: #697386; }
.advanced-toggle .chevron { transition: transform .18s; }
.advanced-toggle .chevron.expanded { transform: rotate(180deg); }
.advanced-body { display: grid; gap: 8px; }
.launch { display: grid; gap: 9px; }
.launch .status { text-align: center; }
.remix-button { width: 100%; height: 44px; border: 0; border-radius: 9px; background: linear-gradient(140deg, #7569ff, #5547e8); color: #fff; font-size: 14px; font-weight: 600; display: flex; align-items: center; justify-content: center; gap: 8px; box-shadow: 0 5px 12px #6558f52c; }
.remix-button:disabled { opacity: .55; cursor: not-allowed; }
.cancel-button { height: 32px; border: 1px solid #e8eaf0; border-radius: 7px; background: #fff; color: #697386; font-size: 12px; display: inline-flex; align-items: center; justify-content: center; gap: 5px; }
.results { display: grid; gap: 16px; min-width: 0; }
.preview-panel { padding: 20px; display: grid; gap: 14px; }
.preview-panel h2, .library-panel h2 { font-size: 16px; font-weight: 600; margin: 0; }
.preview-stage { position: relative; min-height: 380px; border-radius: 10px; background: #f7f8fb; border: 1px dashed #d5dbe5; display: grid; place-items: center; padding: 14px; }
.preview-stage img { max-width: 100%; max-height: 520px; border-radius: 8px; box-shadow: 0 1px 4px #29305414; }
.preview-stage.busy { grid-auto-rows: min-content; justify-items: center; align-content: center; gap: 14px; }
.busy-photo { position: relative; max-width: 100%; overflow: hidden; border-radius: 8px; }
.busy-photo img { display: block; filter: blur(8px); transform: scale(1.05); }
.busy-overlay { position: absolute; inset: 0; display: grid; place-items: center; color: white; background: #20233630; }
.busy-overlay svg { box-sizing: content-box; padding: 10px; border-radius: 50%; background: #23243899; }
.busy-badge { display: flex; align-items: center; gap: 8px; font-size: 13px; color: #5044b7; background: #eeebfb; border-radius: 999px; padding: 6px 14px; }
.preview-stage .el-progress { width: min(420px, 80%); }
.preview-stage.empty { text-align: center; color: #9aa2b1; }
.empty-icon { width: 56px; height: 56px; border-radius: 14px; background: #f0eeff; color: #6558f5; display: grid; place-items: center; margin-bottom: 10px; }
.preview-stage.empty p { margin: 0; font-size: 13px; }
.result-bar { position: absolute; left: 14px; right: 14px; bottom: 14px; display: flex; align-items: center; justify-content: space-between; background: #ffffffee; border: 1px solid #e8eaf0; border-radius: 8px; padding: 8px 12px; font-size: 12px; color: #697386; }
.result-bar a { display: inline-flex; align-items: center; gap: 5px; color: #5044b7; font-weight: 600; text-decoration: none; }
.run-strip { display: flex; gap: 8px; overflow-x: auto; padding-bottom: 2px; }
.strip-thumb { flex: 0 0 64px; width: 64px; height: 64px; border: 2px solid transparent; border-radius: 8px; padding: 0; overflow: hidden; background: #f0f1f5; cursor: pointer; }
.strip-thumb.active { border-color: #6558f5; }
.strip-thumb.failed { display: grid; place-items: center; color: #e05252; background: #fff6f5; }
.failed-mark { display: grid; place-items: center; }
.library-panel { padding: 18px 20px; display: grid; gap: 12px; }
.library-head { display: flex; align-items: center; justify-content: space-between; }
.library-count { font-size: 12px; color: #5044b7; background: #eeebfb; border-radius: 999px; padding: 3px 10px; }
.library-empty { font-size: 13px; color: #9aa2b1; border: 1px dashed #d5dbe5; border-radius: 8px; padding: 16px; text-align: center; }
.group-head strong { font-size: 13px; color: #3b4352; }
.library-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(88px, 1fr)); gap: 8px; margin-top: 8px; }
.library-thumb { aspect-ratio: 1; border: 2px solid transparent; border-radius: 8px; padding: 0; overflow: hidden; background: repeating-conic-gradient(#f0f1f5 0 25%, #fff 0 50%) 0/12px 12px; cursor: pointer; }
.library-thumb.active { border-color: #6558f5; }
.library-thumb img { width: 100%; height: 100%; object-fit: cover; display: block; }
@media (max-width: 980px) { .columns { grid-template-columns: 1fr; } .parsed-grid { grid-template-columns: repeat(3, 1fr); } }
</style>
