<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, nextTick, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import BoardCanvas from './BoardCanvas.vue'
import { dependencies, detachStep, labels, output, source, type Step, type Run } from './model'
import { context, guidance, results, submit } from './execute'
import { projects, message, type Project } from './projects'
import { categoryNames } from '../../shared/api/knowledge'
import { materialsApi, type Asset } from '../../shared/api/materials'
import { generationApi, type ProductSummary } from '../../shared/api/generation'
import { waitForTool } from '../../shared/api/toolTasks'

const route=useRoute(), project=ref<Project>(), selected=ref(''), error=ref(''), saving=ref(false), busy=ref(false)
const products=ref<ProductSummary[]>([]), assets=ref<Asset[]>([]), uploadInput=ref<HTMLInputElement>()
const step=computed(()=>project.value?.board.nodes.find(n=>n.id===selected.value))
const menuRun=ref<Run>()
const latestResult=computed(()=>step.value?.runs.filter(r=>r.status==='SUCCEEDED' && r.results.length).at(-1))
async function saveResult(run:Run){
  const p=project.value
  if(!p || busy.value || run.saved!==false)return
  busy.value=true
  try{
    await flush()
    await projects.saveResult(p,run.id)
    run.saved=true
    panel.value=undefined
    ElMessage.success('本次结果已保存到项目素材')
  }catch(e){ElMessage.error(message(e))}finally{busy.value=false}
}
const available=computed(()=>project.value?.board.nodes.filter(n=>step.value &&
  n.id!==step.value.id && !dependencies(project.value!.board,n).some(p=>p.id===step.value!.id))??[])
let saved='', timer:ReturnType<typeof setTimeout>, pending:Promise<void>|undefined, alive=true
function snapshot(){return JSON.stringify(project.value?.board)}
async function flush(){
  while(pending)await pending
  const p=project.value
  if(!p||saved===snapshot())return
  const value=snapshot()
  saving.value=true
  pending=projects.save(p,JSON.parse(value)).then(()=>{saved=value;error.value=''})
  try{await pending}finally{pending=undefined;saving.value=false}
  if(saved!==snapshot())await flush()
}
function autoSave(){clearTimeout(timer);timer=setTimeout(()=>flush().catch(e=>error.value=message(e)),350)}
watch(()=>project.value?.board,autoSave,{deep:true})
function unload(e:BeforeUnloadEvent){if(busy.value||saved!==snapshot()){e.preventDefault();e.returnValue=''}}
onBeforeRouteLeave(async()=>{if(busy.value){ElMessage.warning('正在执行节点，请等待本次运行结束');return false}
  try{await flush()}catch(e){error.value=message(e);return false}})
