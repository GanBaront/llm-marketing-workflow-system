<script setup lang="ts">
import { retainWhileGenerating } from '../../shared/runningWorkbench'
import ProductAssetLibrary from "../studio/ProductAssetLibrary.vue"
// 组件职责：商品详情图生成工作台，左侧完成选择商品、关联原图/上传素材、勾选图片模块、AI 分析原图生成出图方案（画面要求、图中文字、特写局部、可用卖点），右侧预览方案或展示生成结果。
// 主要交互：远程搜索商品、AI 分析自动填写方案并可手动编辑、提交生成任务后轮询进度，支持通过 URL 参数 taskId 恢复历史任务查看与补图重试。
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { isAxiosError } from 'axios'
import { Image as ImageIcon, Sparkles, Trash2 } from 'lucide-vue-next'
import { catalogApi, type Product, type ProductFact } from '../../shared/api/catalog'
import { materialsApi, type Asset } from '../../shared/api/materials'
import { generationApi, type GenerationTask, type ImageBrief, type ImagePlanShot } from '../../shared/api/generation'
import { imageRoles, imageRole, compositionTagsFor, looksLikeRequirement, type ImageRole } from '../../shared/imageRoles'
import ManualFocusPicker from './ManualFocusPicker.vue'
import FocusCropPreview from './FocusCropPreview.vue'
import MaterialInput from './MaterialInput.vue'
import ProductImageResults from './ProductImageResults.vue'

const MAX_SHOTS = imageRoles.length
const route = useRoute()
const router = useRouter()
const workbenchPath = route.path
const products = ref<Product[]>([])
const productId = ref('')
const facts = ref<ProductFact[]>([])
const assets = ref<Asset[]>([])
const assetId = ref('')
const description = ref('')
type EditableShot = ImagePlanShot & { manualSubject?: string; plain?: boolean; manualFocus?: boolean }
const shots = ref<EditableShot[]>([])
const analysisModel = ref('')
const compositionHint = ref('')
const inputError = ref('')
const analysisError = ref('')
const taskError = ref('')
const loading = ref(false)
const analyzing = ref(false)
const submitting = ref(false)
const task = ref<GenerationTask | null>(null)
const taskId = ref('')
const checking = ref(false)
let generation = 0
let searchNumber = 0
let timer: ReturnType<typeof setTimeout> | undefined
let disposed = false
const source = computed(() => assets.value.find(a => a.assetId === assetId.value))
const active = computed(() => submitting.value || checking.value)
retainWhileGenerating(computed(() => active.value || analyzing.value))
/** A framed part is usable when it is a box inside the photo with a name; the backend checks the same on arrival. */
function focusValid(focus: ImagePlanShot['focus']): boolean {
  if (!focus) return true
  const box = focus.box ?? []
  const [x1, y1, x2, y2] = box
  return box.length === 4 && box.every(v => Number.isInteger(v) && v >= 0 && v <= 1000)
    && x2 - x1 >= 60 && y2 - y1 >= 60 && !!focus.subject?.trim() && focus.subject.trim().length <= 40
}
const subjectPrefix = '从整张原图中定位并放大：'
function shotComposition(shot: EditableShot) {
  const subject = shot.manualSubject?.trim()
  const style = shot.composition?.trim() ?? ''
  return subject && !shot.focus ? [subjectPrefix + subject, style].filter(Boolean).join('\n') : style
}
const planValid = computed(() => shots.value.length > 0
  && shots.value.every(s => (s.plain || (s.title.length <= 80 && (s.text?.length ?? 0) <= 160))
    && shotComposition(s).length <= 200 && focusValid(s.focus)))
const canAnalyze = computed(() => !!source.value && enabledRoles.value.size > 0 && !active.value && !analyzing.value && !loading.value)
const canSubmit = computed(() => !!source.value && planValid.value && description.value.length <= 1000
  && !active.value && !loading.value && !analyzing.value)
