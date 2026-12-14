<script setup lang="ts">
import { onMounted,ref,computed } from 'vue'
import { ElMessage,ElMessageBox } from 'element-plus'
import { http } from '../../shared/api/http'
import { me,date,errorText,orderReset } from './preferences'
const props=defineProps<{tab:string}>()
interface User {id:string;account:string;nickname:string;status:string;locked:boolean;administrator:boolean;review:boolean;publish:boolean;protectedUser:boolean;lastLogin:string}
interface Task {mode:string;total:number;success:number;failed:number;seconds:number|null}
interface StorageRow {category:string;amount:number;bytes:number}
const users=ref<User[]>([]),keyword=ref(''),editing=ref<User>(),busy=ref(false),error=ref('')
const editingOpen=computed({get:()=>!!editing.value,set:v=>{if(!v)editing.value=undefined}})
const results=computed(()=>users.value.filter(u=>(u.account+' '+u.nickname).toLowerCase().includes(keyword.value.trim().toLowerCase())))
const storage=ref<StorageRow[]>([])
const total=computed(()=>storage.value.reduce((s,i)=>s+Number(i.bytes),0))
const services=ref<{healthy:boolean;models?:{image:string;vision:string;copy:string;calls?:Record<string,number>};tasks:Task[]}>()
const names:Record<string,string>={TEXT_ONLY:'宣传文案',IMAGE_ONLY:'商品图',REMIX:'参考样式',WATERMARK:'去除水印',RETOUCH:'产品精修',CUTOUT:'智能抠图'}
function bytes(n:number){
  return n>=1073741824?(n/1073741824).toFixed(2)+' GB':n>=1048576?(n/1048576).toFixed(1)+' MB':Math.ceil(n/1024)+' KB'
}
async function load(){
  busy.value=true;error.value=''
  try{
    if(props.tab==='users')users.value=(await http.get('/v1/settings/admin/users')).data
    if(props.tab==='services')services.value=(await http.get('/v1/settings/admin/services')).data
    if(props.tab==='storage')storage.value=(await http.get('/v1/settings/storage')).data
  }catch(e){error.value=errorText(e)}finally{busy.value=false}
}
async function update(){
  const u=editing.value
  if(!u)return
  try{await ElMessageBox.confirm('确认更新「'+u.account+'」的状态和权限？禁用账号会同时终止其登录会话。','更新用户权限')}catch{return}
  busy.value=true
  try{
    await http.put('/v1/settings/admin/users/'+encodeURIComponent(u.id),{enabled:u.status==='ACTIVE',administrator:u.administrator,review:u.review,publish:u.publish})
    editing.value=undefined
    ElMessage.success('用户权限已更新')
    await load()
  }catch(e){ElMessage.error(errorText(e))}finally{busy.value=false}
}
async function clear(){
  try{await ElMessageBox.confirm('清除本账号在此浏览器保存的菜单顺序和侧栏布局缓存？已同步的偏好、登录状态和素材会保留。','清理本地缓存')}catch{return}
  try{
    localStorage.removeItem('studio.sidebar.v1:'+me.account)
    orderReset.value++
    ElMessage.success('侧栏布局缓存已清理')
  }catch{ElMessage.error('浏览器禁止访问本地存储')}
}
onMounted(load)
</script>
<template>
<p v-if="error" role="alert">{{error}} <button class="minor" @click="load">重试</button></p>
<p v-else-if="busy">正在读取…</p>
<template v-else-if="tab==='storage'">
  <div class="stat"><small>共享素材库 · 有效文件合计</small><strong>{{bytes(total)}}</strong></div>
  <div v-for="s in storage" :key="s.category" class="field">
    <div>{{s.category}} · {{s.amount}} 个 · {{bytes(s.bytes)}}</div><progress :value="s.bytes" :max="total||1"></progress>
  </div>
  <p>按素材记录统计，已排除已删除的文件。进度条表示各类素材占比。</p>
  <h3>当前浏览器</h3><div class="line">菜单排序与侧栏布局缓存<button class="minor" @click="clear">清理缓存</button></div>
