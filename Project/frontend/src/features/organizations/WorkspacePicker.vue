<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElPopover } from 'element-plus'
import { Building2, Check, ChevronsUpDown, Plus, Ticket, UserRound } from 'lucide-vue-next'
import { currentWorkspace as space, formatRoles, isPersonal, landingPage, switchWorkspace } from '../../shared/workspace'
import { me } from '../settings/preferences'
import { organizations, type Organization } from './api'

defineProps<{ collapsed: boolean }>()
const router = useRouter()
const visible = ref(false), loading = ref(false), failed = ref(false)
const list = ref<Organization[]>([])
async function load() {
  loading.value = true
  failed.value = false
  try { list.value = await organizations.list() }
  catch { failed.value = true }
  finally { loading.value = false }
}
async function choose(id: string) {
  visible.value = false
  if (space.value.id === id) {
    const home = landingPage()
    if (router.currentRoute.value.fullPath === home) ElMessage.info('已在当前空间首页')
    else await router.push(home)
    return
  }
  // 先经过画布自动保存、正在运行等离开守卫。
  if (router.currentRoute.value.path !== '/organizations' && await router.push('/organizations')) return
  switchWorkspace(id)
}
function open(action: string) {
  visible.value = false
  void router.push({ path: '/organizations', query: { action } })
}
</script>

<template>
  <ElPopover v-model:visible="visible" trigger="click" :placement="collapsed?'right-start':'bottom-start'"
    :width="280" :popper-style="{ padding: '6px', borderRadius: '12px', maxWidth:'calc(100vw - 92px)' }" @show="load">
    <template #reference>
      <button class="workspace" :aria-expanded="visible" :aria-label="'切换工作空间，当前为'+space.name" :title="space.name">
        <img v-if="isPersonal && me.avatar" class="portrait" :src="me.avatar" alt="">
        <span v-else class="portrait"><component :is="isPersonal?UserRound:Building2" :size="17"/></span>
        <span v-if="!collapsed" class="summary"><strong>{{space.name}}</strong>
          <small>{{isPersonal?'个人版':formatRoles(space.roles)}}</small></span>
        <ChevronsUpDown v-if="!collapsed" :size="16"/>
      </button>
    </template>
    <div class="selector" @keydown.esc="visible=false">
      <strong>切换工作空间</strong>
      <div class="choices">
        <button @click="choose('personal')" :aria-pressed="isPersonal">
          <UserRound :size="17"/><span>我的个人空间</span><Check v-if="isPersonal" :size="16"/>
        </button>
        <small v-if="loading">正在读取组织…</small>
        <button v-else-if="failed" @click="load">获取组织失败，点击重试</button>
        <template v-else>
          <button v-for="org in list" :key="org.id" @click="choose(org.id)" :aria-pressed="org.id===space.id">
            <Building2 :size="17"/><span>{{org.name}}<small>{{formatRoles(org.roles)}}</small></span>
            <Check v-if="org.id===space.id" :size="16"/>
          </button>
        </template>
      </div>
      <button @click="open('join')"><Ticket :size="16"/>使用邀请码</button>
      <button @click="open('create')"><Plus :size="16"/>创建组织</button>
    </div>
  </ElPopover>
</template>

<style scoped>
button.workspace{display:flex;position:relative;align-items:center;width:100%;gap:10px;height:54px;padding:0 8px;border:1px solid #ffffff24;border-radius:12px;background:#ffffff09;text-align:left;font-size:13px}
.workspace{color:inherit}
.workspace .portrait{flex:none;display:grid;place-items:center;width:30px;height:30px;border-radius:9px;background:#e0e5fc;color:#44498e;object-fit:cover}
.workspace .summary{min-width:0;flex:1}
.workspace strong,.workspace small{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.workspace small{font-size:11px;margin-top:3px;opacity:.8}
.workspace:hover{background:#ffffff15}
.selector{color:var(--ink);font-size:13px}
.selector strong{padding:9px 10px 6px;display:block;font-size:12px;color:var(--muted)}
.selector button,.choices>small{display:flex;align-items:center;gap:10px;border:0;border-radius:8px;background:none;width:100%;color:inherit;text-align:left;padding:10px}
.selector button:hover,.selector button[aria-pressed=true]{background:var(--soft);color:var(--accent)}
.selector svg{flex:none}
.selector span{min-width:0;flex:1;overflow-wrap:anywhere}
.selector span small{display:block;color:var(--muted);margin-top:3px}
.choices{max-height:45vh;overflow:auto;border-bottom:1px solid var(--hair);padding-bottom:6px;margin-bottom:5px}
</style>