/** The right side mirrors the confirmed plan of the task in view, or the plan being edited. */
const preview = computed(() => task.value?.imageInput?.shots?.length ? task.value.imageInput.shots : shots.value)
/** Roles of the task in view that already have an image, shown next to the plan on the left. */
const doneRoles = computed(() => new Set(task.value?.result?.candidates[0]?.images?.map(i => i.role)))
/** Plan of a saved task, as the form edits it: the backend stores facts, the form keeps their ids. */
function shotsOf(brief: ImageBrief): EditableShot[] {
  return (brief.shots ?? []).map(s => {
    const composition = s.composition ?? ''
    const manual = !s.focus && imageRole(s.role)?.closeup && composition.startsWith(subjectPrefix)
    const [first, ...rest] = composition.split('\n')
    return {role: s.role, title: s.title ?? '', text: s.text ?? '',
      plain: !s.title && !s.text, manualFocus: !!s.focus, manualSubject: manual ? first.slice(subjectPrefix.length) : '',
      composition: manual ? rest.join('\n') : composition, focus: s.focus ?? null,
      factIds: s.factIds ?? (s.facts ?? []).map(f => String(f.id))}
  })
}

/** Set while a task is opened from its link: the plan stays on the left and the results on the right. */
let pendingRestore: ImageBrief | null = null
let restoredAssetId = ''

