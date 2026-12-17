<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowUpRight, Building2, Check, Layers3, Plus, RefreshCw, Ticket, UserRound } from 'lucide-vue-next'
import { ElMessage, ElMessageBox } from 'element-plus'
import { can, currentWorkspace as space, departmentOnly, formatRoles, isPersonal, switchWorkspace } from '../../shared/workspace'
import { loadWorkspace } from '../../shared/api/http'
import { errorText } from '../settings/preferences'
import { organizations, type Management, type Organization } from './api'
import EntryDialog from './EntryDialog.vue'
import MemberSettings from './MemberSettings.vue'
import InviteSettings from './InviteSettings.vue'
import DepartmentSettings from './DepartmentSettings.vue'
import './organizations.css'

const route = useRoute(), router = useRouter()
const entry = computed(() => route.query.action === 'join' || route.query.action === 'create' ? route.query.action : '')
const list = ref<Organization[]>([])
const info = ref<Management>()
const tabs = ['成员与权限', '部门', '邀请码', '操作日志', '我的空间']
const tab = ref(can('manage') ? tabs[0] : '我的空间')
const busy = ref(false), error = ref('')
async function refresh(checkRoles = false) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (checkRoles) {
      const wasManager = can('manage')
      if (!await loadWorkspace()) return
      if (!wasManager && can('manage')) tab.value = tabs[0]
    }
    const [spaces, data] = await Promise.all([organizations.list(), can('manage') ? organizations.manage() : undefined])
    list.value = spaces
    info.value = data
  } catch (e) {
    error.value = errorText(e)
    info.value = undefined
  } finally { busy.value = false }
}
async function exit() {
  const owner = can('owner')
  try {
    if (owner) {
      await ElMessageBox.prompt('解散后，全部成员都会失去访问权限。请输入完整组织名称「'+space.value.name+'」确认。', '解散组织', {
        inputValidator: name => name === space.value.name || '请输入当前组织的完整名称',
        confirmButtonText: '确认解散', cancelButtonText: '取消', type: 'warning',
      })
    } else {
      await ElMessageBox.confirm('退出后将失去本组织的访问权限，已创建的内容仍保留在组织内。', '退出组织', {
        confirmButtonText: '确认退出', cancelButtonText: '取消', type: 'warning',
      })
    }
  } catch { return }
  busy.value = true
  try {
    if (owner) await organizations.dissolve(space.value.name)
    else await organizations.leave()
    switchWorkspace('personal', '/organizations')
  } catch (e) { ElMessage.error(errorText(e)) }
  finally { busy.value = false }
}
function open(action?: string) {
  void router.replace({ path: '/organizations', query: action ? { action } : {} })
}
onMounted(refresh)
</script>

<template>
  <section class="org">
    <header class="org-header">
      <div class="org-title">
        <span class="org-icon"><component :is="isPersonal?Layers3:Building2" :size="24"/></span>
        <div>
          <h1>{{isPersonal?'我的组织':space.name}}</h1>
          <p v-if="isPersonal">创建团队或使用邀请码加入组织。个人作品只保留在你的个人空间。</p>
          <p v-else>{{formatRoles(space.roles)}}{{departmentOnly?' · 仅管理所属部门':''}}</p>
        </div>
      </div>
      <div class="org-buttons">
        <button class="secondary" @click="open('join')"><Ticket :size="16"/>加入组织</button>
        <button class="primary" @click="open('create')"><Plus :size="16"/>创建组织</button>
      </div>
    </header>
    <div class="org-sheet" :aria-busy="busy">
      <div class="org-nav">
        <nav v-if="can('manage')" aria-label="组织管理">
          <button v-for="name in tabs" :key="name" :aria-current="name===tab?'page':undefined" @click="tab=name">{{name}}</button>
        </nav>
        <h2 v-else>我的空间</h2>
        <button class="link" aria-label="刷新组织信息" title="刷新组织信息" :disabled="busy" @click="refresh(true)"><RefreshCw :size="16"/></button>
      </div>
      <p v-if="error" role="alert" class="org-empty">{{error}} <button class="link" @click="refresh(true)">重新读取</button></p>
      <p v-else-if="busy&&!info&&!list.length" class="org-empty">正在读取空间信息…</p>
      <template v-else-if="info&&can('manage')&&tab!=='我的空间'">
        <MemberSettings v-if="tab==='成员与权限'" :data="info" @changed="refresh"/>
        <DepartmentSettings v-else-if="tab==='部门'" :data="info" @changed="refresh"/>
        <InviteSettings v-else-if="tab==='邀请码'" :data="info" @changed="refresh"/>
        <template v-else>
          <div v-for="(log,i) in info.logs" :key="i" class="org-line">
            <div class="org-detail"><div><strong>{{log.actor}} · {{log.action}}</strong><small>{{log.detail}}</small></div></div>
            <time>{{log.createdAt}}</time>
          </div>
          <p v-if="!info.logs.length" class="org-empty">暂无操作记录</p>
        </template>
      </template>
      <template v-else>
        <div v-for="org in [{id:'personal',name:'我的个人空间',roles:[]},...list]" :key="org.id" class="org-line">
          <div class="org-detail">
            <span class="org-icon"><component :is="org.id==='personal'?UserRound:Building2" :size="19"/></span>
            <div><strong>{{org.name}}</strong><small>{{org.id==='personal'?'仅自己可见':formatRoles(org.roles)}}</small></div>
          </div>
          <div v-if="org.id===space.id" class="org-buttons">
            <span class="org-selected"><Check :size="15"/>当前空间</span>
            <button v-if="!isPersonal" class="link danger" :disabled="busy" @click="exit">{{can('owner')?'解散组织':'退出组织'}}</button>
          </div>
          <button v-else class="secondary" @click="switchWorkspace(org.id)">进入空间<ArrowUpRight :size="15"/></button>
        </div>
        <p class="org-empty" v-if="!list.length">还没有加入组织。加入后，你可以在组织空间查看和使用共享素材。</p>
      </template>
    </div>
    <EntryDialog v-if="entry" :key="entry" :action="entry" @close="open()"/>
  </section>
</template>
