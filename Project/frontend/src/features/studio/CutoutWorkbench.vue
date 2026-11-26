<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import { Scissors, Upload } from 'lucide-vue-next'

const file = ref<File>()
const original = ref('')
const result = ref('')
const status = ref('')
const error = ref('')
let worker: Worker | undefined
function clearUrls() {
  if (original.value) URL.revokeObjectURL(original.value)
  if (result.value) URL.revokeObjectURL(result.value)
  original.value = ''
  result.value = ''
}
function select(event: Event) {
  const input = event.target as HTMLInputElement
  const next = input.files?.[0]
  input.value = ''
  if (!next) return
  worker?.terminate()
  worker = undefined
  clearUrls()
  file.value = undefined
  status.value = ''
  error.value = ''
  if (!['image/jpeg','image/png','image/webp'].includes(next.type) || !next.size || next.size > 10 * 1024 * 1024) {
    error.value = '请选择 10 MB 以内的 JPG、PNG 或 WebP 图片。'
    return
  }
  file.value = next
  original.value = URL.createObjectURL(next)
}
function fail(message: string) {
  error.value = message
  status.value = ''
  worker?.terminate()
  worker = undefined
}
function extract() {
  if (!file.value || status.value) return
  error.value = ''
  status.value = '正在读取图片…'
  try {
    worker ??= new Worker(new URL('./cutout.worker.ts', import.meta.url), { type: 'module' })
    worker.onmessage = ({ data }) => {
      if (data.error) return fail(data.error)
      if (data.status) { status.value = data.status; return }
      if (result.value) URL.revokeObjectURL(result.value)
      result.value = URL.createObjectURL(data.png)
      status.value = ''
    }
    worker.onerror = () => fail('抠图引擎加载失败，请刷新页面后重试。')
    worker.postMessage(file.value)
  } catch { fail('无法启动抠图引擎，请使用支持 WebAssembly 的现代浏览器。') }
}
onBeforeUnmount(() => { worker?.terminate(); clearUrls() })
</script>
<template>
  <section class="cutout">
    <h1>一键抠图</h1><p>上传商品照片，在本机提取主体并下载透明背景 PNG。</p>
    <div class="panes">
      <section><h2>商品原图</h2>
        <label class="upload"><Upload :size="18"/>{{ file ? '更换图片' : '上传商品图片' }}
          <input type="file" aria-label="上传商品图片" accept="image/jpeg,image/png,image/webp" @change="select">
        </label>
        <small>JPG、PNG、WebP · 最大 10 MB / 2400 万像素</small>
        <img v-if="original" class="preview" :src="original" alt="商品原图">
        <button type="button" :disabled="!file || !!status" @click="extract"><Scissors :size="16"/>一键抠图</button>
        <p v-if="error" role="alert">{{ error }}</p><p v-if="status" role="status">{{ status }}</p>
      </section>
      <section><h2>透明背景预览</h2><div class="checker">
        <img v-if="result" :src="result" class="preview" alt="抠出的商品主体">
        <span v-else>抠图结果将在这里显示</span>
      </div><a v-if="result" :href="result" :download="file?.name.replace(/\.[^.]+$/, '') + '-主体.png'">下载透明 PNG</a></section>
    </div>
  </section>
</template>
<style scoped>
.cutout {max-width:1280px;margin:auto} h1 {margin:0;font-size:26px} h2 {margin:0 0 18px;font-size:17px}
p,small {color:#5e697c;line-height:1.6}.panes {display:grid;grid-template-columns:1fr 1fr;gap:20px;margin-top:20px}
.panes section {min-width:0;background:white;border:1px solid #dfe3ec;border-radius:12px;padding:22px}
.upload {display:flex;position:relative;align-items:center;justify-content:center;gap:10px;padding:16px;border:1px dashed #a59ddc;border-radius:8px;background:#f8f7ff}
.upload:focus-within{outline:2px solid #6656d7}.upload input{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer}
small {display:block;margin:8px 0 16px}.preview{width:100%;height:240px;object-fit:contain;display:block}
.checker {min-height:240px;display:grid;place-items:center;background:repeating-conic-gradient(#eeeef3 0 25%,#fff 0 50%) 0/18px 18px;border-radius:8px}.checker span {background:white;padding:6px 12px;color:#656d80}
button,a {display:inline-flex;align-items:center;gap:8px;border:0;border-radius:7px;background:#6557db;color:white;text-decoration:none;padding:10px 16px;margin-top:15px}
button:disabled{opacity:.5;cursor:default}[role=alert]{color:#9b3434}@media(max-width:850px){.panes{grid-template-columns:1fr}}
</style>