function message(e: unknown, fallback: string): string {
  return isAxiosError(e) && typeof e.response?.data?.message === 'string' ? e.response.data.message : fallback
}
async function searchProducts(keyword = '') {
  const seq = ++searchNumber
  try {
    const page = await catalogApi.listProducts({ status: 'ACTIVE', keyword, pageSize: 100 })
    if (seq === searchNumber) products.value = page.items
  } catch (e) { if (seq === searchNumber) inputError.value = message(e, '商品加载失败，请重新搜索。') }
}
function clearTask() {
  clearTimeout(timer)
  checking.value = false
  task.value = null
  taskId.value = ''
  taskError.value = ''
  if (route.query.taskId) void router.replace({query: {...route.query, taskId: undefined}})
}
/** Clears what the analysis filled in; the selected modules survive a change of photo. */
function resetAnalysis(keepModules = false) {
  description.value = ''
  shots.value = keepModules ? shots.value.map(s => ({role: s.role, plain: s.plain, title: '', text: '', factIds: [], composition: '', focus: null})) : []
  analysisModel.value = ''
  compositionHint.value = ''
  analysisError.value = ''
}
watch(productId, async id => {
  const seq = ++generation
  const restore = pendingRestore
  pendingRestore = null
  if (!restore) clearTask()
  inputError.value = ''
  assetId.value = ''
  assets.value = []
  facts.value = []
  resetAnalysis()
  if (!id) { loading.value = false; return }
  loading.value = true
  try {
    const [rows, first] = await Promise.all([catalogApi.listFacts(id), materialsApi.list({ productId: id, status: 'ACTIVE', pageSize: 100 })])
    const materials = [...first.items]
    for (let page = 2; materials.length < first.total && seq === generation; page++) {
      const next = await materialsApi.list({productId: id, status: 'ACTIVE', pageSize: 100, page})
      if (!next.items.length) break
      materials.push(...next.items)
    }
    if (seq !== generation) return
    // Only short human-confirmed facts can be typeset on an image; the backend rejects longer ones.
    facts.value = rows.filter(f => f.confirmed && f.sourceType === 'USER_CONFIRMED' && f.name.length + f.value.length <= 150)
    assets.value = materials.filter(a => a.productId === id && a.mediaType === 'IMAGE' && !a.tags?.includes('"AI生成"'))
    const saved = restore && assets.value.some(a => a.assetId === restore.referenceAssetId) ? restore.referenceAssetId : ''
    restoredAssetId = saved || assets.value[0]?.assetId || ''
    assetId.value = restoredAssetId
    if (restore) {
      description.value = restore.description ?? ''
      shots.value = shotsOf(restore)
      analysisModel.value = 'saved'
    }
  } catch (e) { if (seq === generation) inputError.value = message(e, '商品资料或关联素材加载失败。') }
  finally { if (seq === generation) loading.value = false }
})
/** Selecting the restored task's own photo is not a new analysis; it only lifts the form back into that task. */
watch(assetId, id => {
  if (id && id === restoredAssetId) { restoredAssetId = ''; return }
  resetAnalysis(true)
})
function uploaded(asset: Asset) {
  if (asset.productId !== productId.value) return
  assets.value = [asset, ...assets.value.filter(a => a.assetId !== asset.assetId)]
  assetId.value = asset.assetId
}
async function analyze() {
  const id = assetId.value
  if (!id || !canAnalyze.value) return
  analyzing.value = true
  analysisError.value = ''
  try {
    const result = await generationApi.analyzeImage(productId.value, id, description.value, [...enabledRoles.value])
    if (id !== assetId.value || disposed) return
    description.value = result.description
    compositionHint.value = result.composition
    analysisModel.value = result.model
    // The plan comes back with one shot per selected module, in the order they were selected.
    shots.value = shots.value.map(current => {
      const plan = result.shots.find(s => s.role === current.role)
      if (!plan) return current
      return {...current, ...plan, title: current.plain ? '' : plan.title, text: current.plain ? '' : plan.text ?? '',
        composition: plan.composition ?? '', focus: current.manualFocus || current.manualSubject ? current.focus : plan.focus ?? null}
    })
  } catch (e) { if (id === assetId.value) analysisError.value = message(e, '原图分析暂时不可用，可手动填写商品描述和出图方案。') }
  finally { analyzing.value = false }
}
/** Module tags: each image purpose is one tag; selecting it adds one image to the plan, clearing it removes that image. */
const enabledRoles = computed(() => new Set(shots.value.map(s => s.role)))
function toggleRole(role: ImageRole) {
  if (active.value) return
  const index = shots.value.findIndex(s => s.role === role)
  if (index >= 0) shots.value.splice(index, 1)
  else if (shots.value.length < MAX_SHOTS) shots.value.push({role, plain: role === 'MAIN' || role === 'DETAIL', title: '', text: '', factIds: [], composition: '', focus: null})
}
/** Composition tags append or remove a short requirement in the shot's composition field. */
function toggleCompositionTag(shot: ImagePlanShot, tag: string) {
  if (active.value) return
  const parts = (shot.composition ?? '').split(/[，,]/).map(s => s.trim()).filter(Boolean)
  const next = parts.includes(tag) ? parts.filter(p => p !== tag) : [...parts, tag]
  shot.composition = next.join('，')
}
/** Fact tags: confirmed facts of the product; a tag is on when the image's text may use that fact. */
function toggleFact(shot: ImagePlanShot, id: string) {
  if (active.value) return
  const ids = shot.factIds
  shot.factIds = ids.includes(id) ? ids.filter(f => f !== id) : [...ids, id]
}
async function refresh(id = taskId.value) {
  if (!id || disposed) return
  clearTimeout(timer)
  taskId.value = id
  checking.value = true
  taskError.value = ''
  try {
    const result = await generationApi.getTask(id)
    if (id !== taskId.value || disposed) return
    if (!result.imageInput) {
      checking.value = false
      taskError.value = '该任务属于其他生成工具，请在任务中心查看。'
      return
    }
    // A task opened from its link (task center, refresh) brings its product, photo and plan back to the form.
    const brief = result.imageInput
    if (brief.productId && brief.productId !== productId.value) {
      pendingRestore = brief
      productId.value = brief.productId
    }
    task.value = result
    checking.value = ['QUEUED','PROCESSING'].includes(result.status)
    if (checking.value) timer = setTimeout(() => void refresh(id), 2200)
  } catch (e) {
    if (id === taskId.value) { checking.value = false; taskError.value = message(e, '任务查询失败，可重新查询。') }
  }
}
async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  taskError.value = ''
  try {
    const created = await generationApi.createTask({productId: productId.value, mode: 'IMAGE_ONLY',
      copyTone: 'PROFESSIONAL', imageRatio: 'SQUARE_1_1', referenceAssetId: assetId.value,
      imageDescription: description.value.trim(),
      imageShots: shots.value.map(s => ({role: s.role, title: s.plain ? '' : s.title.trim(), text: s.plain ? '' : s.text.trim(),
        confirmedFactIds: s.factIds, composition: shotComposition(s),
        focus: s.focus && imageRole(s.role)?.closeup ? {box: [...s.focus.box], subject: s.focus.subject.trim()} : null}))})
    task.value = null
    taskId.value = created.taskId
    if (route.path === workbenchPath && route.query.taskId) await router.replace({query: {...route.query, taskId: created.taskId}})
    await refresh(created.taskId)
  } catch (e) { taskError.value = message(e, '创建图片任务失败。') }
  finally { submitting.value = false }
}
watch(() => route.query.taskId, id => {
  if (route.path === workbenchPath && typeof id === 'string' && id !== taskId.value) {
    void refresh(id)
  }
})
onMounted(() => {
  void searchProducts()
  if (typeof route.query.taskId === 'string') void refresh(route.query.taskId)
})
onBeforeUnmount(() => { disposed = true; generation++; clearTimeout(timer) })
</script>
<template>
  <main class="workbench">
    <h1>商品详情图</h1>
    <div class="columns">
      <section class="panel inputs">
        <h2><span class="step">1</span>上传商品</h2>
        <label for="img-product">选择商品</label>
        <el-select id="img-product" v-model="productId" filterable remote :remote-method="searchProducts" :disabled="active"
                   placeholder="搜索商品名称" no-data-text="没有找到启用的商品" no-match-text="没有匹配的商品" aria-label="选择商品">
          <el-option v-for="p in products" :key="p.id" :label="p.name" :value="p.id" />
        </el-select>
        <p v-if="inputError" role="alert">{{ inputError }}</p>
        <template v-if="productId">
          <label v-if="assets.length" for="img-reference">关联原图</label>
          <select v-if="assets.length" id="img-reference" v-model="assetId" :disabled="active || loading">
            <option v-for="a in assets" :key="a.assetId" :value="a.assetId">{{ a.name }}</option>
          </select>
          <img v-if="source" class="source" :src="source.fileUrl" alt="所选商品原图">
          <MaterialInput :key="productId" :product-id="productId" :disabled="active || loading" @uploaded="uploaded"/>

          <h2><span class="step">2</span>请选择模块</h2>
          <div class="tag-row" role="group" aria-label="选择图片模块">
            <button v-for="r in imageRoles" :key="r.key" type="button" class="tag" :class="{on: enabledRoles.has(r.key)}"
                    :disabled="active" :title="r.hint" :aria-pressed="enabledRoles.has(r.key)" @click="toggleRole(r.key)">{{ r.name }}</button>
          </div>
          <p class="hint">已选 {{ shots.length }}/{{ MAX_SHOTS }} 个模块，每个模块生成 1 张图；选好后点下面的 AI 分析，为每个模块填好描述。细节特写可自动选择部位，也可手动框选。</p>

          <h2><span class="step">3</span>商品描述与出图方案</h2>
          <div class="analysis-row">
            <el-button type="primary" :disabled="!canAnalyze" :loading="analyzing" @click="analyze"><Sparkles :size="15" />AI 分析</el-button>
            <span v-if="analyzing" class="notice">正在识别原图，为 {{ shots.length }} 个模块填写描述和出图方案…</span>
            <span v-else-if="!shots.length" class="notice">先在上方选择要生成的模块。</span>
            <span v-else-if="analysisModel" class="notice">已为 {{ shots.length }} 个模块填好描述，可继续修改。</span>
            <span v-else class="notice">可先写一句商品名称或简短描述，AI 会结合原图扩写，并为每个模块填写出图方案。</span>
          </div>
          <p v-if="analysisError" role="status" class="notice">{{ analysisError }}</p>
          <textarea id="img-description" v-model="description" rows="6" maxlength="1000" :disabled="active"
                    placeholder="例如「女士拖鞋」。点击 AI 分析后会扩写成详细的商品图像提示词，也可以直接手动填写"></textarea>
          <small class="hint">商品描述只描述商品本身。每张图的场景、光线写在下面的「画面要求」里，不会印在图上；要印到图上的字写在「图中文字」里。</small>

          <div v-for="(shot, index) in shots" :key="shot.role" class="shot">
            <div class="shot-head">
              <span class="index">{{ index + 1 }}</span>
              <strong>{{ imageRole(shot.role)?.name ?? shot.role }}</strong>
              <span class="hint">{{ imageRole(shot.role)?.size }} px</span>
              <span v-if="doneRoles.has(shot.role)" class="done" title="这次任务里已经生成">已生成</span>
              <button type="button" class="icon" :disabled="active" aria-label="删除这张图" @click="toggleRole(shot.role)"><Trash2 :size="16" /></button>
            </div>

            <section class="brief-section">
              <h3>画面要求 <small>给 AI 的出图指令，不会印在图上</small></h3>
              <div v-if="imageRole(shot.role)?.closeup" class="focus-row">
                <template v-if="shot.focus && source">
                  <FocusCropPreview :src="source.fileUrl" :box="shot.focus.box" />
                  <div class="focus-controls">
                    <label :for="`img-focus-${shot.role}`">特写这个局部</label>
                    <input :id="`img-focus-${shot.role}`" v-model="shot.focus.subject" maxlength="40" :disabled="active" aria-label="特写部位名称">
                    <small class="hint">生成时会将选区裁成参考图，并用部位描述指导特写取景。</small>
                  </div>
                </template>
                <div v-else class="focus-controls">
                  <label :for="`img-focus-${shot.role}`">要放大的局部</label>
                  <input :id="`img-focus-${shot.role}`" v-model="shot.manualSubject" maxlength="40" :disabled="active"
                         placeholder="例如：放大耳机收纳盒充电口">
                </div>
              </div>
              <ManualFocusPicker v-if="source && imageRole(shot.role)?.closeup" :key="source.assetId" :src="source.fileUrl"
                                 :focus="shot.focus" :subject="shot.manualSubject" :disabled="active || analyzing"
                                 @whole="shot.manualSubject = shot.focus?.subject; shot.focus = null; shot.manualFocus = true"
                                 @select="shot.focus = $event; shot.manualFocus = true" />
              <textarea v-model="shot.composition" rows="2" maxlength="200" :disabled="active" aria-label="画面要求"
                        :placeholder="imageRole(shot.role)?.closeup ? '光线、景深、背景，例如：侧光微距，深色磨砂背景，浅景深' : '场景、视角、光线、背景，例如：木桌一角，早晨的窗光'"></textarea>
              <small v-if="shotComposition(shot).length > 200" class="warn">局部描述与画面要求合计过长，请缩短 {{ shotComposition(shot).length - 200 }} 个字。</small>
              <div class="tag-row" role="group" aria-label="画面要求标签">
                <button v-for="tag in compositionTagsFor(shot.role)" :key="tag" type="button" class="tag" :disabled="active"
                        :class="{on: (shot.composition ?? '').split(/[，,]/).map(s => s.trim()).includes(tag)}" @click="toggleCompositionTag(shot, tag)">{{ tag }}</button>
              </div>
            </section>

            <section class="brief-section typeset">
              <label><input type="checkbox" v-model="shot.plain" :disabled="active"> 生成纯图（无标题和正文）</label>
              <template v-if="!shot.plain">
              <h3>图中文字 <small>标题与正文均可留空</small></h3>
              <label :for="`img-title-${shot.role}`">图上标题</label>
              <input :id="`img-title-${shot.role}`" v-model="shot.title" class="shot-title" maxlength="80" :disabled="active" placeholder="印在图片下方的标题">
              <label :for="`img-text-${shot.role}`">图上正文 <span class="hint">每行一句，只能来自已确认的卖点</span></label>
              <textarea :id="`img-text-${shot.role}`" v-model="shot.text" rows="2" maxlength="160" :disabled="active"
                        placeholder="可选，每行一句"></textarea>
              <p v-if="looksLikeRequirement(shot.text)" class="warn">这段话像是出图要求，但它会被印在图片上；想调整画面请改上面的「画面要求」，想改风格请点标签。</p>
              <div v-if="facts.length" class="tag-row" role="group" aria-label="可用的已确认卖点">
                <button v-for="f in facts" :key="f.id" type="button" class="tag" :disabled="active"
                        :class="{on: shot.factIds.includes(String(f.id))}" :aria-pressed="shot.factIds.includes(String(f.id))"
                        @click="toggleFact(shot, String(f.id))">{{ f.name }}</button>
              </div>
              </template>
            </section>
          </div>
          <p v-if="compositionHint && shots.length" class="notice">整体构图建议：{{ compositionHint }}</p>
          <p v-if="shots.length && !planValid" class="notice">标题不超过 80 字，图中文字不超过 160 字；框选的特写部位需要一个名称。</p>
        </template>
        <div class="submit-row">
          <el-button type="primary" :disabled="!canSubmit" :loading="submitting" @click="submit"><Sparkles :size="15" />{{ taskId ? '重新生成' : '开始生成' }}{{ shots.length ? ` ${shots.length} 张` : '' }}</el-button>
        </div>
      </section>
      <div class="preview-column">
        <section class="panel preview" aria-live="polite">
          <div class="preview-head">
            <h2>{{ taskId ? '生成结果' : '效果图预览' }}</h2>
            <span v-if="analyzing" class="pill">AI 分析中</span>
            <span v-else-if="checking" class="pill">生成中</span>
            <span v-else-if="preview.length" class="pill muted">共 {{ preview.length }} 张</span>
          </div>
          <template v-if="taskId">
            <router-link :to="{name:'tasks',query:{taskId}}">在任务中心查看 · {{ taskId }}</router-link>
            <p v-if="taskError" role="alert">{{ taskError }} <el-button v-if="taskId" link @click="refresh()">重新查询</el-button></p>
            <p v-if="checking">{{ task?.stage || '任务已提交' }}</p>
            <p v-if="task?.error" role="alert">{{ task.error.message }}</p>
            <ProductImageResults v-if="task" :task="task" @retried="refresh"/>
            <el-button v-if="!checking" link @click="clearTask">返回出图方案</el-button>
          </template>
          <template v-else>
            <div v-if="preview.length" class="slots">
              <div v-for="(shot, index) in preview" :key="index" class="slot" :class="{portrait: shot.role !== 'MAIN'}">
                <ImageIcon :size="28" />
                <strong>第 {{ index + 1 }} 张 · {{ imageRole(shot.role)?.name ?? shot.role }}</strong>
                <span>{{ ('plain' in shot && shot.plain) || (!shot.title && !shot.text) ? '纯图' : shot.title || shot.text }}</span>
                <small>生成后在这里展示</small>
              </div>
            </div>
            <div v-else class="empty"><ImageIcon :size="32"/><p>上传商品图并点击「AI 分析」，确认出图方案后开始生成，<br>生成的图片会显示在这里。</p></div>
          </template>
        </section>
        <ProductAssetLibrary v-model="productId" :products="products" :disabled="active" :revision="task?.updatedAt" @selected="p => { if (!products.some(item => item.id === p.id)) products.push(p) }" />
      </div>
    </div>
  </main>
