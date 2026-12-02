<script setup lang="ts">
// 组件职责：商品物料上传组件，将选中的图片上传到素材库并关联指定商品/活动，展示已上传物料缩略图。
// 主要交互：校验图片类型和 10 MB 大小限制，上传成功后 emit uploaded 事件，失败显示错误信息。
import { ref } from 'vue'
import { isAxiosError } from 'axios'
import { ImagePlus } from 'lucide-vue-next'
import { materialsApi, type Asset } from '../../shared/api/materials'

const props = defineProps<{ productId?: string; campaignId?: string; disabled?: boolean }>()
const emit = defineEmits<{ uploaded: [asset: Asset] }>()
const uploading = ref(false)
const error = ref('')
const asset = ref<Asset>()
async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || uploading.value || props.disabled) return
  error.value = ''
  if (!['image/jpeg','image/png','image/gif','image/webp'].includes(file.type) || file.size > 10 * 1024 * 1024 || !file.size) {
    error.value = '请选择 10 MB 以内的 JPG、PNG、WebP 或 GIF 图片。'
    return
  }
  uploading.value = true
  try {
    asset.value = await materialsApi.upload(file, file.name, props.productId, props.campaignId)
    emit('uploaded', asset.value)
  }
  catch (e) { error.value = isAxiosError(e) && e.response?.data?.message || '上传失败，请重试。' }
  finally { uploading.value = false }
}
</script>
<template>
  <div class="material-input">
    <label><ImagePlus :size="23"/><strong>{{ uploading ? '正在上传…' : asset ? '上传另一张图片' : '上传商品物料' }}</strong>
      <span>JPG、PNG、WebP、GIF · 最大 10 MB</span>
      <input aria-label="上传商品物料" type="file" accept="image/jpeg,image/png,image/webp,image/gif" :disabled="disabled || uploading" @change="upload">
    </label>
    <div v-if="asset" class="saved"><img :src="asset.fileUrl" alt="已上传的商品物料"><span>{{ asset.name }}<small>已保存到素材库</small></span></div>
    <p v-if="error" role="alert">{{ error }}</p>
  </div>
</template>
<style scoped>
label { display:flex; flex-direction:column; gap:6px; align-items:center; padding:18px 12px; border:1px dashed #a8a1de; background:#f8f7ff; border-radius:9px; cursor:pointer; position:relative }
label:focus-within {outline:2px solid #6251e9}
label svg { color:#6658d8 }
label span,small { color:#657086; font-size:12px }
input { position:absolute; inset:0; width:100%; height:100%; opacity:0; cursor:pointer }
.saved { margin-top:12px; display:flex; align-items:center; gap:12px; overflow-wrap:anywhere }
.saved img { width:54px; height:54px; object-fit:contain; border-radius:6px; background:#f5f5f8 }
small { display:block; margin-top:4px }
p { color:#a63d36 }
</style>
