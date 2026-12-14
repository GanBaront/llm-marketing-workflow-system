<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { BookOpen, ChevronDown, ChevronRight, CircleHelp, FileImage, LayoutDashboard, GitBranch,
  GripVertical, Package, PanelLeftClose, PanelLeftOpen, Settings2, ShieldCheck, Sparkles, Store, Workflow } from 'lucide-vue-next'
import { studioTools, toolPath } from '../../features/studio/tools'
import { me, pref, ready, orderReset } from '../../features/settings/preferences'
import { useMenuSort } from './useMenuSort'

const props=defineProps<{account:string}>()
const groups=[
  {id:'work',title:'工作空间',items:[
    {title:'创作工作流',path:'/workflows',icon:GitBranch},
    {title:'AI 内容生成',path:'/generation',icon:Sparkles},
    {title:'数据概览',path:'/dashboard',icon:LayoutDashboard},
    {title:'任务中心',path:'/tasks',icon:Workflow},
  ]},
  {id:'manage',title:'内容管理',items:[
    {title:'商品管理',path:'/products',icon:Package},
    {title:'品牌管理',path:'/brands',icon:Store},
    {title:'类别知识库',path:'/knowledge',icon:BookOpen},
    {title:'素材管理',path:'/materials',icon:FileImage},
    {title:'审核管理',path:'/reviews',icon:ShieldCheck},
  ]},
  {id:'tools',title:'AI 内容生成',items:studioTools.map(tool=>({...tool,path:toolPath(tool)}))},
]
const route=useRoute()
const ai=computed(()=>route.path==='/generation'||route.path.startsWith('/generation/'))
const current=computed(()=>route.path==='/generation'?'/generation/copy':route.path)
const open=ref(ai.value), floating=ref(false), resizing=ref(false)
const small=matchMedia('(max-width:680px)')
const mobile=ref(small.matches), compact=ref(false), width=ref(242)
const collapsed=computed(()=>mobile.value||compact.value)
const nav=ref<HTMLElement>(),popup=ref<HTMLElement>()
const flyTop=ref(0)
const order=ref<Record<string,string[]>>({})
const key=computed(()=>'studio.sidebar.v1:'+props.account)
watch(orderReset,()=>{try{localStorage.removeItem(key.value)}catch{/* private browsing */}})
watch([key,orderReset],()=>{
  let saved: {width:number;compact:boolean;order:Record<string,string[]>}|undefined
  try { saved=JSON.parse(localStorage.getItem(key.value)||'{}') } catch { /* private browsing */ }
  width.value=saved && Number.isFinite(saved.width)?Math.max(208,Math.min(360,saved.width)):242
  compact.value=saved?.compact===true
  order.value=Object.fromEntries(groups.map(g=>{
    const defaults=g.items.map(i=>i.path)
    const paths=saved?.order?.[g.id]
    const valid=Array.isArray(paths)?paths.filter((p:string)=>defaults.includes(p)):[]
    return [g.id,[...new Set([...valid,...defaults])]]
  }))
  if(ready.value){width.value=pref.width;compact.value=pref.fold}

},{immediate:true})
watch(()=>[pref.width,pref.fold],()=>{width.value=pref.width;compact.value=pref.fold})
function save(){
  if(ready.value){pref.fold=compact.value;pref.width=width.value}
  try { localStorage.setItem(key.value,JSON.stringify({width:width.value,compact:compact.value,order:order.value})) } catch { /* session only */ }
}
const menus=computed(()=>groups.map(g=>({...g,items:order.value[g.id].map(p=>g.items.find(i=>i.path===p)!)})))
const {start,dragging}=useMenuSort((group,from,to)=>reorder(group,from,to))
function reorder(id:string,from:number,to:number){
  const items=order.value[id]
  if(to<0||to>=items.length)return
  items.splice(to,0,items.splice(from,1)[0])
  save()
  nextTick(measure)
}
function keyboard(e:KeyboardEvent,id:string,index:number){
  if(!e.altKey||!['ArrowUp','ArrowDown'].includes(e.key))return
  e.preventDefault()
  reorder(id,index,index+(e.key==='ArrowUp'?-1:1))
}
const marker=ref({opacity:0,transform:'translateY(0)',height:'40px'})
function measure(){
  const frame=nav.value
  if(!frame||dragging.value)return
  const active=frame.querySelector<HTMLElement>('[data-current="true"]')
  if(!active){marker.value.opacity=0;return}
  const box=active.getBoundingClientRect()
  const y=box.top-frame.getBoundingClientRect().top+frame.scrollTop
  marker.value={opacity:1,transform:'translateY('+y+'px)',height:box.height+'px'}
}
function place(){
  const anchor=nav.value?.querySelector('.ai-trigger')
  if(!floating.value||!anchor)return
  const h=popup.value?.offsetHeight??300
  flyTop.value=Math.max(8,Math.min(anchor.getBoundingClientRect().top,innerHeight-h-8))
}
function toggleAi(){
  if(collapsed.value){
    floating.value=!floating.value
    nextTick(()=>{place();popup.value?.querySelector('a')?.focus({preventScroll:true})})
  }else open.value=!open.value
}
function toggle(){
  compact.value=!compact.value
  save()
}
function outside(e:Event){
  const target=e.target as Element
  if(!popup.value?.contains(target)&&!target.closest('.ai-trigger'))floating.value=false
}
function escape(e:KeyboardEvent){
  if(e.key==='Escape'&&floating.value){
    floating.value=false
    nav.value?.querySelector<HTMLElement>('.ai-trigger')?.focus()
  }
}
function resize(){
  mobile.value=small.matches
  place()
}
function setWidth(value:number){
  width.value=Math.min(360,Math.max(208,value))
}
function stretch(e:PointerEvent){
  if(e.button!==0||!e.isPrimary)return
  const handle=e.currentTarget as HTMLElement
  handle.setPointerCapture(e.pointerId)
  resizing.value=true
  const initial=width.value
  handle.onpointermove=ev=>setWidth(initial+ev.clientX-e.clientX)
  handle.onlostpointercapture=()=>{
    resizing.value=false
    handle.onpointermove=handle.onlostpointercapture=null
    save()
  }
}
watch(()=>route.path,()=>{
  floating.value=false
  if(ai.value)open.value=true
})
watch(collapsed,()=>{floating.value=false})
watch([current,collapsed,open,dragging,menus],measure,{flush:'post'})
const observer=new ResizeObserver(measure)
onMounted(()=>{
  window.addEventListener('resize',resize)
  document.addEventListener('pointerdown',outside)
  document.addEventListener('focusin',outside)
  document.addEventListener('keydown',escape)
  nav.value!.querySelectorAll('.accordion,.heading,.workspace').forEach(el=>observer.observe(el))
  measure()
})
onBeforeUnmount(()=>{
  observer.disconnect()
  window.removeEventListener('resize',resize)
  document.removeEventListener('pointerdown',outside)
  document.removeEventListener('focusin',outside)
  document.removeEventListener('keydown',escape)
})
</script>

