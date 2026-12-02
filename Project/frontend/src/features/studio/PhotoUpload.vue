<script setup lang="ts">
import { Upload, X } from 'lucide-vue-next'

const props = defineProps<{ src: string; filename?: string; label: string; busy: boolean }>()
const emit = defineEmits<{ select: [file: File]; remove: [] }>()

function onInput(event: Event) {
  const input = event.target as HTMLInputElement
  const next = input.files?.[0]
  input.value = ''
  if (next && !props.busy) emit('select', next)
}

function onDrop(event: DragEvent) {
  const next = event.dataTransfer?.files[0]
  if (next && !props.busy) emit('select', next)
}
</script>

<template>
  <div class="upload">
    <label class="dropzone" @dragover.prevent @drop.prevent="onDrop">
      <template v-if="!src">
        <Upload :size="22"/>
        <strong>点击上传或拖拽图片到这里</strong>
        <span class="state">未上传</span>
      </template>
      <template v-else>
        <img class="thumb" :src="src" :alt="label">
        <strong>点击或拖拽更换图片</strong>
        <span class="state">{{ filename }}</span>
      </template>
      <input type="file" :aria-label="label" :disabled="busy" accept="image/jpeg,image/png,image/webp" @change="onInput">
    </label>
    <button v-if="src" class="remove" type="button" aria-label="移除上传的素材" title="移除素材"
            :disabled="busy" @click="emit('remove')"><X :size="13" /></button>
  </div>
</template>

<style scoped>
.upload{position:relative}
.remove{position:absolute;top:3px;right:3px;width:20px;height:20px;padding:0;border:0;border-radius:50%;background:#202338cc;color:#fff;display:grid;place-items:center;cursor:pointer}
.remove:disabled{opacity:.5;cursor:default}
.dropzone{position:relative;display:grid;justify-items:center;gap:5px;padding:16px 12px;border:1px dashed #a8a1de;background:#f8f7ff;border-radius:9px;cursor:pointer;text-align:center;overflow:hidden}
.dropzone:focus-within{outline:2px solid #6251e9}
.dropzone>svg{color:#6658d8}
.dropzone strong{font-size:13px;color:#2c3440}
.dropzone .state{font-size:12px;color:#657086;overflow-wrap:anywhere;max-width:100%}
.dropzone input{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer}
.thumb{max-width:100%;max-height:118px;border-radius:6px;background:repeating-conic-gradient(#eeeef3 0 25%,#fff 0 50%) 0/14px 14px}
</style>
