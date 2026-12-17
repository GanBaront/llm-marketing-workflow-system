<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from 'lucide-vue-next'
import { departmentOnly } from '../../shared/workspace'
import { errorText } from '../settings/preferences'
import { organizations, type Department, type Management } from './api'
import { departmentPresets, suggestedRole } from './departmentPresets'

const props = defineProps<{ data: Management }>()
const emit = defineEmits<{ changed: [] }>()
const busy = ref(false)
const missing = computed(() => Object.values(departmentPresets).filter(name =>
  !props.data.departments.some(dept => dept.name === name)))

async function addPresets() {
  if (departmentOnly.value || busy.value || !missing.value.length) return
  const names = missing.value
  try {
    await ElMessageBox.confirm('将新增「'+names.join('、')+'」。现有部门和成员归属保持不变。', '补齐预设部门', {
      confirmButtonText: '确认添加', cancelButtonText: '取消',
    })
  } catch { return }
  busy.value = true
  let added = 0
  try {
    for (const name of names) {
      await organizations.department(name)
      added++
    }
    ElMessage.success('已添加 '+added+' 个预设部门')
  } catch (e) {
    ElMessage.error('已添加 '+added+' 个部门，未能添加「'+names[added]+'」。'+errorText(e))
  } finally {
    busy.value = false
    emit('changed')
  }
}

function count(id: string) {
  return props.data.members.filter(m => m.departmentId === id).length
}
async function change(dept?: Department) {
  let name: string
  try {
    const {value} = await ElMessageBox.prompt('部门名称（最多 60 字）', dept ? '修改部门名称' : '新建部门', {
      inputValue: dept?.name, inputValidator: value => !!value?.trim() && value.trim().length <= 60 || '请输入 1 至 60 字的名称',
      confirmButtonText: '保存', cancelButtonText: '取消',
    })
    name = value.trim()
  } catch { return }
  busy.value = true
  try {
    await organizations.department(name, dept?.id)
    ElMessage.success('部门已保存')
    emit('changed')
  } catch (e) { ElMessage.error(errorText(e)) }
  finally { busy.value = false }
}
async function remove(dept: Department) {
  try {
    await ElMessageBox.confirm('确认删除「'+dept.name+'」？该部门的所有邀请码将一并失效。', '删除部门', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
    })
  } catch { return }
  busy.value = true
  try {
    await organizations.removeDepartment(dept.id)
    ElMessage.success('已删除部门')
    emit('changed')
  } catch (e) { ElMessage.error(errorText(e)) }
  finally { busy.value = false }
}
</script>

<template>
  <div class="org-tools">
    <h2>{{departmentOnly?'所属部门':'全部部门 · '+data.departments.length}}</h2>
    <div v-if="!departmentOnly" class="org-buttons">
      <button v-if="missing.length" class="secondary" :disabled="busy" @click="addPresets">补齐预设部门（{{missing.length}}）</button>
      <button class="secondary" :disabled="busy" @click="change()"><Plus :size="15"/>新建部门</button>
    </div>
  </div>
  <p v-if="!departmentOnly">推荐角色仅供分工参考。加入部门不会自动获得该角色或管理权限。</p>
  <div v-for="dept in data.departments" :key="dept.id" class="org-line">
    <div class="org-detail">
      <div><strong>{{dept.name}}</strong><small>{{count(dept.id)}} 名成员</small></div>
      <span v-if="suggestedRole(dept.name)" class="org-role">推荐角色 · {{suggestedRole(dept.name)}}</span>
    </div>
    <div v-if="!departmentOnly" class="org-buttons">
      <button class="link" :disabled="busy" @click="change(dept)">修改名称</button>
      <button class="link danger" :disabled="busy||count(dept.id)>0" :title="count(dept.id)?'请先移出部门成员':''" @click="remove(dept)">删除</button>
    </div>
  </div>
  <p v-if="!data.departments.length" class="org-empty">尚未设置部门。新建后，可在成员权限或邀请码中指定部门。</p>
</template>
