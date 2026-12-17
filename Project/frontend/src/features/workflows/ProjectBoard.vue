<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
import { computed, onMounted, onBeforeUnmount, nextTick, ref, shallowReactive, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { Undo2 } from 'lucide-vue-next'
import { ElImageViewer, ElMessage } from 'element-plus'
import { http } from '../../shared/api/http'
import { pref } from '../settings/preferences'
import { runSteps } from './runSteps'
import RemixReference from './RemixReference.vue'
import BoardCanvas from './BoardCanvas.vue'
import { dependencies, detachStep, removeDisplayedImage, labels, source, type Result, type Step, type Run } from './model'
import { context, guidance, results, submit } from './execute'
import { projects, message, type Project } from './projects'
import { categoryLabel, categoryOptions, knowledgeApi } from '../../shared/api/knowledge'
import { materialsApi, type Asset } from '../../shared/api/materials'
import { generationApi, type ProductSummary } from '../../shared/api/generation'
import { waitForTool } from '../../shared/api/toolTasks'

const route=useRoute(), project=ref<Project>(), selected=ref(''), error=ref(''), saving=ref(false), exclusive=ref(true)
const editable = computed(() => can('workflow.write') && project.value?.editable === true)
const active = shallowReactive(new Map<string, Promise<void>>())
const busy = computed(() => exclusive.value || active.size > 0)
const batch = ref<Step[]>([])
const hasRuns = computed(() => runnable.value.some(n => n.runs.length))
const runnable = computed(() => project.value?.board.nodes.filter(n => !source(n.kind)) ?? [])
const products=ref<ProductSummary[]>([]), assets=ref<Asset[]>([]), uploadInput=ref<HTMLInputElement>()
const step=computed(()=>project.value?.board.nodes.find(n=>n.id===selected.value))
const categories = ref(categoryOptions())
const loadingCategories = ref(false)
async function refreshCategories(open: boolean) {
  if (!open || loadingCategories.value) return
  loadingCategories.value = true
  try {
    const page = await knowledgeApi.list({ page: 1, pageSize: 1 })
    categories.value = categoryOptions(page.categories)
  } catch (e) {
    ElMessage.error(message(e))
  } finally {
    loadingCategories.value = false
  }
}
const imagePreview = ref<{ urls: string[]; index: number }>()
const textPreview = ref('')
function previewMaterial(items: Result[], index = 0) {
  const item = items[index]
  if (item?.url) {
    const urls = items.flatMap(result => result.url ? [result.url] : [])
    imagePreview.value = { urls, index: items.slice(0, index).filter(result => result.url).length }
  } else if (item?.text) {
    textPreview.value = item.text
  }
}
const history = ref<{ board: string; selected: string }[]>([])
let editingText = false
function remember() {
  if (!project.value) return
  const board = snapshot()
  if (history.value.at(-1)?.board === board) return
  history.value.push({ board, selected: selected.value })
  if (history.value.length > 50) history.value.shift()
}
function undo() {
  if (busy.value || !project.value) return
  let previous = history.value.pop()
  const current = snapshot()
  while (previous && previous.board === current) previous = history.value.pop()
  if (!previous) return
  project.value.board = JSON.parse(previous.board)
  selected.value = previous.selected
  panel.value = undefined
  editingText = false
  ElMessage.success('已撤销上一步')
}
function undoShortcut(event: KeyboardEvent) {
  if (!(event.ctrlKey || event.metaKey) || event.key.toLowerCase() !== 'z' ||
      event.shiftKey || event.altKey || event.isComposing || event.defaultPrevented) return
  if (imagePreview.value || textPreview.value || busy.value || !history.value.length) return
  const target = event.target
  if (target instanceof HTMLElement && (target.isContentEditable || target.closest('input,textarea'))) return
  event.preventDefault()
  if (!event.repeat) undo()
}
onMounted(() => document.addEventListener('keydown', undoShortcut))
onBeforeUnmount(() => document.removeEventListener('keydown', undoShortcut))
function editText(node: Step, value: string) {
  if (!editingText) remember()
  editingText = true
  node.text = value
}
const menuRun=ref<Run>()
const latestResult=computed(()=>step.value?.runs.filter(r=>r.status==='SUCCEEDED' && r.results.length).at(-1))
async function saveResult(run:Run){
  const p=project.value
  if(!p || busy.value || run.saved!==false)return
  exclusive.value=true
  try{
    await flush()
    await projects.saveResult(p,run.id)
    history.value=[]
    run.saved=true
    panel.value=undefined
    ElMessage.success('本次结果已保存到项目素材')
  }catch(e){ElMessage.error(message(e))}finally{exclusive.value=false}
}
const available=computed(()=>project.value?.board.nodes.filter(n=>step.value &&
  n.id!==step.value.id && !dependencies(project.value!.board,n).some(p=>p.id===step.value!.id))??[])
let saved='', timer:ReturnType<typeof setTimeout>, pending:Promise<void>|undefined, alive=true
function snapshot(){return JSON.stringify(project.value?.board)}
async function flush(){
  while(pending)await pending
  const p=project.value
  if(!p || !editable.value || saved===snapshot())return
  const value=snapshot()
  saving.value=true
  pending=projects.save(p,JSON.parse(value)).then(()=>{saved=value;error.value=''})
  try{await pending}finally{pending=undefined;saving.value=false}
  if(saved!==snapshot())await flush()
}
function autoSave(){clearTimeout(timer);if(editable.value && pref.autosave)timer=setTimeout(()=>flush().catch(e=>error.value=message(e)),pref.delay)}
watch(()=>project.value?.board,autoSave,{deep:true})
function unload(e:BeforeUnloadEvent){if(editable.value && (busy.value||saved!==snapshot())){e.preventDefault();e.returnValue=''}}
onBeforeRouteLeave(async()=>{if(busy.value){ElMessage.warning('正在执行节点，请等待本次运行结束');return false}
  try{await flush()}catch(e){error.value=message(e);return false}})
onBeforeUnmount(()=>{alive=false;clearTimeout(timer);window.removeEventListener('beforeunload',unload)})
async function collect(run:Run){
  const task=await waitForTool(run.id,()=>alive)
  if(!task)return
  history.value=[]
  run.status=task.status;run.error=task.error?.message;run.results=results(task)
  await flush()
}
onMounted(async()=>{
  window.addEventListener('beforeunload',unload)
  try{
    const p=await projects.get(String(route.params.id))
    saved=JSON.stringify(p.board);project.value=p
    selected.value=String(route.query.node??p.board.nodes[0]?.id??'')
    await nextTick();document.getElementById('step-'+selected.value)?.scrollIntoView({block:'nearest',inline:'nearest'})
    if (!editable.value) return
    products.value=(await generationApi.listProducts(1,100)).items
    for (const node of project.value.board.nodes) {
      const queued = node.runs.filter(run => ['QUEUED','PROCESSING'].includes(run.status))
      if (!queued.length) continue
      const recovery = Promise.all(queued.map(async run => {
        await collect(run)
        if (run.status !== 'SUCCEEDED') throw new Error(run.error || labels[node.kind] + '运行失败')
      })).then(() => {}).finally(() => active.delete(node.id))
      active.set(node.id, recovery)
      void recovery.catch(e => { error.value = message(e) })
    }
  }catch(e){error.value=message(e)}finally{exclusive.value=false}
})
type Panel = 'menu'|'settings'|'history'|'assets'
const workspace=ref<HTMLElement>(), panel=ref<Panel>(), point=ref({x:0,y:0})
const panelStyle=computed(()=>({
  left:'clamp(0px,'+point.value.x+'px,100% - var(--panel-width))',
  top:'min('+point.value.y+'px, max(0px, 100% - var(--panel-height)))'
}))
function showActions(node:Step,x:number,y:number,selection:Step[]=[]){
  batch.value=selection.filter(n=>!source(n.kind))
  const box=workspace.value!.getBoundingClientRect()
  selected.value=node.id
  menuRun.value=latestResult.value
  point.value={x:x-box.left,y:y-box.top}
  panel.value=editable.value ? 'menu' : 'history'
}
function historyMenu(e:MouseEvent,run:Run){
  if(!step.value)return
  showActions(step.value,e.clientX,e.clientY)
  menuRun.value=run
}
function runFromMenu(all:boolean){panel.value=undefined;if(step.value) void execute([step.value],all)}
function dismiss(e:PointerEvent){
  const target=e.target as Element
  if(imagePreview.value || textPreview.value)return
  if(!target.closest('.node-panel,.el-popper')) panel.value=undefined
}
function escape(e:KeyboardEvent){if(e.key==='Escape' && !imagePreview.value && !textPreview.value)panel.value=undefined}
onMounted(()=>{document.addEventListener('pointerdown',dismiss);document.addEventListener('keydown',escape)})
onBeforeUnmount(()=>{document.removeEventListener('pointerdown',dismiss);document.removeEventListener('keydown',escape)})
function upload(n:Step){selected.value=n.id;uploadInput.value?.click()}
async function removeImage(node: Step) {
  if (busy.value) return
  remember()
  removeDisplayedImage(node)
  try { await flush() } catch (e) { error.value = message(e) }
}
async function removeNode(node: Step){
  const board=project.value?.board
  if(!board || !node || busy.value)return
  remember()
  detachStep(board,node.id)
  if(selected.value===node.id){selected.value='';panel.value=undefined}
  try{await flush()}catch(e){error.value=message(e)}
}
function setImage(n:Step,asset:Asset){
  remember()
  n.image={url:asset.fileUrl,assetId:asset.assetId}
  if(!n.inputs.some(i=>i.assetId===asset.assetId))n.inputs.push(n.image)
}
async function fileChanged(e:Event){
  const input=e.target as HTMLInputElement, file=input.files?.[0], n=step.value
  if(!file||!n)return
  exclusive.value=true
  try{setImage(n,await materialsApi.upload(file,file.name,project.value?.board.productId||undefined));await flush()}
  catch(e){ElMessage.error(message(e))}finally{input.value='';exclusive.value=false}
}
async function setReference(node: Step, file?: File) {
  if (busy.value) return
  exclusive.value = true
  try {
    const asset = file ? await materialsApi.upload(file, file.name, undefined, undefined, true) : undefined
    remember()
    if (asset) node.image = { url: asset.fileUrl, assetId: asset.assetId }
    else delete node.image
    await flush()
  } catch (e) { ElMessage.error(message(e)) }
  finally { exclusive.value = false }
}
async function chooseAsset(){
  try{assets.value=(await materialsApi.list({status:'ACTIVE',pageSize:100})).items;panel.value='assets'}
  catch(e){ElMessage.error(message(e))}
}
async function updateGuide(){
  const n=step.value
  if(!n)return
  exclusive.value=true
  try{n.text=await guidance(n.category)}catch(e){ElMessage.error(message(e))}finally{exclusive.value=false}
}
function runAll() {
  if (!busy.value && !hasRuns.value) void execute(runnable.value, true,'all')
}
function runBatch() {
  panel.value=undefined
  if (!batch.value.some(n=>active.has(n.id))) void execute(batch.value,false,'batch')
}
async function execute(targets: Step[], includeDependencies: boolean, scope='single') {
  const p = project.value
  if (!p || !editable.value || exclusive.value || !can('create')) return
  const result = await runSteps(p.board, targets, includeDependencies, active, async (node, ctx) => {
    const board = p.board
    await flush()
    const created = await submit(board, node, p.id)
    history.value = []
    node.runs.push({id:created.taskId,prompt:ctx.prompt,signature:ctx.signature,status:created.status,saved:false,results:[]})
    const run = node.runs[node.runs.length - 1]
    await flush()
    await collect(run)
    if (run.status !== 'SUCCEEDED') throw new Error(run.error || labels[node.kind] + '运行失败')
  })
  if (scope!=='single' || result.failed) {
    try {
      await http.post('/v1/notifications/workflow',{...result,scope,project:p.id,run:crypto.randomUUID()})
    } catch { ElMessage.warning('运行结果已返回，消息提醒保存失败') }
  }
}
watch(()=>route.query.node,async id=>{
  if(typeof id!=='string')return
  selected.value=id
  await nextTick()
  document.getElementById('step-'+id)?.scrollIntoView({block:'nearest',inline:'nearest'})
})
</script>
<template><section class="project-board"><router-link to="/workflows">← {{ isPersonal ? '我的项目' : '创作项目' }}</router-link><header><h1>{{project?.name||'项目画布'}}</h1>
<small v-if="project && !editable">只读 · 双击预览，右键查看运行记录</small>
<div v-if="editable" class="board-tools"><el-button :disabled="busy || !history.length" :icon="Undo2" title="撤销（Ctrl+Z）" @click="undo">撤销</el-button><el-button :disabled="busy || hasRuns || !runnable.length" @click="runAll"><span class="play-icon" aria-hidden="true"></span>运行全部节点</el-button><small v-if="hasRuns">拖动框选节点，右键运行所选节点</small></div>
<el-button v-if="!pref.autosave && editable" :disabled="busy||saving" @click="flush().then(()=>ElMessage.success('画布已保存')).catch(e=>ElMessage.error(message(e)))">保存画布</el-button>
<small>{{saving?'正在保存…':busy?'正在处理…':''}}</small></header>
<el-alert v-if="error" :title="error" type="error" :closable="false"/>
<div v-if="project" ref="workspace" class="workspace"><BoardCanvas :board="project.board" :selected="selected" :readonly="!editable" :locked="busy || !editable" :movable="editable && !exclusive" :active-ids="active" @select="selected=$event.id" @before-edit="remember" @remove-image="removeImage" @preview="previewMaterial" @upload="upload" @actions="showActions"/>
<div v-if="step && panel" class="node-panel" :class="{compact:panel==='menu'}" :style="panelStyle" @contextmenu.prevent>
<header><strong>{{labels[step.kind]}}</strong><button aria-label="关闭节点菜单" @click="panel=undefined">×</button></header>
<template v-if="editable && panel==='menu'">
<button v-if="batch.length" :disabled="exclusive || batch.some(n=>active.has(n.id))" @click="runBatch">运行所选节点（{{batch.length}}）</button>
<button v-if="menuRun?.status==='SUCCEEDED' && menuRun.results.length" :disabled="busy || menuRun.saved!==false" @click="saveResult(menuRun)">{{menuRun.saved===false?'保存本次结果到素材管理':'本次结果已保存'}} · 第 {{step.runs.indexOf(menuRun)+1}} 次</button>
<button @click="panel='settings'">节点设置</button>
<template v-if="step.kind==='image'"><button :disabled="busy" @click="upload(step);panel=undefined">上传图片</button><button :disabled="busy" @click="chooseAsset">选择素材</button></template>
<template v-if="!source(step.kind)"><button :disabled="exclusive || active.has(step.id)" @click="runFromMenu(false)">运行此节点</button><button :disabled="exclusive || active.has(step.id)" @click="runFromMenu(true)">运行到这里</button><button @click="panel='history'">查看运行记录</button></template>
<button class="danger" :disabled="busy" @click="removeNode(step)">删除节点</button>
</template>
<template v-else-if="editable && panel==='settings'"><label>关联商品</label><el-select :model-value="project.board.productId" @update:model-value="remember();project.board.productId=$event" filterable clearable :disabled="busy" placeholder="文案和商品图使用"><el-option v-for="p in products" :key="p.id" :value="p.id" :label="p.name"/></el-select>
<RemixReference v-if="step.kind==='remix'" :key="step.id" :url="step.image?.url" @preview="imagePreview={urls:[$event],index:0}" :locked="busy" @change="setReference(step,$event)"/>
<label>{{step.kind==='remix'?'上游输入（图片用作商品图）':'上游输入'}}</label><el-select :model-value="step.parents" @update:model-value="remember();step.parents=$event" multiple :disabled="busy" placeholder="连接已有节点"><el-option v-for="n in available" :key="n.id" :value="n.id" :label="labels[n.kind]+' · '+(project.board.nodes.indexOf(n)+1)"/></el-select>
<template v-if="step.kind==='category'"><label>选择品类</label><el-select :model-value="step.category" @update:model-value="remember();step.category=$event" :disabled="busy" @visible-change="refreshCategories" @change="step.text='';updateGuide()"><el-option v-for="key in categories" :key="key" :label="categoryLabel(key)" :value="key"/></el-select><el-button :disabled="busy" @click="remember();updateGuide()">读取已发布指引</el-button></template>
<template v-if="!['image','cutout','retouch','watermark'].includes(step.kind)"><label>创作提示词</label><el-input :model-value="step.text" @focus="editingText=false" @update:model-value="editText(step,$event)" type="textarea" :rows="5" :disabled="busy"/></template>
<template v-if="!source(step.kind)"><details><summary>查看本次提示词</summary><pre>{{context(project.board,step).prompt||'使用默认要求'}}</pre></details>
<small v-if="step.runs.length && step.runs.at(-1)?.signature!==context(project.board,step).signature">输入已更新</small>
</template></template><template v-else-if="panel==='history'"><p v-if="!step.runs.length">暂无运行记录</p>
<details v-for="(r,i) in step.runs" :key="r.id" @contextmenu.prevent.stop="historyMenu($event,r)"><summary>第 {{i+1}} 次 · {{r.status}}</summary><button v-if="editable && r.status==='SUCCEEDED' && r.results.length" :disabled="busy || r.saved!==false" @click="saveResult(r)">{{r.saved===false?'保存本次结果':'已保存到素材管理'}}</button><p>{{r.error||r.prompt}}</p><div v-for="(item,j) in r.results" :key="j"><img v-if="item.url" :src="item.url" alt="生成素材" title="双击预览素材" @dblclick="previewMaterial(r.results,j)"/><pre v-if="item.text" @dblclick="textPreview=item.text">{{item.text}}</pre></div></details></template>
<div v-else class="gallery"><button v-for="a in assets" :key="a.assetId" @click="setImage(step,a);panel=undefined"><img :src="a.fileUrl" alt=""/>{{a.name}}</button><p v-if="!assets.length">暂无图片素材</p></div>
</div></div>
<ElImageViewer v-if="imagePreview" :url-list="imagePreview.urls" :initial-index="imagePreview.index" teleported hide-on-click-modal @close="imagePreview=undefined"/>
<el-dialog :model-value="!!textPreview" title="文本预览" width="min(640px, 90vw)" append-to-body @close="textPreview=''"><pre class="preview-text">{{textPreview}}</pre></el-dialog>
<input v-if="editable" ref="uploadInput" type="file" accept="image/png,image/jpeg,image/webp" hidden @change="fileChanged"/>
</section></template>
<style scoped src="./projectBoard.css"></style>