onBeforeUnmount(()=>{alive=false;clearTimeout(timer);window.removeEventListener('beforeunload',unload)})
async function collect(run:Run){
  const task=await waitForTool(run.id,()=>alive)
  if(!task)return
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
    products.value=(await generationApi.listProducts(1,100)).items
    const queued=project.value.board.nodes.flatMap(n=>n.runs.filter(r=>['QUEUED','PROCESSING'].includes(r.status)))
    if(queued.length){busy.value=true;for(const r of queued)await collect(r)}
  }catch(e){error.value=message(e)}finally{busy.value=false}
})
type Panel = 'menu'|'settings'|'history'|'assets'
const workspace=ref<HTMLElement>(), panel=ref<Panel>(), point=ref({x:0,y:0})
const panelStyle=computed(()=>({
  left:'clamp(0px,'+point.value.x+'px,100% - var(--panel-width))',
  top:'min('+point.value.y+'px, max(0px, 100% - var(--panel-height)))'
}))
function showActions(node:Step,x:number,y:number){
  const box=workspace.value!.getBoundingClientRect()
  selected.value=node.id
  menuRun.value=latestResult.value
  point.value={x:x-box.left,y:y-box.top}
  panel.value='menu'
}
function historyMenu(e:MouseEvent,run:Run){
  if(!step.value)return
  showActions(step.value,e.clientX,e.clientY)
  menuRun.value=run
}
function runFromMenu(all:boolean){panel.value=undefined;void execute(all)}
function dismiss(e:PointerEvent){
  const target=e.target as Element
  if(!target.closest('.node-panel,.el-popper')) panel.value=undefined
}
function escape(e:KeyboardEvent){if(e.key==='Escape')panel.value=undefined}
onMounted(()=>{document.addEventListener('pointerdown',dismiss);document.addEventListener('keydown',escape)})
onBeforeUnmount(()=>{document.removeEventListener('pointerdown',dismiss);document.removeEventListener('keydown',escape)})
function upload(n:Step){selected.value=n.id;uploadInput.value?.click()}
async function removeSelected(){
  const board=project.value?.board, node=step.value
  if(!board || !node || busy.value)return
  detachStep(board,node.id)
  selected.value='';panel.value=undefined
  try{await flush()}catch(e){error.value=message(e)}
}
function setImage(n:Step,asset:Asset){
  n.image={url:asset.fileUrl,assetId:asset.assetId}
  if(!n.inputs.some(i=>i.assetId===asset.assetId))n.inputs.push(n.image)
}
async function fileChanged(e:Event){
  const input=e.target as HTMLInputElement, file=input.files?.[0], n=step.value
  if(!file||!n)return
  busy.value=true
  try{setImage(n,await materialsApi.upload(file,file.name,project.value?.board.productId||undefined));await flush()}
  catch(e){ElMessage.error(message(e))}finally{input.value='';busy.value=false}
}
async function chooseAsset(){
  try{assets.value=(await materialsApi.list({status:'ACTIVE',pageSize:100})).items;panel.value='assets'}
  catch(e){ElMessage.error(message(e))}
}
async function updateGuide(){
  const n=step.value
  if(!n)return
  busy.value=true
  try{n.text=await guidance(n.category)}catch(e){ElMessage.error(message(e))}finally{busy.value=false}
}
async function execute(all:boolean){
  const b=project.value?.board,target=step.value
  if(!b||!target||busy.value)return
  busy.value=true
  try{
    await flush()
    for(const n of dependencies(b,target)){
      if(source(n.kind)){if(!output(n).length)throw new Error('请补充'+labels[n.kind]);continue}
      const ctx=context(b,n)
      if(n!==target){
        if(n.runs.filter(r=>r.status==='SUCCEEDED').at(-1)?.signature===ctx.signature)continue
        if(!all)throw new Error('上游结果需要更新，请选择「运行到这里」')
      }
      const created=await submit(b,n,project.value!.id)
      n.runs.push({id:created.taskId,prompt:ctx.prompt,signature:ctx.signature,status:created.status,saved:false,results:[]})
      const r=n.runs[n.runs.length-1]
      await flush();await collect(r)
      if(r.status!=='SUCCEEDED')throw new Error(r.error||'节点运行失败')
    }
  }catch(e){ElMessage.error(message(e))}finally{busy.value=false}
}
</script>
<template><section><router-link to="/workflows">← 我的项目</router-link><header><h1>{{project?.name||'项目画布'}}</h1><small>{{saving?'正在保存…':busy?'正在处理…':''}}</small></header>
<el-alert v-if="error" :title="error" type="error" :closable="false"/>
<div v-if="project" ref="workspace" class="workspace"><BoardCanvas :board="project.board" :selected="selected" :locked="busy" @select="selected=$event.id" @upload="upload" @actions="showActions"/>
<div v-if="step && panel" class="node-panel" :class="{compact:panel==='menu'}" :style="panelStyle" @contextmenu.prevent>
<header><strong>{{labels[step.kind]}}</strong><button aria-label="关闭节点菜单" @click="panel=undefined">×</button></header>
<template v-if="panel==='menu'">
<button v-if="menuRun?.status==='SUCCEEDED' && menuRun.results.length" :disabled="busy || menuRun.saved!==false" @click="saveResult(menuRun)">{{menuRun.saved===false?'保存本次结果到素材管理':'本次结果已保存'}} · 第 {{step.runs.indexOf(menuRun)+1}} 次</button>
<button @click="panel='settings'">节点设置</button>
<template v-if="step.kind==='image'"><button :disabled="busy" @click="upload(step);panel=undefined">上传图片</button><button :disabled="busy" @click="chooseAsset">选择素材</button></template>
<template v-if="!source(step.kind)"><button :disabled="busy" @click="runFromMenu(false)">运行此节点</button><button :disabled="busy" @click="runFromMenu(true)">运行到这里</button><button @click="panel='history'">查看运行记录</button></template>
<button class="danger" :disabled="busy" @click="removeSelected">删除节点</button>
</template>
<template v-else-if="panel==='settings'"><label>关联商品</label><el-select v-model="project.board.productId" filterable clearable :disabled="busy" placeholder="文案和商品图使用"><el-option v-for="p in products" :key="p.id" :value="p.id" :label="p.name"/></el-select>
<label>上游输入</label><el-select v-model="step.parents" multiple :disabled="busy" placeholder="连接已有节点"><el-option v-for="n in available" :key="n.id" :value="n.id" :label="labels[n.kind]+' · '+(project.board.nodes.indexOf(n)+1)"/></el-select>
<template v-if="step.kind==='category'"><label>选择品类</label><el-select v-model="step.category" :disabled="busy" @change="step.text='';updateGuide()"><el-option v-for="(v,k) in categoryNames" :key="k" :label="v" :value="k"/></el-select><el-button :disabled="busy" @click="updateGuide">读取已发布指引</el-button></template>
<template v-if="!['image','cutout','retouch','watermark'].includes(step.kind)"><label>创作提示词</label><el-input v-model="step.text" type="textarea" :rows="5" :disabled="busy"/></template>
<template v-if="!source(step.kind)"><details><summary>查看本次提示词</summary><pre>{{context(project.board,step).prompt||'使用默认要求'}}</pre></details>
<small v-if="step.runs.length && step.runs.at(-1)?.signature!==context(project.board,step).signature">输入已更新</small>
</template></template><template v-else-if="panel==='history'"><p v-if="!step.runs.length">暂无运行记录</p>
<details v-for="(r,i) in step.runs" :key="r.id" @contextmenu.prevent.stop="historyMenu($event,r)"><summary>第 {{i+1}} 次 · {{r.status}}</summary><button v-if="r.status==='SUCCEEDED' && r.results.length" :disabled="busy || r.saved!==false" @click="saveResult(r)">{{r.saved===false?'保存本次结果':'已保存到素材管理'}}</button><p>{{r.error||r.prompt}}</p><div v-for="(item,j) in r.results" :key="j"><img v-if="item.url" :src="item.url" alt="生成素材"/><pre v-if="item.text">{{item.text}}</pre></div></details></template>
<div v-else class="gallery"><button v-for="a in assets" :key="a.assetId" @click="setImage(step,a);panel=undefined"><img :src="a.fileUrl" alt=""/>{{a.name}}</button><p v-if="!assets.length">暂无图片素材</p></div>
</div></div>
<input ref="uploadInput" type="file" accept="image/png,image/jpeg,image/webp" hidden @change="fileChanged"/>
</section></template>
<style scoped>
header{display:flex;align-items:center;gap:8px}.workspace{position:relative;min-width:0}
.node-panel{--panel-width:min(310px,100%);--panel-height:min(360px,100%);position:absolute;z-index:3;box-sizing:border-box;width:var(--panel-width);max-height:var(--panel-height);overflow:auto;padding:12px;background:#29292e;color:#eee;border:1px solid #505057;border-radius:10px;box-shadow:0 10px 32px #0006}
.compact{--panel-width:min(184px,100%);--panel-height:min(260px,100%);padding:6px}
.node-panel header{justify-content:space-between;font-size:13px;margin:2px 5px 6px;color:#cfccd7}.node-panel button{cursor:pointer}.node-panel>button,.node-panel header button{border:0;background:transparent;color:inherit;text-align:left}.node-panel>button{display:block;width:100%;padding:8px;border-radius:5px}.node-panel>button:hover,.node-panel>button:focus-visible{background:#404049}.node-panel>button.danger{color:#ffa4a4;border-top:1px solid #47464c}.node-panel button:disabled{opacity:.5}.node-panel label{display:block;margin:10px 0 5px;font-size:13px}.node-panel details{margin:10px 0}.node-panel img{width:100%}pre{white-space:pre-wrap;font:inherit}summary{cursor:pointer}.gallery{display:grid;grid-template-columns:1fr 1fr;gap:8px}.gallery img{height:85px;object-fit:contain}.gallery button{overflow:hidden}
</style>
