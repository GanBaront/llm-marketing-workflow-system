<script setup lang="ts">
import { ref } from 'vue'
import { remixApi, asDataUrl, type ParsedImage } from '../../shared/api/remix'
import { message } from './projects'

defineProps<{ url?: string; locked: boolean }>()
const emit = defineEmits<{ preview: [url: string]; change: [file?: File] }>()
const link = ref('')
const candidates = ref<ParsedImage[]>([])
const parsing = ref(false)
const error = ref('')
function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (file) emit('change', file)
  input.value = ''
}
async function parse() {
  candidates.value = []
  error.value = ''
  try {
    if (!/^https?:\/\//i.test(link.value.trim())) throw new Error('请输入完整的 http 或 https 商品链接')
    parsing.value = true
    candidates.value = (await remixApi.parseLink(link.value.trim())).images
    if (!candidates.value.length) error.value = '未解析到图片，可上传参考图'
  } catch (e) { error.value = message(e) }
  finally { parsing.value = false }
}
function choose(image: ParsedImage) {
  const bytes = Uint8Array.from(atob(image.jpeg), char => char.charCodeAt(0))
  emit('change', new File([bytes], '样式参考图.jpg', { type: 'image/jpeg' }))
}
</script>
<template>
  <fieldset :disabled="locked">
    <legend>样式参考图</legend>
    <small>默认使用「布局参考」，跟随参考图的文字排版。如需无字图，请在创作提示词中注明。</small>
    <div v-if="url" class="current"><img :src="url" alt="当前参考图" title="双击预览参考图" @dblclick.stop="emit('preview',url)"/><button type="button" @click="emit('change')">移除参考图</button></div>
    <label>上传参考图<input type="file" accept="image/png,image/jpeg,image/webp" @change="upload"/></label>
    <label>参考商品链接<input v-model="link" type="url" placeholder="粘贴商品页面链接" :disabled="parsing" @input="candidates=[];error=''" @keydown.enter.prevent="!parsing && parse()"/></label>
    <button type="button" :disabled="parsing || !link.trim()" @click="parse">{{parsing?'解析中…':'解析链接'}}</button>
    <p v-if="error" role="alert">{{error}}</p>
    <div v-if="candidates.length" class="choices"><button v-for="(image,i) in candidates" :key="i" type="button" @click="choose(image)"><img :src="asDataUrl(image.jpeg)" :alt="'选用参考图 '+(i+1)"/></button></div>
  </fieldset>
</template>
<style scoped>
fieldset{min-width:0;margin:12px 0;padding:8px;border:1px solid #555563;border-radius:6px}
legend,label{font-size:13px}label,input{display:block}input{box-sizing:border-box;width:100%;margin:5px 0 8px}
.current img{cursor:zoom-in;max-height:100px;object-fit:contain}.choices{display:grid;grid-template-columns:repeat(3,1fr);gap:4px;margin-top:8px}
.choices button{padding:2px}.choices img{width:100%;height:60px;object-fit:contain}p{font-size:12px}
</style>
