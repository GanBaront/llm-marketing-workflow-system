<script setup lang="ts">
import { can } from '../../shared/workspace'
// 组件职责：商品图片生成任务的结果展示组件，按拍摄方案逐张展示生成的商品图（含特写局部说明、尺寸、耗时、模型信息），并支持查看原图与商品描述、下载图片。
// 主要交互：未出图的镜头显示等待/未生成占位，任务失败且未重试过时提供"补生成缺少的图片"重试按钮并 emit retried 事件。
import { computed, ref } from 'vue'
import { ElImageViewer } from 'element-plus'
import { isAxiosError } from 'axios'
import { generationApi, type GenerationTask, type ProductImage } from '../../shared/api/generation'
import { imageRole } from '../../shared/imageRoles'

import ResultImageFile from './ResultImageFile.vue'

const props = defineProps<{task: GenerationTask; showInput?: boolean}>()
const emit = defineEmits<{ retried: [id: string] }>()
type Item = { key: string; name: string; title: string; text: string; focus?: string | null; image?: ProductImage }
const generating = computed(() => props.task.status === 'QUEUED' || props.task.status === 'PROCESSING')
const images = computed(() => props.task.result?.candidates[0]?.images ?? [])
/** One card per confirmed shot; a shot without an image is still queued or failed. */
const items = computed<Item[]>(() => {
  const planned = props.task.imageInput?.shots ?? []
  if (planned.length) return planned.map(shot => ({
    key: shot.role, name: imageRole(shot.role)?.name ?? shot.role, title: shot.title, text: shot.text,
    focus: shot.focus?.subject, image: images.value.find(i => i.role === shot.role),
  }))
  const saved: Item[] = images.value.map(image => ({ key: image.role, name: imageRole(image.role)?.name ?? image.role, title: '', text: '', image }))
  if (generating.value) return [...saved, { key: 'pending', name: '图片', title: '', text: '' }]
  return saved
})
const previewUrl = ref('')
const retrying = ref(false)
const retryError = ref('')
async function retry() {
  if (retrying.value) return
  retrying.value = true
  retryError.value = ''
  try { emit('retried', (await generationApi.retryImages(props.task.taskId)).taskId) }
  catch (e) { retryError.value = isAxiosError(e) && e.response?.data?.message || '补图请求失败，请刷新任务状态。' }
  finally { retrying.value = false }
}
</script>
<template>
  <div class="image-results">
    <section v-if="showInput && task.imageInput" class="brief">
      <ResultImageFile :asset-id="task.imageInput.referenceAssetId" v-slot="{ url, deleted, error }">
        <img v-if="url" :src="url" alt="本次任务使用的原图">
        <span v-else-if="deleted">原图素材已删除</span>
        <span v-else-if="error">{{ error }}</span>
      </ResultImageFile>
      <div><h3>原图与商品描述</h3>
        <p v-if="task.imageInput.description">{{ task.imageInput.description }}</p>
        <p v-else>该任务未记录商品描述。</p>
      </div>
    </section>
    <div class="pair">
      <ResultImageFile v-for="(item, index) in items" :key="item.key" :asset-id="item.image?.assetId" v-slot="{ url, deleted, error, retry: reload }">
      <figure>
        <button v-if="url" type="button" class="preview-image" :aria-label="`预览${item.name}`" title="双击查看大图"
                @dblclick="previewUrl = url" @keydown.enter.prevent="previewUrl = url" @keydown.space.prevent="previewUrl = url">
          <img :src="url" :alt="item.name">
        </button>
        <div v-else-if="deleted" class="waiting">素材已删除</div>
        <div v-else-if="error" class="waiting" role="alert">{{ error }} <button type="button" @click="reload">重新加载</button></div>
        <div v-else-if="item.image" class="waiting">正在加载图片…</div>
        <div v-else-if="generating" class="waiting pending">
          <img v-if="task.imageInput?.referenceUrl" class="pending-photo" :src="task.imageInput.referenceUrl" alt="">
          <div class="pending-status" role="status">
            <span class="spinner" aria-hidden="true"></span>
            <span>等待出图</span>
          </div>
        </div>
        <div v-else class="waiting">未生成</div>
        <figcaption><strong>第 {{ index + 1 }} 张 · {{ item.name }}<template v-if="item.title"> · {{ item.title }}</template></strong>
          <small v-if="item.focus" class="focus">特写局部：{{ item.focus }}</small>
          <small v-if="item.text" class="text">{{ item.text }}</small>
          <template v-if="item.image">
            <small>{{ item.image.width }} × {{ item.image.height }} · {{ (item.image.durationMs / 1000).toFixed(1) }} 秒</small>
            <small>{{ item.image.model }}</small>
            <a v-if="url" :href="url" :download="`${item.name}-${task.taskId}.jpg`">下载{{ item.name }}</a>
          </template>
        </figcaption>
      </figure>
      </ResultImageFile>
    </div>
    <el-button v-if="can('task.write') && task.editable && task.status === 'FAILED' && task.imageRetryCount === 0" :loading="retrying" @click="retry">
      {{ images.length ? '补生成缺少的图片' : '重试图片任务' }}
    </el-button>
    <p v-if="retryError" role="alert">{{ retryError }}</p>
    <ElImageViewer v-if="previewUrl" :url-list="[previewUrl]" teleported hide-on-click-modal @close="previewUrl = ''" />
  </div>
</template>
<style scoped>
.preview-image{display:block;width:100%;padding:0;border:0;background:transparent;cursor:zoom-in}.preview-image img{display:block}
.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(175px,100%),1fr));gap:16px}
figure{margin:0;min-width:0}.pair img,.waiting{width:100%;height:clamp(170px,20vw,285px);object-fit:contain;background:#f5f6f8;border-radius:8px}
.waiting{display:grid;place-items:center;color:#6b7280;border:1px dashed #cbd0db}
.pending{position:relative;isolation:isolate;overflow:hidden;background:#eef0f5}
.pair .pending-photo{position:absolute;inset:0;height:100%;object-fit:cover;filter:blur(12px);transform:scale(1.1);opacity:.22}
.pending-status{position:relative;display:grid;justify-items:center;gap:10px;color:#3e3961;font-weight:600}
.spinner{width:28px;height:28px;border:3px solid #c8c4e0;border-top-color:#5044b7;border-radius:50%;animation:pending-spin .9s linear infinite}
@keyframes pending-spin{to{transform:rotate(1turn)}}
@media(prefers-reduced-motion:reduce){.spinner{animation:none}}
figcaption{display:grid;gap:4px;padding:9px 0 14px}small,.brief p{font-size:12px;color:#586475;overflow-wrap:anywhere}
.text{white-space:pre-line;color:#2c3440;line-height:1.6}
.focus{color:#5044b7}
a{color:#5044b7}.brief{display:flex;align-items:flex-start;gap:14px;margin:16px 0}.brief img{width:94px;max-height:128px;object-fit:contain}
.brief p,.brief h3{margin:3px 0;line-height:1.6}
</style>
