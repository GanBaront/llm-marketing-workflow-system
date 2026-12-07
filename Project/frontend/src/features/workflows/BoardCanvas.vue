<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { Type, Image as Picture, Tags, Scissors, Wallpaper, Images, PenLine, WandSparkles, Eraser, Copy } from 'lucide-vue-next'
import { addStep, dependencies, labels, output, type Board,type Kind,type Step } from './model'
const props=defineProps<{board:Board;selected?:string;locked:boolean}>()
const emit=defineEmits<{select:[Step];upload:[Step];actions:[Step,number,number]}>()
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
  emit('select',node)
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
  const blank=document.elementFromPoint(e.clientX,e.clientY)===world.value
  const target=dropTarget.value
  const path=preview.value
  resetGesture()
  if(props.locked)return
  if(g.moved && target){
    const [parent,child]=g.left?[target,g.node]:[g.node,target]
    child.parents.push(parent.id)
    emit('select',child)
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
  position.value=n?{x:n.x+(left?-295:295),y:n.y}:{x:e?.offsetX??80,y:e?.offsetY??70}
  menu.value=true
}
function add(k:Kind){
  if(props.locked){closeMenu();return}
  const n=addStep(props.board,k,position.value.x,position.value.y,anchor.value,before.value)
  closeMenu();emit('select',n)
  if(k==='image')emit('upload',n)
}
function keyboardMenu(e:KeyboardEvent,n:Step){
  const box=(e.currentTarget as HTMLElement).getBoundingClientRect()
  emit('actions',n,box.left+24,box.top+24)
}
function drag(e:PointerEvent,n:Step){
  if(props.locked || e.button!==0)return
  const handle=e.currentTarget as HTMLElement
  handle.setPointerCapture(e.pointerId)
  const x=n.x-e.clientX,y=n.y-e.clientY
  handle.onpointermove=ev=>{n.x=Math.max(20,x+ev.clientX);n.y=Math.max(20,y+ev.clientY)}
  handle.onlostpointercapture=()=>{handle.onpointermove=null}
}
</script>
<template><div ref="canvas" class="canvas"><div class="viewport"><div ref="world" class="world" :style="{minWidth:Math.max(850,...board.nodes.map(n=>n.x+320))+'px',minHeight:Math.max(620,...board.nodes.map(n=>n.y+265))+'px'}" @mousedown.self="$event.detail > 1 && $event.preventDefault()" @dblclick.self="open(undefined,false,$event)">
<svg aria-hidden="true"><path v-for="(d,i) in lines" :key="i" :d="d"/><path v-if="pendingLink || preview" class="link-preview" :d="pendingLink?.path || preview"/><circle v-if="pendingLink" :cx="pendingLink.end.x" :cy="pendingLink.end.y" r="4" fill="#8acaff"/></svg>
<button v-if="!board.nodes.length" class="start" @click="open()">＋ 添加原始素材<br/><small>也可以双击画布开始</small></button>
<article v-for="n in board.nodes" :id="'step-'+n.id" :key="n.id" :data-step="n.id" :class="{active:selected===n.id, compatible:dropTarget?.id===n.id}" :style="{left:n.x+'px',top:n.y+'px'}" tabindex="0" @contextmenu.prevent.stop="emit('actions',n,$event.clientX,$event.clientY)" @keydown.shift.f10.prevent="keyboardMenu($event,n)" @click="emit('select',n)" @dblclick.stop="n.kind==='image'&&!locked && emit('upload',n)">
<header @pointerdown="drag($event,n)">{{labels[n.kind]}}</header>
<img v-if="output(n)[0]?.url" :src="output(n)[0].url" alt="节点结果"/><p v-else>{{output(n)[0]?.text || (n.kind==='image'?'双击上传图片':'右键选择操作')}}</p>
<button class="port left" :disabled="locked" @pointerdown.stop="startLink($event,n,true)" @pointermove="moveLink" @pointerup.stop="finishLink" @lostpointercapture="gesture?.id===$event.pointerId && resetGesture()" @pointercancel="resetGesture" aria-label="添加上游节点" @click.stop="$event.detail===0 && open(n,true)">＋</button>
<button class="port right" :disabled="locked" @pointerdown.stop="startLink($event,n,false)" @pointermove="moveLink" @pointerup.stop="finishLink" @lostpointercapture="gesture?.id===$event.pointerId && resetGesture()" @pointercancel="resetGesture" aria-label="添加下游节点" @click.stop="$event.detail===0 && open(n,false)">＋</button></article>
</div></div>
<div v-if="menu" class="shade" :class="{placed:menuPoint}" @click.self="closeMenu" @keydown.esc="closeMenu"><section class="add" :style="menuPoint ? {left:'clamp(0px,'+menuPoint.x+'px '+(before?' - var(--w) - 8px':' + 8px')+',100% - var(--w))',top:'clamp(0px,'+menuPoint.y+'px + 8px,100% - min(440px,100%))'} : undefined"><header>添加节点 <button aria-label="关闭" @click="closeMenu">×</button></header><div class="menu"><button v-for="k in kinds" :key="k" @click="add(k)"><component :is="icons[k]" :size="16"/>{{k==='text'?'文本（提示词）':k==='image'?'图片（原始图片）':labels[k]}}</button></div></section></div></div></template>
<style scoped>
.add{user-select:none}
.port{touch-action:none;user-select:none}.link-preview{stroke:#8acaff;stroke-width:3;filter:drop-shadow(0 0 4px #58abff)}.shade.placed{background:transparent}.placed .add{--w:min(210px,100%);position:absolute;width:var(--w);max-height:min(440px,100%);overflow:auto;box-sizing:border-box;box-shadow:0 6px 24px #0006}
.canvas{position:relative}.shade{position:absolute;inset:0;background:#0005;display:grid;place-items:center;z-index:2}.add{padding:16px;background:#303037;color:white;border-radius:12px;width:min(210px,90%)}.add header{display:flex;justify-content:space-between;margin-bottom:12px}.add header button{background:none;border:0;color:white;cursor:pointer}
.viewport{overflow:auto;min-width:0;height:68vh;border-radius:12px;background:#22232a}.world{position:relative;background-image:radial-gradient(#4a4954 1px,transparent 1px);background-size:18px 18px;height:100%}svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}path{fill:none;stroke:#a49bd5;stroke-width:2}article,.start{position:absolute;color:#eeedf4;background:#32333b;border:1px solid #555563;border-radius:12px}article{width:220px;box-sizing:border-box;padding:12px;cursor:pointer}article.active{outline:2px solid #b1a3f6}article header{cursor:grab;touch-action:none;font-weight:650;font-size:14px}article p{font-size:13px;color:#cfced6;height:70px;overflow:hidden;white-space:pre-line}article img{margin-top:10px;width:100%;height:105px;object-fit:contain}.port{position:absolute;top:50px;border-radius:50%;width:24px;height:24px;background:#42424d;color:white;border:1px solid #888;cursor:pointer}.left{left:-14px}.right{right:-14px}.start{left:80px;top:75px;padding:22px;cursor:pointer}.start small{color:#ccc}.menu{display:grid;gap:1px}.menu button{display:flex;align-items:center;gap:12px;padding:7px 8px;border:0;border-radius:5px;background:transparent;color:inherit;text-align:left;cursor:pointer;font:inherit}.menu button:hover,.menu button:focus-visible{background:#45454c}.menu button svg{position:static;width:16px;height:16px}.menu button :deep(path){stroke:currentColor}.compatible{outline:2px solid #8acaff}.add{max-height:100%;overflow:auto;box-sizing:border-box}
</style>