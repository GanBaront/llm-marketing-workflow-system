<script setup lang="ts">
import { ref } from 'vue'
import { switchWorkspace } from '../../shared/workspace'
import { errorText } from '../settings/preferences'
import { organizations, type Preview } from './api'

const props = defineProps<{ action: 'join' | 'create' }>()
const emit = defineEmits<{ close: [] }>()
const value = ref(''), error = ref(''), busy = ref(false)
const preview = ref<Preview>()
async function submit() {
  if (!value.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (props.action === 'create') {
      const org = await organizations.create(value.value)
      switchWorkspace(org.id, '/organizations')
    } else if (!preview.value) {
      preview.value = await organizations.preview(value.value)
    } else {
      const org = await organizations.join(value.value)
      switchWorkspace(org.id, '/materials')
    }
  } catch (e) { error.value = errorText(e) }
  finally { busy.value = false }
}
</script>

<template>
  <el-dialog :model-value="true" append-to-body :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy"
    width="min(440px,94vw)" :title="action==='join'?'加入组织':'创建组织'" @close="emit('close')">
    <form class="org org-form" @submit.prevent="submit">
      <template v-if="action==='create'">
        <label>组织名称<input v-model.trim="value" autofocus required maxlength="60" placeholder="请输入公司或团队名称" :disabled="busy"></label>
        <p>创建后你将成为组织所有者，可邀请同事、分配角色和设置部门。</p>
      </template>
      <template v-else-if="!preview">
        <label>邀请码<input v-model.trim="value" autocomplete="off" autofocus required maxlength="64" placeholder="粘贴组织管理员发给你的邀请码" :disabled="busy"></label>
        <p>下一步可核对组织和部门信息。</p>
      </template>
      <template v-else>
        <h2>{{preview.name}}</h2>
        <p>所属部门 · {{preview.departmentName||'未分配部门'}}<br>邀请码有效期至 {{preview.expiresAt}}</p>
        <p>你将以普通成员身份加入，可查看和使用共享素材。其他业务权限由管理者分配。</p>
      </template>
      <p role="alert" v-if="error">{{error}}</p>
      <div class="org-buttons end">
        <button type="button" class="secondary" :disabled="busy" @click="preview?(preview=undefined,error=''):emit('close')">{{preview?'上一步':'取消'}}</button>
        <button class="primary" type="submit" :disabled="busy||!value">{{action==='create'?'创建并进入':preview?'确认加入':'核对组织'}}</button>
      </div>
    </form>
  </el-dialog>
</template>
