<script setup lang="ts">
import { computed, ref } from 'vue'
import { Image as ImageIcon } from 'lucide-vue-next'
import type { StudioTool } from './tools'
import MaterialInput from './MaterialInput.vue'
const props = defineProps<{ tool: Exclude<StudioTool, { key: 'copy' | 'cutout' }> }>()
const link = ref('')
const validLink = computed(() => {
  try { return ['http:', 'https:'].includes(new URL(link.value).protocol) } catch { return false }
})
const outputs = computed(() => props.tool.key === 'details' ? ['商品主图', '商品详情图'] :
  [props.tool.key === 'remix' ? '同品类宣传图' : props.tool.key === 'watermark' ? '去水印图片' : '精修成品'])
const action = computed(() => ({ details:'开始生成', remix:'生成同品类宣传图', watermark:'一键去水印', retouch:'开始精修' })[props.tool.key])
</script>
<template>
  <section class="image-tool">
    <h1>{{ tool.title }}</h1><p>{{ tool.description }}</p>
    <div class="columns">
      <section class="pane"><h2>{{ tool.key === 'remix' ? '参考商品' : '商品原图' }}</h2>
        <template v-if="tool.key === 'remix'">
          <label for="reference-url">爆款商品链接</label>
          <input id="reference-url" type="url" v-model.trim="link" placeholder="https://" :aria-invalid="!!link && !validLink">
          <small v-if="link && !validLink" role="alert">请输入完整的 HTTP 或 HTTPS 商品链接。</small>
        </template>
        <MaterialInput v-else />
        <p class="status" role="status">{{ tool.key === 'details' ? 'AI 分析和图片生成服务待接入。接入后可先分析原图，再生成主图和详情图。' :
          tool.key === 'remix' ? '链接解析和宣传图生成服务待接入。' : '图片编辑服务待接入，已上传的原图可在素材管理中查看。' }}</p>
        <div class="actions"><button v-if="tool.key === 'details'" disabled>AI 分析</button><button disabled>{{ action }}</button></div>
      </section>
      <section class="pane"><h2>输出预览</h2>
        <div class="outputs"><div v-for="output in outputs" :key="output"><ImageIcon :size="27"/><strong>{{ output }}</strong><small>暂无结果</small></div></div>
      </section>
    </div>
  </section>
</template>
<style scoped>
.image-tool {max-width:1280px;margin:auto} h1 {margin:0 0 8px;font-size:26px} p,small {color:#606a7b;line-height:1.65}
.columns {display:grid;grid-template-columns:minmax(260px, .8fr) minmax(0,1.2fr);gap:20px;margin-top:22px}
.pane {background:white;border:1px solid #dee3eb;border-radius:12px;padding:22px;min-width:0}
h2 {font-size:17px;margin:0 0 20px}label {display:block;margin-bottom:8px}
input {width:100%;padding:10px;border:1px solid #c9ced9;border-radius:6px}
.status {font-size:13px;margin:18px 0}.actions {display:flex;gap:10px}
button {padding:9px 15px;border:1px solid #d8dce5;background:#f2f3f7;color:#656f82;border-radius:6px;cursor:default}
.outputs {display:grid;grid-template-columns:repeat(auto-fit,minmax(min(150px,100%),1fr));gap:12px}
.outputs div {min-height:180px;background:#f7f8fb;border:1px dashed #d9dfeb;border-radius:8px;display:flex;flex-direction:column;gap:9px;align-items:center;justify-content:center;color:#748095}
.outputs strong {color:#475267}
@media(max-width:850px){.columns{grid-template-columns:1fr}}
</style>
