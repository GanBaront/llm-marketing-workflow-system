<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, SlidersHorizontal } from 'lucide-vue-next'
import { can, currentWorkspace, departmentOnly, formatRoles, roleTitles } from '../../shared/workspace'
import { errorText } from '../settings/preferences'
import { departmentName, organizations, type Management, type Member } from './api'
import { departmentPresets, suggestedDepartments } from './departmentPresets'

const props = defineProps<{ data: Management }>()
const emit = defineEmits<{ changed: [] }>()
const search = ref(''), filter = ref('')
const chosen = ref<Member>(), busy = ref(false)
const department = ref<string | null>(null)
const manuallySelected = ref(false)
const level = ref('MEMBER'), roles = ref<string[]>([])
const hints: Record<string, string> = {
  CATALOG: '维护品牌、商品、素材和知识库',
  CREATOR: '运行工作流，生成文案和图片',
  REVIEWER: '审核他人提交的内容和知识资料',
  OPERATOR: '管理营销活动，登记已审核内容的发布状态',
}
const visible = computed(() => props.data.members.filter(member =>
  (!filter.value || member.departmentId === filter.value) &&
  [member.nickname, member.account].some(name => name?.toLowerCase().includes(search.value.toLowerCase()))))
const savingRoles = computed(() => level.value === 'business' ? roles.value : [level.value])
const suggestions = computed(() => suggestedDepartments(props.data.departments, savingRoles.value))
function affiliation(member: Member) {
  const manager = member.roles.find(role => role === 'OWNER' || role === 'ADMIN')
  if (manager && !member.departmentId) return '管理全组织 · 推荐部门 '+departmentPresets[manager]
  return departmentName(props.data.departments, member.departmentId)
}
function recommend() {
  if (departmentOnly.value || manuallySelected.value || chosen.value?.departmentId) return
  // 管理员的部门代表权限边界，不能按岗位名称自动设定。
  department.value = level.value !== 'ADMIN' && savingRoles.value.length === 1
    ? suggestions.value[0]?.id ?? null : null
}
function selectDepartment(id: string) {
  department.value = id
  manuallySelected.value = true
}
function editable(member: Member) {
  return member.userId !== currentWorkspace.value.userId && !member.roles.includes('OWNER') &&
    (can('owner') || !member.roles.includes('ADMIN'))
}
function edit(member: Member) {
  chosen.value = member
  department.value = member.departmentId || null
  manuallySelected.value = false
  level.value = member.roles.includes('ADMIN') ? 'ADMIN' : member.roles.includes('MEMBER') ? 'MEMBER' : 'business'
  roles.value = member.roles.filter(role => role in hints)
}
async function confirmChange(message: string, title: string) {
  try {
    await ElMessageBox.confirm(message, title, { type: 'warning', confirmButtonText: title, cancelButtonText: '取消' })
    return true
  } catch { return false }
}
async function submit(action: 'save' | 'remove' | 'transfer') {
  const member = chosen.value
  if (!member || busy.value) return
  const account = '「' + member.account + '」'
  if (action === 'remove' && !await confirmChange(account+'将立即失去本组织的访问权限。已创作的内容仍归组织保留。', '移除成员')) return
  if (action === 'transfer' && !await confirmChange('确认将组织所有权转交给'+account+'？转交后你将成为组织管理员。', '转让所有权')) return
  if (action === 'save' && level.value === 'ADMIN') {
    const scope = department.value ? departmentName(props.data.departments,department.value) : '整个组织'
    if (!await confirmChange('确认授予'+account+'管理「'+scope+'」的权限？', '授予管理权限')) return
  }
  busy.value = true
  try {
    if (action === 'transfer') {
      await organizations.transfer(member.userId)
      window.location.reload()
      return
    }
    if (action === 'save') await organizations.update(member.userId, savingRoles.value, department.value)
    else await organizations.remove(member.userId)
    chosen.value = undefined
    ElMessage.success(action === 'save' ? '成员权限已更新' : '已移除成员')
    emit('changed')
  } catch (e) { ElMessage.error(errorText(e)) }
  finally { busy.value = false }
}
</script>

