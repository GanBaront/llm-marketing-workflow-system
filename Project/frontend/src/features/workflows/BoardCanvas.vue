<script setup lang="ts">
import { pref } from '../settings/preferences'
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { Type, Image as Picture, Tags, Scissors, Wallpaper, Images, PenLine, WandSparkles, Eraser, Copy, Trash2 } from 'lucide-vue-next'
import { addStep, dependencies, labels, output, type Board,type Kind,type Step,type Result } from './model'
const props=defineProps<{board:Board;selected?:string;readonly:boolean;locked:boolean;movable:boolean;activeIds:ReadonlyMap<string, Promise<void>>}>()
const emit=defineEmits<{beforeEdit:[];removeImage:[Step];preview:[Result[]];select:[Step];upload:[Step];actions:[Step,number,number,Step[]?]}>()
const anchor=ref<Step>(), before=ref(false), menu=ref(false), position=ref({x:80,y:70})
const icons={text:Type,image:Picture,category:Tags,cutout:Scissors,background:Wallpaper,details:Images,copy:PenLine,retouch:WandSparkles,watermark:Eraser,remix:Copy}
const kinds=Object.keys(icons) as Kind[]
const dropTarget=ref<Step>()
function targetAt(e:PointerEvent,origin:Step,left:boolean){
  const card=document.elementFromPoint(e.clientX,e.clientY)?.closest<HTMLElement>('[data-step]')
  if(!world.value?.contains(card??null))return
  const target=props.board.nodes.find(n=>n.id===card?.dataset.step)
  if(!target || target===origin)return
  const [parent,child]=left?[target,origin]:[origin,target]
  if(!child.parents.includes(parent.id) &&
     !dependencies(props.board,parent).some(n=>n.id===child.id))return target
}
const lines=computed(()=>props.board.nodes.flatMap(n=>n.parents.flatMap(id=>{
  const p=props.board.nodes.find(s=>s.id===id)
  if(!p)return []
  const x=p.x+220,y=p.y+62,b=n.y+62
  return ['M '+x+' '+y+' C '+(x+82)+' '+y+' '+(n.x-82)+' '+b+' '+n.x+' '+b]
})))
type Point = {x:number;y:number}
const world=ref<HTMLElement>(), canvas=ref<HTMLElement>()
const preview=ref(''), pendingLink=ref<{path:string;end:Point}>(), menuPoint=ref<Point>()
let gesture:{id:number; start:Point; node:Step; left:boolean; moved:boolean; handle:HTMLElement}|undefined
function resetGesture(){
  const g=gesture
  gesture=undefined
  dropTarget.value=undefined
  preview.value=''
  if(g?.handle.hasPointerCapture(g.id))g.handle.releasePointerCapture(g.id)
}
function closeMenu(){
  resetGesture()
  menu.value=false
  pendingLink.value=undefined
  menuPoint.value=undefined
}
function escape(e:KeyboardEvent){if(e.key==='Escape')closeMenu()}
onMounted(()=>window.addEventListener('keydown',escape))
onBeforeUnmount(()=>{window.removeEventListener('keydown',escape);resetGesture()})
function startLink(e:PointerEvent,node:Step,left:boolean){
  if(props.locked || e.button!==0 || !e.isPrimary || gesture)return
  const handle=e.currentTarget as HTMLElement
  handle.setPointerCapture(e.pointerId)
  gesture={id:e.pointerId,start:{x:e.clientX,y:e.clientY},node,left,moved:false,handle}
  selectCard(node)
}
function moveLink(e:PointerEvent){
  const g=gesture, box=world.value?.getBoundingClientRect()
  if(!g || g.id!==e.pointerId || !box)return
  if(!g.moved && Math.hypot(e.clientX-g.start.x,e.clientY-g.start.y)<4)return
  g.moved=true
  dropTarget.value=targetAt(e,g.node,g.left)
  const port=g.handle.getBoundingClientRect()
  const x=port.left+port.width/2-box.left, y=port.top+port.height/2-box.top
  const endX=e.clientX-box.left,endY=e.clientY-box.top
  const bend=(g.left?-1:1)*Math.max(28,Math.min(100,Math.abs(endX-x)/2))
  preview.value=`M ${x} ${y} C ${x+bend} ${y}, ${endX-bend} ${endY}, ${endX} ${endY}`
}
function finishLink(e:PointerEvent){
  const g=gesture
  if(!g || g.id!==e.pointerId)return
  moveLink(e)
  const box=world.value!.getBoundingClientRect(), frame=canvas.value!.getBoundingClientRect()
  const hit=document.elementFromPoint(e.clientX,e.clientY)
  const blank=hit===world.value || hit?.classList.contains('group-frame')
  const target=dropTarget.value
  const path=preview.value
  resetGesture()
  if(props.locked)return
  if(g.moved && target){
    const [parent,child]=g.left?[target,g.node]:[g.node,target]
    emit('beforeEdit')
    child.parents.push(parent.id)
    selectCard(child)
    return
  }
  if(g.moved && !blank)return
  open(g.node,g.left)
  if(g.moved){
    pendingLink.value={path,end:{x:e.clientX-box.left,y:e.clientY-box.top}}
    position.value={x:e.clientX-box.left-(g.left?220:0),y:e.clientY-box.top-62}
    menuPoint.value={x:e.clientX-frame.left,y:e.clientY-frame.top}
  }
}
function open(n?:Step,left=false,e?:MouseEvent){
  if(props.locked)return
  menuPoint.value=undefined
  if(e && canvas.value){
    const frame=canvas.value.getBoundingClientRect()
    menuPoint.value={x:e.clientX-frame.left,y:e.clientY-frame.top}
  }
  anchor.value=n;before.value=left
  position.value=n?{x:n.x+(left?-295:295),y:n.y}:{x:e && world.value ? e.clientX-world.value.getBoundingClientRect().left : 80,y:e && world.value ? e.clientY-world.value.getBoundingClientRect().top : 70}
  menu.value=true
}
function add(k:Kind){
  if(props.locked){closeMenu();return}
  emit('beforeEdit')
  const n=addStep(props.board,k,position.value.x,position.value.y,anchor.value,before.value)
  closeMenu();selectCard(n)
  if(k==='image')emit('upload',n)
}
function openMaterial(node: Step) {
  const items = output(node)
  if (items.length) emit('preview', items)
  else if (node.kind === 'image' && !props.locked) emit('upload', node)
}
function actions(n:Step,x:number,y:number) {
  emit('actions',n,x,y,selection.value?.has(n.id) ? selectedNodes.value : undefined)
}
function frameMenu(e:MouseEvent) {
  const frame=selectionFrame.value, box=world.value!.getBoundingClientRect()
  if(!frame)return
  const x=e.clientX-box.left-frame.left,y=e.clientY-box.top-frame.top
  if(x<0 || y<0 || x>frame.width || y>frame.height)return
  e.preventDefault()
  actions(selectedNodes.value[0]!,e.clientX,e.clientY)
}
function keyboardMenu(e:KeyboardEvent,n:Step){
  const box=(e.currentTarget as HTMLElement).getBoundingClientRect()
  actions(n,box.left+24,box.top+24)
}
const selection = ref<Set<string>>()
const nodeSizes = ref(new Map<string,{width:number;height:number}>())
const sizeObserver = new ResizeObserver(entries => {
  for (const {target} of entries) {
    const card = target as HTMLElement
    nodeSizes.value.set(card.dataset.step!, {width:card.offsetWidth,height:card.offsetHeight})
  }
})
const vMeasureCard = {
  mounted(card: HTMLElement) { sizeObserver.observe(card) },
  beforeUnmount(card: HTMLElement) {
    sizeObserver.unobserve(card)
    nodeSizes.value.delete(card.dataset.step!)
  },
}
onBeforeUnmount(() => sizeObserver.disconnect())
const selectedNodes = computed(() => props.board.nodes.filter(node => selection.value?.has(node.id)))
const selectionFrame = computed(() => selectedNodes.value.length ? boundsOf(selectedNodes.value) : undefined)
const groupFrames = computed(() => {
  const groups = new Map<string,Step[]>()
  for (const node of props.board.nodes) {
    if (!node.groupId) continue
    const members = groups.get(node.groupId)
    if (members) members.push(node)
    else groups.set(node.groupId,[node])
  }
  return Array.from(groups, ([id,nodes]) => ({id, members:nodes, ...boundsOf(nodes)}))
})
function boundsOf(nodes: Step[]) {
  const left = Math.min(...nodes.map(n => n.x))-16, top = Math.min(...nodes.map(n => n.y))-12
  const right = Math.max(...nodes.map(n => n.x+(nodeSizes.value.get(n.id)?.width ?? 220)))+16
  const bottom = Math.max(...nodes.map(n => n.y+(nodeSizes.value.get(n.id)?.height ?? 86)))+12
  return {left,top,width:right-left,height:bottom-top}
}
const canUngroup = computed(() => {
  const nodes = selectedNodes.value
  const id = nodes[0]?.groupId
  return !!id && nodes.every(node => node.groupId === id)
    && props.board.nodes.every(node => node.groupId !== id || selection.value?.has(node.id))
})
const groupButton = computed(() => {
  const nodes = selectedNodes.value
  if (props.locked || nodes.length < 2) return
  const bounds = selectionFrame.value!
  return {left:bounds.left+bounds.width/2+'px',top:Math.max(0,bounds.top-34)+'px'}
})
function toggleGroup() {
  if (!groupButton.value) return
  emit('beforeEdit')
  if (canUngroup.value) {
    for (const node of selectedNodes.value) delete node.groupId
    selection.value = new Set()
    return
  }
  const id = crypto.randomUUID()
  for (const node of selectedNodes.value) node.groupId = id
}
const marquee = ref<{left:number;top:number;width:number;height:number}>()
function selectCard(node: Step) {
  if (!selection.value?.has(node.id)) {
    selection.value = node.groupId ? new Set(props.board.nodes.filter(n => n.groupId === node.groupId).map(n => n.id)) : undefined
  }
  emit('select', node)
}
function startSelection(e: PointerEvent) {
  if (!props.movable || e.button !== 0 || !e.isPrimary || e.pointerType === 'touch') return
  const surface = e.currentTarget as HTMLElement
  const bounds = surface.getBoundingClientRect()
  const start = {x:e.clientX - bounds.left, y:e.clientY - bounds.top}
  selection.value = new Set()
  const cards = Array.from(surface.querySelectorAll<HTMLElement>('article[data-step]'), card => {
    const rect = card.getBoundingClientRect()
    return {id:card.dataset.step!, left:rect.left-bounds.left, top:rect.top-bounds.top,
      right:rect.right-bounds.left, bottom:rect.bottom-bounds.top}
  })
  surface.setPointerCapture(e.pointerId)
  function update(ev: PointerEvent) {
    if (ev.pointerId !== e.pointerId) return
    const rect = surface.getBoundingClientRect()
    const x = ev.clientX - rect.left, y = ev.clientY - rect.top
    const left = Math.min(start.x,x), top = Math.min(start.y,y)
    const right = Math.max(start.x,x), bottom = Math.max(start.y,y)
    if (right === left && bottom === top) return
    marquee.value = {left, top, width:right-left, height:bottom-top}
    const hits = new Set(cards.filter(c => c.left <= right && c.right >= left &&
      c.top <= bottom && c.bottom >= top).map(c => c.id))
    const groups = new Set(props.board.nodes.filter(n => hits.has(n.id)).map(n => n.groupId))
    for (const n of props.board.nodes) if (n.groupId && groups.has(n.groupId)) hits.add(n.id)
    selection.value = hits
  }
  surface.onpointermove = update
  surface.onpointerup = ev => {
    if (ev.pointerId !== e.pointerId) return
    if (Math.hypot(ev.clientX-e.clientX,ev.clientY-e.clientY) >= 3) { update(ev); return }
    selection.value = new Set()
  }
  surface.onlostpointercapture = ev => {
    if (ev.pointerId !== e.pointerId) return
    marquee.value = undefined
    surface.onpointermove = surface.onpointerup = surface.onlostpointercapture = null
  }
}
function dragGroup(e: PointerEvent, members: Step[]) {
  if (!props.movable || e.button !== 0 || !e.isPrimary) return
  const first = members[0]
  if (!first) return
  selection.value = new Set(members.map(node => node.id))
  drag(e,first)
}
function drag(e:PointerEvent,n:Step){
  if(!props.movable || e.button!==0 || !e.isPrimary)return
  selectCard(n)
  const handle=e.currentTarget as HTMLElement
  handle.setPointerCapture(e.pointerId)
  const members = selection.value?.has(n.id) ? props.board.nodes.filter(item => selection.value!.has(item.id)) : [n]
  const origins = members.map(node => ({node,x:node.x,y:node.y}))
  const minX = Math.min(...origins.map(p => p.x)), minY = Math.min(...origins.map(p => p.y))
  let moved=false
  handle.onpointermove=ev=>{
    if (ev.pointerId !== e.pointerId || !props.movable) return
    const shift=(v:number,min:number)=>Math.max(20-min,pref.snap && v ? Math.round((min+v)/18)*18-min:v)
    const dx=shift(ev.clientX-e.clientX,minX),dy=shift(ev.clientY-e.clientY,minY)
    if(!moved && !dx && !dy)return
    if(!moved){if(!props.locked)emit('beforeEdit');moved=true}
    for (const p of origins) { p.node.x=p.x+dx; p.node.y=p.y+dy }
  }
  handle.onpointerup=handle.onpointermove
  handle.onlostpointercapture=()=>{handle.onpointerup=handle.onpointermove=handle.onlostpointercapture=null}
}
</script>
<template><div ref="canvas" class="canvas"><div class="viewport"><div ref="world" class="world" :class="pref.background" @contextmenu="frameMenu" :style="{minWidth:Math.max(850,...board.nodes.map(n=>n.x+320))+'px',minHeight:Math.max(620,...board.nodes.map(n=>n.y+265))+'px'}" @pointerdown.self="startSelection" @mousedown.self="$event.detail > 1 && $event.preventDefault()" @dblclick.self="open(undefined,false,$event)">
<div v-for="frame in groupFrames" :key="frame.id" class="group-frame" @pointerdown="dragGroup($event,frame.members)" @dblclick="open(undefined,false,$event)" aria-hidden="true" :style="{left:frame.left+'px',top:frame.top+'px',width:frame.width+'px',height:frame.height+'px'}"/>
<div v-if="selectionFrame" class="selection-frame" aria-hidden="true"
  :style="{left:selectionFrame.left+'px',top:selectionFrame.top+'px',width:selectionFrame.width+'px',height:selectionFrame.height+'px'}"/>