<template>
<aside class="rail sidebar" :class="{collapsed,resizing,dragging,light:pref.lightRail}" :style="{'--width':width+'px'}"
  @dragstart.prevent @click.capture="dragging && ($event.preventDefault(),$event.stopPropagation())">
  <div class="brand">
    <span class="logo" title="灵感设计室"><Sparkles :size="20"/></span>
    <span class="copy"><strong>灵感设计室</strong><small>AI 营销工作台</small></span>
    <button v-if="!mobile" class="fold" :title="collapsed?'展开侧边栏':'收起侧边栏'" :aria-expanded="!collapsed" @click="toggle">
      <component :is="collapsed?PanelLeftOpen:PanelLeftClose" :size="17"/>
    </button>
  </div>
  <nav ref="nav" aria-label="主导航" data-scroll @scroll="place">
    <div class="marker" :style="marker"/>
    <router-link class="workspace" to="/workspace" :data-current="current==='/workspace'" :title="account+' 的工作空间'">
      <img v-if="me.avatar" class="avatar" :src="me.avatar" alt=""/><span v-else class="avatar">{{(me.nickname||account).slice(0,1).toUpperCase()}}</span>
      <span class="copy"><strong>{{me.nickname||account}} 的工作空间</strong><small>个人版</small></span>
      <ChevronRight class="copy" :size="15"/>
    </router-link>
    <section v-for="g in menus.slice(0,2)" :key="g.id">
      <div class="heading"><span class="copy">{{g.title}}</span></div>
      <div class="items">
        <div v-for="(item,i) in g.items" :key="item.path" class="slot"
          @pointerdown.stop="start($event,g.id,i)" @keydown.stop="keyboard($event,g.id,i)">
          <button v-if="item.path==='/generation'" class="row ai-trigger" :aria-expanded="collapsed?floating:open"
            :aria-label="item.title" :title="item.title" :data-current="ai&&(collapsed||!open)"
            :class="{parent:ai||floating}" @click="toggleAi">
            <Sparkles :size="18"/><span class="copy">{{item.title}}</span>
            <ChevronDown class="caret" :class="{rotated:open}" :size="15"/><GripVertical class="grip" :size="16"/>
          </button>
          <router-link v-else class="row" :to="item.path" :data-current="current===item.path||current.startsWith(item.path+'/')"
            :aria-label="item.title" :title="item.title">
            <component :is="item.icon" :size="18"/><span class="copy">{{item.title}}</span><GripVertical class="grip" :size="16"/>
          </router-link>
          <div v-if="item.path==='/generation'" class="accordion" :class="{expanded:open&&!collapsed}" :inert="!open||collapsed">
            <div class="clip">
              <div class="sublist items">
                <div v-for="(tool,j) in menus[2].items" :key="tool.path" class="slot"
                  @pointerdown.stop="start($event,'tools',j)" @keydown.stop="keyboard($event,'tools',j)">
                  <router-link class="row child" :to="tool.path" :style="{'--n':j}" :data-current="open&&!collapsed&&current===tool.path">
                    <component :is="tool.icon" :size="16"/>{{tool.title}}<GripVertical class="grip" :size="16"/>
                  </router-link>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  </nav>
  <footer>
    <router-link class="row" to="/settings" title="系统设置" :class="{parent:route.path==='/settings'}"><Settings2 :size="18"/><span class="copy">系统设置</span></router-link>
    <div class="help" title="使用指南"><CircleHelp :size="17"/><span class="copy">帮助与支持<small>拖动菜单排序 · 拖动右边缘调宽</small></span></div>
  </footer>
  <div v-if="!collapsed" class="edge" role="separator" tabindex="0" aria-label="侧边栏宽度" title="拖动调整宽度，双击恢复默认"
    aria-orientation="vertical" :aria-valuenow="width" aria-valuemin="208" aria-valuemax="360"
    @pointerdown.prevent="stretch" @dblclick="width=242;save()" @keydown.left.prevent="setWidth(width-12);save()" @keydown.right.prevent="setWidth(width+12);save()"/>
  <Transition name="fly">
    <div v-if="floating" ref="popup" class="popup" :style="{top:flyTop+'px'}" data-scroll>
      <strong>AI 内容生成</strong>
      <div class="items">
        <div v-for="(tool,j) in menus[2].items" :key="tool.path" class="slot"
          @pointerdown.stop="start($event,'tools',j)" @keydown="keyboard($event,'tools',j)">
          <router-link class="row" :to="tool.path" :data-current="current===tool.path" @click="floating=false">
            <component :is="tool.icon" :size="17"/>{{tool.title}}<GripVertical class="grip" :size="16"/>
          </router-link>
        </div>
      </div>
    </div>
  </Transition>
</aside>
</template>
<style scoped src="./sidebar.css"></style>
