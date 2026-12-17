<script setup lang="ts">
import { ref,computed,onMounted } from 'vue'
import { onBeforeRouteLeave,onBeforeRouteUpdate } from 'vue-router'
import { ElMessage,ElMessageBox } from 'element-plus'
import { http } from '../../shared/api/http'
import CredentialInput from '../auth/CredentialInput.vue'
import { passwordHint, strongPassword, validPassword } from '../auth/credentials'
import { date,errorText,me } from './preferences'
const props=defineProps<{tab:string}>()
const nickname=ref(me.nickname),avatar=ref(me.avatar),busy=ref(false),upload=ref<HTMLInputElement>()
const current=ref(''),replacement=ref(''),confirm=ref('')
const sessions=ref<{loginTime:string;expires:string;state:string}[]>([])
const dirty=computed(()=>nickname.value!==me.nickname||avatar.value!==me.avatar||!!(current.value||replacement.value||confirm.value))
async function leave(){
  if(!dirty.value)return true
  try {await ElMessageBox.confirm('离开后将放弃尚未保存的修改。','确认离开');return true}catch{return false}
}
onBeforeRouteLeave(leave)
onBeforeRouteUpdate(leave)
async function pick(){
  const file=upload.value?.files?.[0]
  if(!file)return
  upload.value!.value=''
  if(!['image/jpeg','image/png','image/webp'].includes(file.type)||file.size>5*1024*1024)return ElMessage.warning('支持 5 MB 以内的 JPG、PNG 或 WebP 图片')
  try {
    const image=await createImageBitmap(file)
    const size=Math.min(image.width,image.height)
    const canvas=document.createElement('canvas')
    canvas.width=canvas.height=192
    const ctx=canvas.getContext('2d')!
    ctx.fillStyle='#fff';ctx.fillRect(0,0,192,192)
    ctx.drawImage(image,(image.width-size)/2,(image.height-size)/2,size,size,0,0,192,192)
    image.close()
    avatar.value=canvas.toDataURL('image/jpeg',.88)
  } catch {ElMessage.error('无法读取这张图片')}
}
async function save(){
  if(busy.value)return
  busy.value=true
  try{
    if(props.tab==='profile'){
      const fields={nickname:nickname.value.trim(),avatar:avatar.value}
      await http.put('/v1/settings/profile',fields)
      Object.assign(me,fields)
      nickname.value=fields.nickname
      ElMessage.success('个人资料已保存')
    }else{
      if(!validPassword(current.value))return ElMessage.warning('请输入当前密码')
      if(!strongPassword(replacement.value))return ElMessage.warning(passwordHint)
      if(replacement.value!==confirm.value)return ElMessage.warning('两次输入的新密码不一致')
      await http.put('/v1/settings/password',{current:current.value,replacement:replacement.value})
      current.value=replacement.value=confirm.value=''
      ElMessage.success('密码已修改，其他会话已退出')
      await load()
    }
  }catch(e){ElMessage.error(errorText(e))}finally{busy.value=false}
}
async function load(){
  try{sessions.value=(await http.get('/v1/settings/sessions')).data}catch(e){ElMessage.error(errorText(e))}
}
async function revoke(){
  try{await ElMessageBox.confirm('其他设备和浏览器需要重新登录，当前会话将保留。','退出其他设备')}catch{return}
  try{await http.delete('/v1/settings/sessions/others');await load();ElMessage.success('已退出其他设备')}catch(e){ElMessage.error(errorText(e))}
}
onMounted(()=>{if(props.tab==='security')void load()})
</script>
<template>
<form @submit.prevent="save" v-if="tab==='profile'">
  <div class="identity">
    <img v-if="avatar" :src="avatar" alt="头像"/><b v-else>{{(nickname||me.account).slice(0,1).toUpperCase()}}</b>
    <div><strong>{{nickname||me.account}}</strong><p>{{me.administrator?'系统管理员':'普通用户'}}</p></div>
    <input hidden ref="upload" type="file" accept="image/png,image/jpeg,image/webp" @change="pick">
    <button type="button" class="minor" @click="upload?.click()">更换头像</button>
    <button v-if="avatar" type="button" class="minor" @click="avatar=''">移除</button>
  </div>
  <label class="field">用户昵称<input v-model="nickname" maxlength="40" :placeholder="me.account"></label>
  <div class="line">登录账号<span>{{me.account}}</span></div>
  <div class="line">账号角色<span>{{me.administrator?'系统管理员':'普通用户'}}</span></div>
  <div class="line">注册时间<span>{{date(me.registered)}}</span></div>
  <div class="actions"><button class="minor" type="button" @click="nickname=me.nickname;avatar=me.avatar">取消</button><button class="primary" :disabled="!dirty||busy">保存修改</button></div>
</form>
<template v-else>
  <form @submit.prevent="save">
    <label class="field">当前密码<CredentialInput type="password" v-model="current" required autocomplete="current-password"/></label>
    <label class="field">新密码<CredentialInput type="password" v-model="replacement" required minlength="10" autocomplete="new-password"/><small>{{ passwordHint }}。修改成功后其他设备会退出。</small></label>
    <label class="field">确认新密码<CredentialInput type="password" v-model="confirm" required autocomplete="new-password"/></label>
    <button class="primary" :disabled="busy">修改密码</button>
  </form>
  <div class="line"><h3>最近登录记录</h3><button class="minor" @click="revoke">退出其他设备</button></div>
  <div class="line" v-for="(s,i) in sessions" :key="i">{{date(s.loginTime)}}<span>{{s.state}}</span></div>
</template>
</template>
