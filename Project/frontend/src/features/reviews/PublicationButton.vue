<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { errorMessage } from '../../shared/api/knowledge'
import { registerPublication, type ReviewKind } from '../../shared/api/reviews'
import { can, isPersonal } from '../../shared/workspace'

const props = defineProps<{ kind: ReviewKind; id: string; published: boolean }>()
const emit = defineEmits<{ registered: [] }>()
const busy = ref(false)

async function register() {
  if (busy.value || props.published || (!isPersonal.value && !can('publish'))) return
  busy.value = true
  const { kind, id } = props
  const label = kind === 'images' ? '图片' : '文案'
  const consequence = kind === 'images' ? '登记后图片将锁定，无法再编辑或删除。' : '登记后将无法删除所属任务。'
  try {
    await ElMessageBox.confirm('确认将这条' + label + '登记为已发布？' + consequence + '系统不会代发到外部平台。', '登记发布',
      { confirmButtonText: '登记发布', cancelButtonText: '取消' })
    await registerPublication(kind, id)
    ElMessage.success('已登记发布，未发往外部平台')
    emit('registered')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(errorMessage(e))
  } finally { busy.value = false }
}
</script>

<template>
  <el-tag v-if="published" type="success">已登记发布</el-tag>
  <el-button v-else-if="isPersonal || can('publish')" :link="isPersonal" type="primary" :loading="busy" @click="register">登记发布</el-button>
</template>
