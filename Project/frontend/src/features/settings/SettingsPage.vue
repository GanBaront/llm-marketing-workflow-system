<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { UserRound,LockKeyhole,Palette,Bell,Sparkles,Workflow,HardDrive,Users,Activity,Info,Search,ChevronRight } from 'lucide-vue-next'
import { me,ready,problem,saving,unsaved,persist,loadSettings } from './preferences'
import { can, currentWorkspace } from '../../shared/workspace'
import AccountSettings from './AccountSettings.vue'
import CreativeSettings from './CreativeSettings.vue'
import SystemSettings from './SystemSettings.vue'
import NotificationSettings from './NotificationSettings.vue'
import './settings.css'

const route=useRoute(),router=useRouter(),search=ref('')
const pages=[
  {id:'profile',label:'个人资料',icon:UserRound,section:'账号设置',hint:'头像、昵称和登录账号'},
  {id:'security',label:'账号安全',icon:LockKeyhole,section:'账号设置',hint:'修改密码、登录记录和其他设备'},
  {id:'appearance',label:'外观与布局',icon:Palette,section:'偏好设置',hint:'主题、主题色、动画和侧边栏'},
  {id:'notifications',label:'消息通知',icon:Bell,section:'偏好设置',hint:'提醒类型、弹窗和免打扰时段'},
  {id:'ai',label:'AI 创作设置',icon:Sparkles,section:'偏好设置',hint:'默认平台、文案风格、提示词、比例和参考方式'},
  {id:'workflow',label:'工作流设置',icon:Workflow,section:'偏好设置',hint:'自动保存、画布背景、节点吸附和运行偏好'},
  {id:'storage',label:'存储与数据',icon:HardDrive,section:'数据与系统',hint:'素材容量统计和缓存清理'},
  {id:'about',label:'关于系统',icon:Info,section:'数据与系统',hint:'版本、技术架构、用户协议和隐私政策'},
  {id:'users',label:'用户管理',icon:Users,section:'平台管理',hint:'账号启用、禁用和平台管理员身份'},
  {id:'services',label:'AI 服务管理',icon:Activity,section:'平台管理',hint:'服务状态、模型信息和调用统计'},
]
const available=computed(()=>pages.filter(p=>{
  if(p.section==='平台管理')return currentWorkspace.value.platformAdmin && can('platform')
  if(p.id==='ai')return can('create')
  if(p.id==='workflow')return can('workflow.write')
  return true
}))
const matches=computed(()=>available.value.filter(p=>(p.label+p.hint).toLowerCase().includes(search.value.trim().toLowerCase())))
const current=computed(()=>available.value.find(p=>p.id===route.query.tab)??pages[0])
const groups=computed(()=>[...new Set(matches.value.map(i=>i.section))])
watch(()=>current.value.id,()=>{document.querySelector('.main-content')?.scrollTo(0,0)})
function visit(tab:string){void router.push({path:'/settings',query:{tab}})}
</script>
<template>
<div class="settings">
  <header><div><h1>系统设置</h1><p>管理账号信息，调整工作空间和创作偏好</p></div>
    <button class="minor" v-if="unsaved" @click="persist">保存失败 · 重试</button>
    <small v-else-if="saving">正在保存…</small>
  </header>
  <div v-if="problem" class="sheet">设置服务暂不可用，请确认业务后端已更新。<button class="minor" @click="loadSettings(me.account)">重新加载</button></div>
  <p v-else-if="!ready">正在读取设置…</p>
  <div class="settings-layout" v-else>
    <nav class="sheet settings-nav" aria-label="设置分类">
      <label class="find"><Search :size="16"/><input v-model="search" type="search" placeholder="搜索设置" aria-label="搜索设置" @keydown.enter="matches[0]&&visit(matches[0].id)"/></label>
      <p v-if="!matches.length">没有匹配的设置</p>
      <section v-for="g in groups" :key="g">
        <small>{{g}}</small>
        <button v-for="p in matches.filter(i=>i.section===g)" :key="p.id" :aria-current="current.id===p.id?'page':undefined" @click="visit(p.id)">
          <component :is="p.icon" :size="16"/>{{p.label}}<ChevronRight v-if="current.id===p.id" :size="14"/>
        </button>
      </section>
    </nav>
    <article class="sheet settings-body" :key="current.id">
      <h2><component :is="current.icon" :size="20"/>{{current.label}}</h2>
      <AccountSettings v-if="['profile','security'].includes(current.id)" :tab="current.id"/>
      <NotificationSettings v-else-if="current.id==='notifications'"/>
      <CreativeSettings v-else-if="['appearance','ai','workflow'].includes(current.id)" :tab="current.id"/>
      <SystemSettings v-else :tab="current.id"/>
    </article>
  </div>
</div>
</template>
