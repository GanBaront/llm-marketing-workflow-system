<script setup lang="ts">
// 组件职责：应用主布局，提供左侧品牌区、分组侧边导航（含"AI 内容生成"可展开子菜单）、顶栏面包屑和退出登录，内嵌 router-view 渲染页面内容。
// 主要交互：根据当前路由高亮导航项并联动子菜单展开状态，加载当前账号信息并支持退出登录。
import { computed, onMounted, ref, watch } from 'vue'
import { ElDropdown, ElDropdownItem, ElDropdownMenu, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import { useRouter } from 'vue-router'
import { studioTools, toolPath } from '../../features/studio/tools'
import { provideRunningWorkbenches, workbenchKey } from '../runningWorkbench'
import { http } from '../api/http'
import { Bell, BookOpen, ChevronDown, CircleHelp, FileImage, LayoutDashboard, GitBranch, Package, Settings2, ShieldCheck, Sparkles, Store, Workflow } from 'lucide-vue-next'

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
const account = ref('Gan')
onMounted(async()=>{try{const r=await http.get('/v1/auth/me');account.value=r.data.account}catch{}})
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
    await router.replace('/login')
  }
}
const pageTitle = computed(() => String(route.meta.title ?? '工作台'))
const generationOpen = ref(false)
// 任一子工具路由激活时，大 tab 显示浅一档的底色，展开状态保持打开。
const generationActive = computed(() => route.meta.section === 'AI 内容生成')
watch(() => route.path, () => {
  if (route.meta.section === 'AI 内容生成') generationOpen.value = true
}, { immediate: true })
const groups = [
  { label: '工作空间', items: [
    { label: '创作工作流', icon: GitBranch, path: '/workflows' },
    { label: 'AI 内容生成', icon: Sparkles, path: '/generation' },
    { label: '数据概览', icon: LayoutDashboard, path: '/dashboard' },
    { label: '任务中心', icon: Workflow, path: '/tasks' },
  ] },
  { label: '内容管理', items: [
    { label: '商品管理', icon: Package, path: '/products' },
    { label: '品牌管理', icon: Store, path: '/brands' },
    { label: '类别知识库', icon: BookOpen, path: '/knowledge' },
    { label: '素材管理', icon: FileImage, path: '/materials' },
    { label: '审核管理', icon: ShieldCheck, path: '/reviews' },
  ] },
]
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand-lockup"><div class="brand-mark"><Sparkles :size="19" /></div><div><strong>灵感设计室</strong><small>AI 营销工作台</small></div></div>
      <router-link to="/workspace" class="workspace-switch" aria-label="打开创作工作空间"><div class="workspace-avatar">{{ account.slice(0,1).toUpperCase() }}</div><div class="workspace-copy"><strong>{{ account }} 的工作空间</strong><small>个人版</small></div><ChevronDown class="workspace-arrow" :size="15" /></router-link>
      <nav class="side-nav">
        <div v-for="group in groups" :key="group.label" class="nav-group">
          <div class="nav-caption">{{ group.label }}</div>
          <template v-for="item in group.items" :key="item.path">
            <template v-if="item.path === '/generation'">
              <button type="button" class="nav-link nav-toggle" aria-label="AI 内容生成" aria-controls="studio-nav" :aria-expanded="generationOpen" :class="{ 'active-soft': generationActive }" @click="generationOpen = !generationOpen">
                <Sparkles :size="17"/><span>AI 内容生成</span><ChevronDown :size="14" class="chevron" :class="{ expanded: generationOpen }"/>
              </button>
              <div id="studio-nav" v-show="generationOpen" class="subnav">
                <router-link v-for="tool in studioTools" :key="tool.key" :to="toolPath(tool)" class="nav-link" :aria-label="tool.title" :title="tool.title"
                  :class="{ active: route.path === toolPath(tool) || (tool.key === 'copy' && route.name === 'generation') }">
                  <component :is="tool.icon" :size="15"/><span>{{ tool.title }}</span>
                </router-link>
              </div>
            </template>
            <router-link v-else :to="item.path" class="nav-link" :aria-label="item.label" :title="item.label" :class="{ active: route.path === item.path }">
              <component :is="item.icon" :size="17" :stroke-width="1.8"/><span>{{ item.label }}</span>
            </router-link>
          </template>
        </div>
      </nav>
      <div class="sidebar-bottom"><router-link to="/settings" class="nav-link"><Settings2 :size="17" /><span>系统设置</span></router-link><div class="help-card"><div class="help-icon"><CircleHelp :size="16" /></div><div><strong>需要帮助？</strong><small>查看使用指南</small></div><ChevronDown :size="14" /></div><div class="sidebar-foot">© 2026 灵感设计室</div></div>
    </aside>
    <section class="main-column">
      <header class="topbar"><div class="breadcrumbs"><span>工作空间</span><span class="crumb-sep">/</span><strong>{{ pageTitle }}</strong></div><div class="top-actions"><button class="icon-button" aria-label="通知"><Bell :size="18" /><i /></button><div class="top-divider" />
        <el-dropdown trigger="click" placement="bottom-end" @command="logout">
          <button type="button" class="profile-button" :aria-label="account + ' 的账号菜单'">
            <span class="profile-avatar">{{ account.slice(0,1).toUpperCase() }}</span>
            <span class="profile-name">{{ account }}</span>
            <ChevronDown :size="14" aria-hidden="true" />
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div></header>
      <main class="main-content"><router-view v-slot="{ Component }">
        <KeepAlive v-for="key in retained" :key="key">
          <component :is="Component" v-if="key === currentWorkbench" />
        </KeepAlive>
        <component :is="Component" v-if="!currentWorkbench" />
      </router-view></main>
    </section>
  </div>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.app-shell{height:100vh;min-height:620px;display:flex;overflow:hidden;background:$page-bg}.sidebar{width:232px;flex:0 0 232px;background:#fff;border-right:1px solid $border;display:flex;flex-direction:column;padding:23px 14px 14px}.brand-lockup{display:flex;align-items:center;gap:11px;padding:0 8px;margin-bottom:26px}.brand-mark{width:35px;height:35px;border-radius:11px;background:linear-gradient(140deg,#7569ff,#5547e8);display:grid;place-items:center;color:#fff;box-shadow:0 5px 12px #6558f52c}.brand-lockup strong,.brand-lockup small,.workspace-copy strong,.workspace-copy small{display:block}.brand-lockup strong{font-size:15px;font-weight:650;letter-spacing:.1px}.brand-lockup small{font-size:11px;color:$text-muted;margin-top:2px}.workspace-switch{border:1px solid $border;border-radius:8px;padding:9px;display:flex;align-items:center;gap:9px;margin:0 2px 22px;color:$text-secondary}.workspace-avatar,.profile-avatar{width:29px;height:29px;display:grid;place-items:center;border-radius:8px;background:#edeaff;color:$brand;font-weight:700;font-size:12px}.workspace-copy{flex:1;min-width:0}.workspace-copy strong{font-size:12px;color:$text-primary;font-weight:550}.workspace-copy small{font-size:11px;margin-top:3px}.side-nav{flex:1;overflow:auto}.nav-group{margin-bottom:20px}.nav-caption{font-size:11px;color:$text-muted;padding:0 10px;margin:0 0 8px}.nav-link{height:38px;padding:0 10px;border-radius:7px;display:flex;align-items:center;gap:10px;color:$text-secondary;text-decoration:none;font-size:13px;margin:2px 0;transition:background .16s,color .16s}.nav-link:hover{background:#f7f7fb;color:$text-primary}.nav-link.active{background:$brand-soft;color:$brand;font-weight:600}.sidebar-bottom>.nav-link{margin-bottom:14px}.help-card{border:1px solid $border;border-radius:9px;padding:10px 8px;display:flex;align-items:center;gap:8px;color:$text-secondary}.help-icon{width:28px;height:28px;border-radius:7px;background:#f4f2ff;color:$brand;display:grid;place-items:center}.help-card>div:nth-child(2){flex:1}.help-card strong,.help-card small{display:block}.help-card strong{font-size:11px;color:$text-primary;font-weight:550}.help-card small{font-size:10px;color:$text-muted;margin-top:3px}.sidebar-foot{font-size:10px;color:#b4bac5;text-align:center;margin-top:13px}.main-column{min-width:0;flex:1;display:flex;flex-direction:column}.topbar{height:64px;flex:none;background:#fff;border-bottom:1px solid $border;display:flex;align-items:center;justify-content:space-between;padding:0 30px}.breadcrumbs{display:flex;align-items:center;gap:10px;font-size:12px;color:$text-muted}.breadcrumbs strong{font-weight:550;color:$text-primary}.crumb-sep{color:#c8ccd5}.top-actions{display:flex;align-items:center;gap:17px}.icon-button{position:relative;border:0;background:transparent;color:$text-secondary;padding:6px}.icon-button i{position:absolute;right:5px;top:5px;width:6px;height:6px;border-radius:50%;background:#ef6d74;border:1px solid white}.top-divider{height:23px;width:1px;background:$border}.profile-button{display:flex;align-items:center;gap:9px;border:0;background:transparent;color:$text-primary;font-size:12px}.profile-avatar{border-radius:50%;width:30px;height:30px}.main-content{flex:1;overflow:auto;padding:26px 30px 36px}@media(max-width:900px){.sidebar{width:206px;flex-basis:206px}.topbar{padding:0 20px}.main-content{padding:22px 20px}}@media(max-width:680px){.app-shell{min-height:0}.sidebar{width:64px;flex-basis:64px;padding:18px 8px}.brand-lockup{justify-content:center;padding:0;margin-bottom:24px}.brand-lockup>div:last-child,.workspace-switch,.nav-caption,.nav-link span,.help-card,.sidebar-foot{display:none}.nav-link{justify-content:center;padding:0}.nav-group{margin-bottom:14px}.topbar{height:56px;padding:0 14px}.main-content{padding:18px 14px}.profile-name{display:none}}
.workspace-switch{text-decoration:none}.workspace-switch.router-link-active{border-color:#aaa1ef;background:#faf9ff}.workspace-arrow{transform:rotate(-90deg)}
.nav-toggle{border:0;background:transparent;width:100%;font-family:inherit}.chevron{margin-left:auto;transition:transform .18s}.chevron.expanded{transform:rotate(180deg)}
// 子工具激活时，大 tab 用比子 tab（$brand-soft #f0eeff）浅一档的底色标示归属
.nav-toggle.active-soft{background:#f7f6fe;color:$brand;font-weight:550}
.subnav{margin-left:17px;border-left:1px solid $border;padding-left:6px}.subnav .nav-link{height:32px;font-size:12px}
@media(max-width:680px){.workspace-switch{display:flex;justify-content:center;padding:5px;margin:0 0 12px}.workspace-arrow,.workspace-copy,.nav-toggle .chevron{display:none}.subnav{margin-left:0;padding:0}}
</style>