<button v-if="groupButton && !marquee" type="button" class="group-button" :style="groupButton" @click="toggleGroup">{{canUngroup ? '解组' : '打组'}}</button>
<svg aria-hidden="true"><path v-for="(d,i) in lines" :key="i" :d="d"/><path v-if="pendingLink || preview" class="link-preview" :d="pendingLink?.path || preview"/><circle v-if="pendingLink" :cx="pendingLink.end.x" :cy="pendingLink.end.y" r="4" fill="#8acaff"/></svg>
<div v-if="marquee" class="marquee" :style="{left:marquee.left+'px',top:marquee.top+'px',width:marquee.width+'px',height:marquee.height+'px'}"/>
<small v-if="readonly && !board.nodes.length" class="start">当前画布暂无节点</small>
<button v-else-if="!board.nodes.length" class="start" @click="open()">＋ 添加原始素材<br/><small>也可以双击画布开始</small></button>
<article v-measure-card v-for="n in board.nodes" :id="'step-'+n.id" :key="n.id" :data-step="n.id" :class="{active:selection ? selection.has(n.id) : selected===n.id, compatible:dropTarget?.id===n.id}" :style="{left:n.x+'px',top:n.y+'px'}" tabindex="0" @contextmenu.prevent.stop="actions(n,$event.clientX,$event.clientY)" @keydown.shift.f10.prevent="keyboardMenu($event,n)" @click="selectCard(n)" @dblclick.stop="openMaterial(n)" @keydown.enter.self.prevent="openMaterial(n)">
<header class="node-header" @pointerdown="drag($event,n)">
  <span>{{labels[n.kind]}}<small v-if="activeIds.has(n.id)"> · 执行中</small></span>
  <button v-if="!readonly && output(n)[0]?.url" class="remove-image" type="button" :disabled="locked" :aria-label="'删除'+labels[n.kind]+'中的图片'" title="移除这张图片"
    @pointerdown.stop @dblclick.stop @click.stop="emit('removeImage',n)"><Trash2 :size="15" aria-hidden="true"/></button>