</template>
<style scoped>
.workbench{max-width:1280px;margin:auto}h1{font-size:26px;margin:0 0 22px}
.columns{display:grid;grid-template-columns:minmax(300px,.85fr) minmax(0,1.15fr);gap:20px;align-items:start}
.preview-column{min-width:0}
.panel{background:#fff;border:1px solid #dfe3ea;border-radius:12px;padding:22px;min-width:0}
h2{margin:0;font-size:17px;display:flex;align-items:center;gap:8px}.inputs{display:grid;gap:10px}.inputs h2:not(:first-child){margin-top:14px}
.step{display:inline-grid;place-items:center;width:20px;height:20px;border-radius:50%;background:#5044b7;color:#fff;font-size:12px;font-weight:700}
.count{margin-left:auto;font-size:12px;color:#606a7b;font-weight:500}
label,legend{font-size:13px;font-weight:600}.source{display:block;max-height:168px;max-width:100%;border-radius:7px}
input:not([type=checkbox]):not([type=radio]),select,textarea{box-sizing:border-box;width:100%;padding:9px;border:1px solid #c8cfda;border-radius:6px;font:inherit}
textarea{resize:vertical;line-height:1.6}
#img-description{line-height:1.7}
.analysis-row{display:flex;align-items:center;gap:12px;flex-wrap:wrap}.analysis-row .el-button{flex:none}
.shot{display:grid;gap:12px;padding:12px;border:1px solid #dfe3ea;border-radius:8px;background:#fafafd}
.shot-head{display:grid;grid-template-columns:auto auto auto 1fr 32px;gap:8px;align-items:center}
.shot-head strong{font-size:14px}
.brief-section{display:grid;gap:8px}
.brief-section h3{margin:0;font-size:12px;font-weight:600;color:#3b4352;display:flex;align-items:baseline;gap:6px;flex-wrap:wrap}
.brief-section h3 small,.brief-section label .hint{font-weight:400;color:#8a93a3}
.brief-section label{font-size:12px}
.typeset{padding:10px;border:1px dashed #cfd4e3;border-radius:8px;background:#fff}
.warn{margin:0;font-size:12px;line-height:1.6;color:#9a5b00;background:#fdf6ec;border-radius:6px;padding:6px 10px}
.focus-row{display:flex;gap:12px;align-items:flex-start}
.focus-controls{display:grid;gap:6px;min-width:0;flex:1;align-content:start}
.link{border:0;background:none;padding:0;color:#5044b7;font:inherit;font-size:12px;cursor:pointer;text-align:left}
.link:not(:disabled):hover{text-decoration:underline}.link:disabled{opacity:.5;cursor:default}
.done{font-size:12px;padding:2px 8px;border-radius:999px;background:#e5f3ec;color:#1f6f4a;white-space:nowrap}
.tag-row{display:flex;flex-wrap:wrap;gap:8px}
.tag{border:1px solid #cfd4e3;background:#fff;color:#3b4352;border-radius:999px;padding:5px 14px;font:inherit;font-size:13px;cursor:pointer;transition:all .15s}
.tag:not(:disabled):hover{border-color:#5044b7;color:#5044b7}
.tag.on,.tag.on:not(:disabled):hover{background:#5044b7;border-color:#5044b7;color:#fff}
.tag:disabled{cursor:default;opacity:.7}
.index{display:inline-grid;place-items:center;width:22px;height:22px;border-radius:50%;background:#273c3a;color:#fff;font-size:12px}
.shot-title{padding:7px}
.icon{border:0;background:transparent;color:#8a93a3;cursor:pointer;display:grid;place-items:center;height:32px;border-radius:6px}
.icon:disabled{opacity:.4;cursor:default}.icon:not(:disabled):hover{color:#a03430;background:#f6ecec}
.hint{color:#606a7b}
small,.notice,.empty{color:#606a7b}.notice,p{font-size:13px;line-height:1.65;margin:6px 0}.hint{font-size:12px}
.preview-head{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:14px}
.pill{font-size:12px;padding:3px 10px;border-radius:999px;background:#eeebfb;color:#5044b7;font-weight:600;white-space:nowrap}.pill.muted{background:#f1f2f5;color:#5c6470}
.preview>a{display:block;margin-bottom:14px;color:#5044b7;overflow-wrap:anywhere}
.slots{display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:14px}
.slot{display:grid;align-content:center;justify-items:center;gap:6px;aspect-ratio:1;padding:14px;text-align:center;color:#6b7280;background:#f7f8fb;border:1px dashed #cfd4e3;border-radius:8px;overflow-wrap:anywhere}
.slot.portrait{aspect-ratio:3/4}.slot strong{font-size:13px;color:#2c3440}.slot span{font-size:12px}
.empty{display:grid;justify-items:center;align-content:center;min-height:320px;background:#f7f8fb;border:1px dashed #d5dbe5;border-radius:8px;text-align:center;color:#8a93a3}
.empty p{margin:12px 0 0}
.submit-row{margin-top:14px}
[role=alert]{color:#a03430}
@media(max-width:850px){.columns{grid-template-columns:1fr}}
</style>
