<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Bell, CheckCheck, Settings2, ArrowLeft, CircleAlert, CircleCheck, Clock3 } from 'lucide-vue-next'
import { ElMessage, ElNotification, ElPopover } from 'element-plus'
import { http } from '../api/http'

import { types } from '../../features/settings/noticeTypes'
import { canPopup } from '../../features/settings/preferences'
interface Notice {id:number; kind:string; title:string; body:string; target:string; urgent:boolean; time:number; unread:boolean}
interface Page {items:Notice[]; latest:number; unread:number; muted:string[]}
const router=useRouter(), api='/v1/notifications'
const visible=ref(false), settings=ref(false), busy=ref(false), failed=ref(false)
const unread=ref(false), kind=ref(''), before=ref(0), stack=ref<number[]>([])
const loaded=ref(false)
const data=ref<Page>({items:[],latest:0,unread:0,muted:[]})
let timer:number, seq=0, last:number|undefined, alive=true
const now=ref(Date.now())
function age(time:number) {
  const minutes=Math.floor((now.value-time)/60000)
  if(minutes<1)return '刚刚'
  if(minutes<60)return minutes+' 分钟前'
  if(minutes<1440)return Math.floor(minutes/60)+' 小时前'
  return new Date(time).toLocaleDateString('zh-CN')
}
async function refresh() {
  const token=++seq
  try {
    const page=await http.get<Page>(api,{params:{before:before.value,kind:kind.value,unread:unread.value}})
    if(token!==seq || !alive)return
    data.value=page.data
    loaded.value=true
    failed.value=false
    now.value=Date.now()
    if(!before.value && !kind.value) {
      const alerts=page.data.items.filter(n=>n.unread && n.urgent && last!==undefined && n.id>last)
      last=page.data.latest
      const n=alerts[0]
      if(n&&canPopup())ElNotification({title:n.title,message:n.body+(alerts.length>1?'（另有 '+(alerts.length-1)+' 条提醒）':''),
        type:'warning',onClick:()=>void visit(n)})
    }
  } catch { if(token===seq)failed.value=true }
}
function first() {
  before.value=0
  stack.value=[]
  void refresh()
}
function next(back=false) {
  if(back) before.value=stack.value.pop()??0
  else {
    stack.value.push(before.value)
    before.value=data.value.items.at(-1)?.id??0
  }
  void refresh()
}
async function update(path:string,body?:unknown) {
  busy.value=true
  try { await http.put(api+path,body); await refresh() }
  catch { ElMessage.error('消息状态更新失败，请稍后重试') }
  finally { busy.value=false }
}
async function visit(n:Notice) {
  if(!alive)return
  if(n.unread)await update('/read?id='+n.id)
  visible.value=false
  if(n.target.startsWith('/') && !n.target.startsWith('//')) await router.push(n.target)
}
function close() {
  settings.value=false
  kind.value=''
  unread.value=false
  first()
}
onMounted(()=>{
  void refresh()
  timer=window.setInterval(()=>{if(!busy.value) void refresh()},5000)
})
onBeforeUnmount(()=>{alive=false;clearInterval(timer)})
</script>

