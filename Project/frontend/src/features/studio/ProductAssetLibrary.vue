<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElImageViewer } from 'element-plus'
import { catalogApi, type Product } from '../../shared/api/catalog'
import { materialsApi, type Asset } from '../../shared/api/materials'

const props = defineProps<{ modelValue: string; disabled?: boolean; products?: Pick<Product, "id" | "name">[]; recent?: string[]; revision?: string | number }>()
const emit = defineEmits<{ 'update:modelValue': [id: string]; selected: [product: Product] }>()
const matches = ref<Product[]>([])
const options = computed(() => [...new Map([...(props.products ?? []), ...matches.value].map(p => [p.id, p])).values()])
const assets = ref<Asset[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = 24
const loading = ref(false)
const error = ref('')
const searchError = ref('')
const preview = ref('')
let searchId = 0
let requestId = 0

async function search(keyword = '') {
  const seq = ++searchId
  searchError.value = ''
  try {
    const result = await catalogApi.listProducts({ keyword, status: 'ACTIVE', pageSize: 100 })
    if (seq === searchId) matches.value = result.items
  } catch {
    if (seq === searchId) searchError.value = '商品搜索失败，请重试。'
  }
}
function select(id: string) {
  const product = matches.value.find(item => item.id === id)
  if (product) emit('selected', product)
  emit('update:modelValue', id || '')
}
async function load() {
  const seq = ++requestId
  assets.value = []
  total.value = 0
  error.value = ''
  loading.value = !!props.modelValue
  if (!props.modelValue) return
  try {
    const result = await materialsApi.list({ productId: props.modelValue, status: 'ACTIVE', page: page.value, pageSize })
    if (seq !== requestId) return
    assets.value = result.items.filter(item => item.mediaType === 'IMAGE')
    total.value = result.total
  } catch {
    if (seq === requestId) error.value = '素材加载失败'
  } finally {
    if (seq === requestId) loading.value = false
  }
}
watch(() => [props.modelValue, props.revision], () => {
  if (page.value !== 1) page.value = 1
  else void load()
}, { immediate: true })
watch(page, load)
const images = computed(() => props.modelValue
  ? assets.value.map(a => ({ url: a.fileUrl, name: a.name }))
  : (props.recent ?? []).map((url, i) => ({ url, name: '生成结果 ' + (i + 1) })))
</script>

<template>
  <section class="asset-library">
    <header><h2>资产库</h2>
      <el-select aria-label="资产库关联商品" placeholder="搜索关联商品" filterable clearable remote
        :remote-method="search" :disabled="disabled" :model-value="modelValue" @update:model-value="select"
        @visible-change="(open: boolean) => open && search()">
        <el-option v-for="p in options" :key="p.id" :value="p.id" :label="p.name" />
      </el-select>
      <el-button v-if="modelValue" link :disabled="loading" @click="load">刷新素材</el-button>
    </header>
    <p v-if="searchError" role="alert">{{ searchError }}</p>
    <p v-if="loading">正在加载素材…</p>
    <p v-else-if="error">{{ error }} <el-button link @click="load">重试</el-button></p>
    <div v-else-if="images.length" class="asset-grid">
      <button v-for="image in images" :key="image.url" type="button" :title="image.name + ' · 双击预览'"
        @dblclick="preview = image.url" @keydown.enter.prevent="preview = image.url">
        <img :src="image.url" :alt="image.name" loading="lazy"><span>{{ image.name }}</span>
      </button>
    </div>
    <p v-else>{{ modelValue ? '该商品暂无图片素材' : '选择商品可查看历史图片素材' }}</p>
    <el-pagination v-if="total > pageSize" v-model:current-page="page" :page-size="pageSize" :total="total" layout="prev, pager, next" />
    <ElImageViewer v-if="preview" :url-list="[preview]" teleported hide-on-click-modal @close="preview = ''" />
  </section>
</template>

<style scoped>
.asset-library { background:white; border:1px solid #e4e7ed; border-radius:12px; padding:20px; margin-top:16px; }
header { display:flex; align-items:center; flex-wrap:wrap; gap:16px; }
h2 { margin:0; font-size:16px; }
.el-select { width:220px; max-width:100%; }
p { font-size:13px; color:#697386; }
.asset-grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(96px,1fr)); gap:12px; margin:16px 0; }
button { min-width:0; text-align:left; border:0; padding:0; background:white; cursor:zoom-in; }
img { display:block; width:100%; aspect-ratio:1; object-fit:contain; background:#f7f8fb; border-radius:6px; }
span { display:block; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; margin-top:4px; }
</style>