</template>
<template v-else-if="tab==='users'">
  <label class="field">查找用户<input v-model="keyword" type="search" placeholder="账号或昵称"></label>
  <div class="line" v-for="u in results" :key="u.id">
    <div><strong>{{u.nickname||u.account}}</strong><small>{{u.account}} · {{u.administrator?'管理员':'普通用户'}} · {{u.status!=='ACTIVE'?'已禁用':u.locked?'已锁定':'正常'}}</small><small>最近登录 {{date(u.lastLogin)}}</small></div>
    <button class="minor" :disabled="u.protectedUser" @click="editing={...u}">{{u.protectedUser?'受保护':'编辑权限'}}</button>
  </div>
  <p v-if="!results.length">未找到匹配账号</p>
  <el-dialog v-if="editing" v-model="editingOpen" :title="editing.account+' · 账号权限'" width="min(460px,94vw)" append-to-body>
    <div class="settings">
      <label class="line">启用账号<input type="checkbox" v-model="editing.status" true-value="ACTIVE" false-value="DISABLED"></label>
      <label class="line">系统管理员<input type="checkbox" v-model="editing.administrator"></label>
      <template v-if="!editing.administrator">
        <label class="line">知识库审核<input type="checkbox" v-model="editing.review"></label>
        <label class="line">知识库发布<input type="checkbox" v-model="editing.publish"></label>
      </template><p v-else>管理员拥有知识审核、发布、用户管理及全部工作流访问权限。</p>
      <div class="actions"><button class="minor" @click="editing=undefined">取消</button><button class="primary" @click="update">保存修改</button></div>
    </div>
  </el-dialog>
</template>
<template v-else-if="tab==='services'&&services">
  <div class="line"><strong>服务状态</strong><button class="minor" @click="load">重新检测</button></div>
  <div class="line">Java 业务服务与 MySQL<span>连接正常</span></div>
  <div class="line">AI 编排服务<span>{{services.healthy?'连接正常':'暂不可用'}}</span></div>
  <div class="line">文案模型<span>{{services.models?.copy||(services.models?'未配置':'未获取')}}</span></div>
  <div class="line">图片模型<span>{{services.models?.image||'未获取'}}</span></div>
  <div class="line">视觉模型<span>{{services.models?.vision||'未获取'}}</span></div>
  <template v-if="services.models?.calls">
    <h3>本次 AI 进程启动以来的模型调用</h3>
    <div class="line">请求次数（含失败）<span>文案 {{services.models.calls.copy}} · 图片 {{services.models.calls.image}} · 视觉 {{services.models.calls.vision}}</span></div>
  </template>
  <h3>近 30 天 · 生成任务统计</h3>
  <p>按保留的任务记录统计，耗时包含排队时间。批量任务与模型实际调用次数可能不同。</p>
  <div class="line" v-for="t in services.tasks" :key="t.mode">
    <b>{{names[t.mode]||t.mode}}</b><span>{{t.total}} 次 · 成功 {{t.success}} · 失败 {{t.failed}} · 平均 {{t.seconds===null?'—':t.seconds+' 秒'}}</span>
  </div>
  <p v-if="!services.tasks.length">近 30 天暂无任务</p>
</template>
<template v-else-if="tab==='about'">
  <div class="identity"><b>✦</b><div><strong>灵感设计室</strong><p>AI 营销工作台 · v0.1.0</p></div></div>
  <div class="line">前端<span>Vue 3 · TypeScript · Element Plus</span></div>
  <div class="line">业务与数据<span>Spring Boot · MySQL</span></div>
  <div class="line">AI 编排<span>FastAPI · LangGraph</span></div>
  <div class="actions"><router-link to="/legal/terms" target="_blank">用户协议 ↗</router-link><router-link to="/legal/privacy" target="_blank">隐私政策 ↗</router-link></div>
</template>
</template>