<template>
<ElPopover v-model:visible="visible" trigger="click" placement="bottom-end" :width="390"
  :popper-style="{padding:'0',maxWidth:'calc(100vw - 24px)',borderRadius:'14px'}" @show="refresh" @hide="close">
  <template #reference>
    <button class="notice-bell" :aria-label="'通知，'+data.unread+' 条未读'" :aria-expanded="visible">
      <Bell :size="19"/><b v-if="data.unread">{{data.unread>99?'99+':data.unread}}</b>
    </button>
  </template>
  <section class="inbox" @keydown.esc="visible=false">
    <header>
      <button v-if="settings" aria-label="返回消息" @click="settings=false"><ArrowLeft :size="17"/></button>
      <strong>{{settings?'提醒偏好':'消息通知'}}</strong>
      <template v-if="!settings">
        <button :disabled="busy||!data.unread" @click="update('/read?all=true&id='+data.latest)"><CheckCheck :size="15"/>全部已读</button>
        <button aria-label="提醒偏好" title="提醒偏好" @click="settings=true"><Settings2 :size="17"/></button>
      </template>
    </header>
    <button v-if="failed" class="retry" @click="refresh">暂时无法获取消息，点击重试</button>
    <div v-if="settings" class="scroll">
      <label v-for="(name,key) in types" :key="key">{{name}}
        <input type="checkbox" :checked="!data.muted.includes(key)" :disabled="busy"
          @change="update('/preference',{kind:key,muted:data.muted.includes(key)})">
      </label>
    </div>
    <template v-else>
      <nav><button :class="{chosen:!unread}" @click="unread=false;first()">全部</button>
        <button :class="{chosen:unread}" @click="unread=true;first()">未读 {{data.unread}}</button>
        <select v-model="kind" aria-label="按消息类型筛选" @change="first">
          <option value="">全部类型</option><option v-for="(name,key) in types" :key="key" :value="key">{{name}}</option>
        </select>
      </nav>
      <div :key="before+kind+unread" class="scroll">
        <button v-for="n in data.items" :key="n.id" class="entry" :class="{fresh:n.unread}" @click="visit(n)">
          <component :is="n.urgent?CircleAlert:['PENDING','START','END','FACT','KNOW_PENDING'].includes(n.kind)?Clock3:CircleCheck"
            :size="18" :color="n.urgent?'#d35e3c':'#6558f5'"/>
          <span><strong>{{n.title}}</strong><small>{{n.body}}</small></span><time>{{age(n.time)}}</time>
        </button>
        <p v-if="!failed&&!loaded">正在加载…</p>
        <p v-else-if="!failed&&!data.items.length">{{unread?'暂无未读消息':'暂无消息'}}</p>
      </div>
      <footer v-if="before||data.items.length===30"><button v-if="before" @click="next(true)">上一页</button>
        <button v-if="data.items.length===30" @click="next()">更早消息</button></footer>
    </template>
  </section>
</ElPopover>
</template>

<style scoped>
.notice-bell,.inbox button{border:0;background:none;cursor:pointer;display:flex;align-items:center;gap:5px;color:#636e85;font:inherit}
.notice-bell{position:relative;width:36px;height:36px;justify-content:center;border-radius:10px}
.notice-bell b{position:absolute;left:19px;top:-1px;background:#e84c5a;color:white;border:2px solid white;border-radius:12px;font:600 10px/16px Arial;min-width:16px;padding:0 3px}
.inbox{font-size:13px;color:#263147;overflow:hidden;border-radius:14px}
header,nav,footer,label{display:flex;align-items:center;padding:14px 16px;gap:10px}
header strong{margin-right:auto;font-size:16px}
nav{padding-top:0;border-bottom:1px solid #edf0f5}
select{margin-left:auto;max-width:46%;background:white;color:#555f79;border:1px solid #e0e4ef;border-radius:6px;padding:5px}
.inbox button:disabled{opacity:.5;cursor:default}
.inbox button:hover:not(:disabled),.notice-bell:hover,.inbox .chosen{color:#5849e6;background:#f4f3ff}
nav button{padding:5px 9px;border-radius:6px}
.scroll{max-height:min(440px,55vh);overflow:auto}
label{padding-block:9px;justify-content:space-between;cursor:pointer}
input{accent-color:#6558f5}
.inbox .entry{width:100%;text-align:left;align-items:flex-start;padding:15px 16px;gap:10px;border-bottom:1px solid #f1f3f8}
.entry span{flex:1;overflow-wrap:anywhere}
.entry strong{font-weight:500}
.entry small{display:block;font-size:12px;line-height:1.55;margin-top:4px;color:#758099}
.entry time{font-size:11px;color:#828ba0}
.inbox .fresh{color:#20283d;background:#fafaff}
.fresh strong{font-weight:650}
.fresh time:after{content:'';display:inline-block;width:6px;height:6px;border-radius:50%;margin-left:6px;background:#6558f5}
p{text-align:center;padding:36px;color:#8993a9}
footer{justify-content:center}
.inbox .retry{padding:12px;color:#ad5323}
</style>
