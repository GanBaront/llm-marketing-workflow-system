<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Copy, Plus, Ticket } from 'lucide-vue-next'
import { currentWorkspace, departmentOnly } from '../../shared/workspace'
import { errorText } from '../settings/preferences'
import { organizations, departmentName, type Invite, type Management } from './api'
import { suggestedDepartments } from './departmentPresets'

const props = defineProps<{ data: Management }>()
const emit = defineEmits<{ changed: [] }>()
const open = ref(false), busy = ref(false), code = ref('')
const department = ref<string | null>(null), days = ref(7), maxUses = ref(1)
function start() {
  department.value = departmentOnly.value ? currentWorkspace.value.departmentId ?? null
    : suggestedDepartments(props.data.departments, ['MEMBER'])[0]?.id ?? null
  code.value = ''
  days.value = 7
  maxUses.value = 1
  open.value = true
}
function status(invite: Invite) {
  if (invite.revoked) return '已撤销'
  if (invite.expired) return '已过期'
  if (invite.usedCount >= invite.maxUses) return '已用完'
  return '有效'
}
async function issue() {
  if (busy.value) return
  busy.value = true
  try {
    code.value = await organizations.invite(department.value, days.value, maxUses.value)
    emit('changed')
  } catch (e) { ElMessage.error(errorText(e)) }
  finally { busy.value = false }
}
async function revoke(invite: Invite) {
  try {
    await ElMessageBox.confirm('撤销后，此邀请码将立即失效。已加入的成员不受影响。', '撤销邀请码', {
      type:'warning', confirmButtonText:'撤销', cancelButtonText:'取消',
    })
  } catch { return }
  busy.value = true
  try {
    await organizations.revoke(invite.id)
    ElMessage.success('邀请码已撤销')
    emit('changed')
  } catch (e) { ElMessage.error(errorText(e)) }
  finally { busy.value = false }
}
async function copy() {
  try { await navigator.clipboard.writeText(code.value); ElMessage.success('已复制邀请码') }
  catch { ElMessage.info('浏览器不允许自动复制，请选中邀请码手动复制') }
}
</script>

<template>
  <div class="org-tools">
    <h2>邀请码 · {{data.invites.length}}</h2>
    <button class="secondary" @click="start" :disabled="busy"><Plus :size="15"/>生成邀请码</button>
  </div>
  <div v-for="invite in data.invites" :key="invite.id" class="org-line">
    <div class="org-detail">
      <span class="org-icon"><Ticket :size="18"/></span>
      <div><strong>{{departmentName(data.departments,invite.departmentId)}} · 已用 {{invite.usedCount}} / {{invite.maxUses}} 次</strong>
        <small>有效期至 {{invite.expiresAt}} · 编号 {{invite.id.slice(0,8)}}</small></div>
    </div>
    <div class="org-buttons">
      <span :class="status(invite)==='有效'?'org-selected':'org-role'">{{status(invite)}}</span>
      <button v-if="status(invite)==='有效'" class="link danger" :disabled="busy" @click="revoke(invite)">撤销</button>
    </div>
  </div>
  <p v-if="!data.invites.length" class="org-empty">还没有邀请码。受邀者加入后，默认获得普通成员权限。</p>
  <el-dialog v-if="open" v-model="open" :title="code?'邀请码已生成':'生成邀请码'" width="min(452px,94vw)"
    :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" append-to-body @closed="code=''">
    <form class="org org-form" v-if="!code" @submit.prevent="issue">
      <label>加入部门
        <select v-model="department" :disabled="departmentOnly||busy">
          <option v-if="!departmentOnly" :value="null">未分配部门</option>
          <option v-for="dept in data.departments" :key="dept.id" :value="dept.id">{{dept.name}}</option>
        </select>
      </label>
      <div class="org-options">
        <label>有效期（1–30 天）<input v-model.number="days" type="number" min="1" max="30" required :disabled="busy"></label>
        <label>使用次数（1–500 次）<input v-model.number="maxUses" type="number" min="1" max="500" required :disabled="busy"></label>
      </div>
      <p>受邀者以普通成员加入所选部门，可使用组织共享素材。加入后可以调整部门和角色。</p>
      <div class="org-buttons end">
        <button type="button" class="secondary" :disabled="busy" @click="open=false">取消</button>
        <button type="submit" class="primary" :disabled="busy">生成</button>
      </div>
    </form>
    <div class="org org-form" v-else>
      <p>{{currentWorkspace.name}} · {{departmentName(data.departments,department)}}<br>{{days}} 天内有效，最多使用 {{maxUses}} 次</p>
      <label>邀请码仅显示这一次，请妥善保存
        <input class="org-code" type="text" readonly :value="code" @focus="($event.target as HTMLInputElement).select()">
      </label>
      <div class="org-buttons end">
        <button class="secondary" @click="open=false">关闭</button>
        <button class="primary" @click="copy"><Copy :size="15"/>复制邀请码</button>
      </div>
    </div>
  </el-dialog>
</template>
