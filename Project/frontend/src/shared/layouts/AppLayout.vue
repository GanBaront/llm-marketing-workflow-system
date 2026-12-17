<script setup lang="ts">
// 组件职责：应用主布局，提供左侧品牌区、分组侧边导航（含"AI 内容生成"可展开子菜单）、顶栏面包屑和退出登录，内嵌 router-view 渲染页面内容。
// 主要交互：根据当前路由高亮导航项并联动子菜单展开状态，加载当前账号信息并支持退出登录。
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { ElDropdown, ElDropdownItem, ElDropdownMenu, ElMessageBox } from 'element-plus'
import { loadSettings,me,ready,problem,resetSession } from '../../features/settings/preferences'
import 'element-plus/theme-chalk/dark/css-vars.css'
import '../../features/settings/theme.css'
import { useRoute } from 'vue-router'
import { useRouter } from 'vue-router'
import AppSidebar from './AppSidebar.vue'
import { provideRunningWorkbenches, workbenchKey } from '../runningWorkbench'
import { http } from '../api/http'
import { clearWorkspace, currentWorkspace } from '../workspace'
import NotificationBell from './NotificationBell.vue'
import { ChevronDown } from 'lucide-vue-next'

const running = provideRunningWorkbenches()
const route = useRoute()
const currentWorkbench = ref('')
watch(() => route.fullPath, () => {
  const key = workbenchKey(route)
  // The sidebar also resumes copy started from a campaign link.
  currentWorkbench.value = key === '/generation/copy' && !running.has(key)
    ? [...running].find(path => path.startsWith(key + '?campaignId=')) ?? key : key
}, { immediate: true })
const retained = computed(() => [...new Set([...running, currentWorkbench.value])].filter(Boolean))
const router = useRouter()
const account = computed(()=>me.nickname||me.account)
onMounted(async()=>{
  await loadSettings('')
  if(problem.value){
    try{me.account=(await http.get('/v1/auth/me')).data.account}catch{/* router validates the session */}
  }
})
onBeforeUnmount(resetSession)
function command(tab:string){
  if(tab==='logout')void logout()
  else void router.push({path:'/settings',query:{tab}})
}
async function logout() {
  try {
    await ElMessageBox.confirm('确定退出当前账号吗？', '退出登录', {
      confirmButtonText: '确认退出',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await http.post('/v1/auth/logout')
  } finally {
    clearWorkspace()
    await router.replace('/login')
  }
}
const pageTitle = computed(() => route.path === '/organizations' && currentWorkspace.value.permissions.includes('manage')
  ? '组织管理' : String(route.meta.title ?? '工作台'))
</script>

<template>
  <div class="app-shell">
    <AppSidebar v-if="ready||problem" :account="me.account" />
    <section class="main-column">
      <header class="topbar"><div class="breadcrumbs"><span class="space-label" :title="currentWorkspace.name">{{currentWorkspace.name}}</span><span class="crumb-sep">/</span><strong>{{ pageTitle }}</strong></div><div class="top-actions"><NotificationBell/><div class="top-divider" />
        <el-dropdown trigger="click" placement="bottom-end" @command="command">
          <button type="button" class="profile-button" :aria-label="account + ' 的账号菜单'">
            <img v-if="me.avatar" class="profile-avatar" :src="me.avatar" alt=""/><span v-else class="profile-avatar">{{ account.slice(0,1).toUpperCase() }}</span>
            <span class="profile-name">{{ account }}</span>
            <ChevronDown :size="14" aria-hidden="true" />
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile">个人资料</el-dropdown-item>
              <el-dropdown-item command="security">账号安全</el-dropdown-item>
              <el-dropdown-item command="appearance">系统设置</el-dropdown-item>
              <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div></header>
      <main v-if="ready||problem" class="main-content"><router-view v-slot="{ Component }">
        <KeepAlive v-for="key in retained" :key="key">
          <component :is="Component" v-if="key === currentWorkbench" />
        </KeepAlive>
        <component :is="Component" v-if="!currentWorkbench" :key="route.path" />
      </router-view></main>
    </section>
  </div>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.app-shell{height:100vh;height:100dvh;display:flex;overflow:hidden;background:$page-bg}
.profile-avatar{display:grid;place-items:center;background:#edeaff;color:$brand;font-weight:700;font-size:12px}
.main-column .breadcrumbs{min-width:0;white-space:nowrap;margin-right:12px;overflow:hidden}
.space-label{max-width:32ch;overflow:hidden;text-overflow:ellipsis}
@media(max-width:520px){.main-column .breadcrumbs{gap:5px}.main-column .top-actions{gap:8px}.main-column .space-label{min-width:2em}.main-column .breadcrumbs strong{overflow:hidden;text-overflow:ellipsis}}
.main-column{min-width:0;flex:1;display:flex;flex-direction:column}.topbar{height:64px;flex:none;background:#fff;border-bottom:1px solid $border;display:flex;align-items:center;justify-content:space-between;padding:0 30px}.breadcrumbs{display:flex;align-items:center;gap:10px;font-size:12px;color:$text-muted}.breadcrumbs strong{font-weight:550;color:$text-primary}.crumb-sep{color:#c8ccd5}.top-actions{display:flex;align-items:center;gap:17px}.top-divider{height:23px;width:1px;background:$border}.profile-button{display:flex;align-items:center;gap:9px;border:0;background:transparent;color:$text-primary;font-size:12px}.profile-avatar{border-radius:50%;width:30px;height:30px}.main-content{flex:1;overflow:auto;padding:26px 30px 36px}
@media(max-width:900px){.topbar{padding:0 20px}.main-content{padding:22px 20px}}
@media(max-width:680px){.topbar{height:56px;padding:0 14px}.main-content{padding:18px 14px}.profile-name{display:none}}
</style>