</header>
<img v-if="output(n)[0]?.url" :src="output(n)[0].url" alt="节点结果" title="双击预览素材"/><p v-else class="node-text" tabindex="0" :aria-label="labels[n.kind]+'内容'">{{output(n)[0]?.text || (n.kind==='image'?'双击上传图片':'右键选择操作')}}</p>
<button v-if="!readonly" @dblclick.stop class="port left" :disabled="locked" @pointerdown.stop="startLink($event,n,true)" @pointermove="moveLink" @pointerup.stop="finishLink" @lostpointercapture="gesture?.id===$event.pointerId && resetGesture()" @pointercancel="resetGesture" aria-label="添加上游节点" @click.stop="$event.detail===0 && open(n,true)">＋</button>
<button v-if="!readonly" @dblclick.stop class="port right" :disabled="locked" @pointerdown.stop="startLink($event,n,false)" @pointermove="moveLink" @pointerup.stop="finishLink" @lostpointercapture="gesture?.id===$event.pointerId && resetGesture()" @pointercancel="resetGesture" aria-label="添加下游节点" @click.stop="$event.detail===0 && open(n,false)">＋</button></article>
</div></div>
<div v-if="menu" class="shade" :class="{placed:menuPoint}" @click.self="closeMenu" @keydown.esc="closeMenu"><section class="add" :style="menuPoint ? {left:'clamp(0px,'+menuPoint.x+'px '+(before?' - var(--w) - 8px':' + 8px')+',100% - var(--w))',top:'clamp(0px,'+menuPoint.y+'px + 8px,100% - min(440px,100%))'} : undefined"><header>添加节点 <button aria-label="关闭" @click="closeMenu">×</button></header><div class="menu"><button v-for="k in kinds" :key="k" @click="add(k)"><component :is="icons[k]" :size="16"/>{{k==='text'?'文本（提示词）':k==='image'?'图片（原始图片）':labels[k]}}</button></div></section></div></div></template>
<style scoped>
.selection-frame{position:absolute;box-sizing:border-box;pointer-events:none;border:1px dashed #ffffff80;border-radius:14px;background:#ffffff0d}
.group-frame:active{cursor:grabbing}.group-frame{position:absolute;box-sizing:border-box;cursor:grab;touch-action:none;border:1px dashed #998fbb;border-radius:14px;background:#a99bff0a}
.group-button{position:absolute;z-index:2;transform:translateX(-50%);border:1px solid #706a87;border-radius:6px;background:#33343d;color:#eeedf4;padding:4px 12px;cursor:pointer}
.marquee{position:absolute;z-index:1;pointer-events:none;box-sizing:border-box;border:1px dashed #ffffff80;background:#ffffff12}
.world.grid{background-image:linear-gradient(#ffffff12 1px,transparent 1px),linear-gradient(90deg,#ffffff12 1px,transparent 1px)}.world.plain{background-image:none}.world{user-select:none}.node-text{user-select:text}
.add{user-select:none}
.port{touch-action:none;user-select:none}.link-preview{stroke:#8acaff;stroke-width:3;filter:drop-shadow(0 0 4px #58abff)}.shade.placed{background:transparent}.placed .add{--w:min(210px,100%);position:absolute;width:var(--w);max-height:min(440px,100%);overflow:auto;box-sizing:border-box;box-shadow:0 6px 24px #0006}
.canvas{position:relative;height:100%}.shade{position:absolute;inset:0;background:#0005;display:grid;place-items:center;z-index:2}.add{padding:16px;background:#303037;color:white;border-radius:12px;width:min(210px,90%)}.add header{display:flex;justify-content:space-between;margin-bottom:12px}.add header button{background:none;border:0;color:white;cursor:pointer}
.viewport{overflow:auto;min-width:0;height:100%;border-radius:12px;background:#22232a}.world{position:relative;background-image:radial-gradient(#4a4954 1px,transparent 1px);background-size:18px 18px;height:100%}svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}path{fill:none;stroke:#a49bd5;stroke-width:2}article,.start{position:absolute;color:#eeedf4;background:#32333b;border:1px solid #555563;border-radius:12px}article{min-height:86px;width:220px;box-sizing:border-box;padding:12px;cursor:pointer}article.active{outline:2px solid #b1a3f6}article header{cursor:grab;touch-action:none;font-weight:650;font-size:14px}
.node-header{display:flex;align-items:center;justify-content:space-between;gap:8px}
.remove-image{display:grid;place-items:center;width:26px;height:26px;padding:0;border:0;border-radius:5px;background:transparent;color:#cecad9;cursor:pointer}
.remove-image:hover:enabled,.remove-image:focus-visible{color:#ffabb5;background:#503942}
.remove-image:disabled{opacity:.4;cursor:default}
.remove-image svg{position:static;width:15px;height:15px}
.remove-image :deep(path){stroke:currentColor}
.node-text {
  margin: 10px 0 0;
  max-height: 9em;
  overflow: auto;
  overscroll-behavior-y: contain;
  scrollbar-color: #9794a8 #292930;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-size: 13px;
  line-height: 1.5;
  color: #cfced6;
}
.node-text:focus-visible { outline: 2px solid #b1a3f6; outline-offset: 2px; }
article img{margin-top:10px;width:100%;height:105px;object-fit:contain}.port{position:absolute;top:50px;border-radius:50%;width:24px;height:24px;background:#42424d;color:white;border:1px solid #888;cursor:pointer}.left{left:-14px}.right{right:-14px}.start{left:80px;top:75px;padding:22px;cursor:pointer}.start small{color:#ccc}.menu{display:grid;gap:1px}.menu button{display:flex;align-items:center;gap:12px;padding:7px 8px;border:0;border-radius:5px;background:transparent;color:inherit;text-align:left;cursor:pointer;font:inherit}.menu button:hover,.menu button:focus-visible{background:#45454c}.menu button svg{position:static;width:16px;height:16px}.menu button :deep(path){stroke:currentColor}.compatible{outline:2px solid #8acaff}.add{max-height:100%;overflow:auto;box-sizing:border-box}
</style>