<template>
  <div class="org-tools">
    <h2>{{departmentOnly?'本部门成员':'全部成员'}} · {{data.members.length}}</h2>
    <div class="org-buttons">
      <select v-if="!departmentOnly && data.departments.length" v-model="filter" aria-label="按部门筛选">
        <option value="">全部部门</option>
        <option v-for="dept in data.departments" :key="dept.id" :value="dept.id">{{dept.name}}</option>
      </select>
      <input type="search" v-model.trim="search" aria-label="搜索成员" placeholder="搜索昵称或账号">
    </div>
  </div>
  <div v-for="member in visible" :key="member.userId" class="org-line">
    <div class="org-detail">
      <span class="org-initial">{{(member.nickname||member.account).slice(0,1).toUpperCase()}}</span>
      <div>
        <strong>{{member.nickname||member.account}}{{member.userId===currentWorkspace.userId?'（我）':''}}</strong>
        <small>{{member.nickname?member.account+' · ':''}}{{affiliation(member)}}</small>
      </div>
    </div>
    <div class="org-buttons">
      <span class="org-role">{{formatRoles(member.roles)}}</span>
      <button class="link" v-if="editable(member)" @click="edit(member)"><SlidersHorizontal :size="14"/>调整权限</button>
    </div>
  </div>
  <p v-if="!visible.length" class="org-empty">没有符合条件的成员</p>
  <el-dialog v-if="chosen" :model-value="true" title="调整成员权限" width="min(520px,94vw)" append-to-body
    :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" @close="chosen=undefined">
    <form class="org org-form" @submit.prevent="submit('save')">
      <strong>{{chosen.nickname?chosen.nickname+' · ':''}}{{chosen.account}}</strong>
      <fieldset :disabled="busy" @change="recommend">
        <legend>角色</legend>
        <label class="org-choice"><input type="radio" name="role" v-model="level" value="MEMBER">普通成员</label>
        <label class="org-choice"><input type="radio" name="role" v-model="level" value="business">业务角色，可多选</label>
        <label v-if="can('owner')" class="org-choice"><input type="radio" name="role" v-model="level" value="ADMIN">组织管理员</label>
      </fieldset>
      <p v-if="level==='ADMIN'">推荐部门为{{departmentPresets.ADMIN}}。{{department?'当前仅管理所选部门。':'当前可管理整个组织。'}}更改管理范围需确认授权。</p>
      <p v-else-if="level==='MEMBER'">可查看基础资料，使用组织共享素材。</p>
      <div v-else class="org-options" @change="recommend">
        <label class="org-choice" v-for="(hint,role) in hints" :key="role">
          <input type="checkbox" :value="role" v-model="roles" :disabled="busy">
          <span>{{roleTitles[role]}}<small>{{hint}}</small></span>
        </label>
      </div>
      <label>{{level==='ADMIN'?'管理范围':'所属部门'}}
        <select v-model="department" :disabled="departmentOnly||busy" @change="manuallySelected=true">
          <option :value="null" v-if="!departmentOnly">{{level==='ADMIN'?'整个组织':'未分配部门'}}</option>
          <option v-for="dept in data.departments" :key="dept.id" :value="dept.id">{{dept.name}}</option>
        </select>
      </label>
      <template v-if="!departmentOnly && level!=='ADMIN' && savingRoles.length">
        <div v-if="suggestions.length" class="org-buttons">
          <span>推荐部门</span>
          <button v-for="dept in suggestions" :key="dept.id" type="button" class="link"
            :aria-pressed="department===dept.id" :disabled="busy" @click="selectDepartment(dept.id)">
            <Check v-if="department===dept.id" :size="15"/>{{dept.name}}
          </button>
        </div>
        <p v-else>推荐部门为{{savingRoles.map(role => departmentPresets[role]).join('、')}}。可在「部门」中补齐预设，也可手动选择已有部门。</p>
      </template>
      <div class="org-tools">
        <div class="org-buttons">
          <button class="link danger" type="button" :disabled="busy" @click="submit('remove')">移除成员</button>
          <button class="link" type="button" v-if="can('owner')" :disabled="busy" @click="submit('transfer')">转让所有权</button>
        </div>
        <div class="org-buttons">
          <button class="secondary" type="button" :disabled="busy" @click="chosen=undefined">取消</button>
          <button class="primary" type="submit" :disabled="busy||!savingRoles.length">保存修改</button>
        </div>
      </div>
    </form>
  </el-dialog>
</template>
