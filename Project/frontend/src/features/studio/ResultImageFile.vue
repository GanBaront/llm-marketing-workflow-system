<script setup lang="ts">
import { ref, watch } from 'vue'
import { isAxiosError } from 'axios'
import { http } from '../../shared/api/http'

const props = defineProps<{ assetId?: string }>()
const url = ref('')
const error = ref('')
const deleted = ref(false)
const attempt = ref(0)

watch(() => [props.assetId, attempt.value], async (_, __, onCleanup) => {
  const controller = new AbortController()
  let objectUrl = ''
  onCleanup(() => {
    controller.abort()
    if (objectUrl) URL.revokeObjectURL(objectUrl)
  })
  deleted.value = false
  url.value = ''
  error.value = ''
  if (!props.assetId) return
  try {
    const { data } = await http.get<Blob>(`/v1/materials/${encodeURIComponent(props.assetId)}/file`, {
      responseType: 'blob', withCredentials: true, signal: controller.signal,
    })
    if (controller.signal.aborted) return
    const image = data.type === 'application/octet-stream' ? data.slice(0, data.size, 'image/jpeg') : data
    if (!image.type.startsWith('image/')) throw new Error('Invalid image response')
    objectUrl = URL.createObjectURL(image)
    url.value = objectUrl
  } catch (e) {
    if (controller.signal.aborted) return
    if (isAxiosError(e) && e.response?.status === 410) {
      deleted.value = true
      return
    }
    error.value = isAxiosError(e) && e.response?.status === 401
      ? '登录已失效，请重新登录后查看或下载。' : '图片读取失败，请重试。'
  }
}, { immediate: true })
</script>
<template>
  <slot :url="url" :deleted="deleted" :error="error" :retry="() => attempt++" />
</template>
