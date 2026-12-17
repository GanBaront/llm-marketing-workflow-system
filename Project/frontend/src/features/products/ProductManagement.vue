<script setup lang="ts">
import { can } from '../../shared/workspace'
import { useRoute as useNoticeRoute } from 'vue-router'
import { watch as watchNotice } from 'vue'
// 组件职责：商品管理页，以表格分页展示商品档案，支持按名称、品牌、状态筛选，并通过弹窗新建/编辑商品（名称、品牌、分类、主图、状态、演示标记）。
// 主要交互：筛选与分页查询、打开商品编辑弹窗、点击"已确认事实"列打开 ProductFactsDialog 管理商品事实。
import { computed, onMounted, reactive, ref, watchEffect } from 'vue'
import { isAxiosError } from 'axios'
import { ElImageViewer, ElMessage, vLoading } from 'element-plus'
import { materialsApi } from '../../shared/api/materials'
import ProductFactsDialog from './ProductFactsDialog.vue'
import { catalogApi, type Brand, type Product, type ProductInput } from '../../shared/api/catalog'

const items = ref<Product[]>([])
const brands = ref<Brand[]>([])
const loading = ref(false)
const saving = ref(false)
const keyword = ref('')
const brandId = ref('')
const status = ref('ALL')
const page = ref(1)
const pageSize = 20
const total = ref(0)
const dialogVisible = ref(false)
const factsVisible = ref(false)
const editingId = ref<string | null>(null)
const factsProduct = ref<Pick<Product,'id'|'name'> | null>(null)
const form = reactive<ProductInput>(emptyForm())

const pendingImage = ref<File | null>(null)
const originalImage = ref('')
const removeImageAssetId = ref<string>()
const savedAsset = computed(() => /^\/api\/v1\/materials\/(ast_[a-f0-9]{16})\/file(?:\?workspaceId=[\w-]+)?$/.exec(originalImage.value)?.[1])

function markImageForRemoval() {
  removeImageAssetId.value = savedAsset.value
  form.imageUrl = ''
}

const fileInput = ref<HTMLInputElement>()

const localPreview = ref('')
const viewerOpen = ref(false)
const previewUrl = computed(() => localPreview.value || form.imageUrl.trim())

watchEffect((onCleanup) => {
  const file = dialogVisible.value && pendingImage.value
  localPreview.value = file ? URL.createObjectURL(file) : ''
  if (localPreview.value) {
    const url = localPreview.value
    onCleanup(() => URL.revokeObjectURL(url))
  }
})

function chooseImage(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!['image/jpeg', 'image/png', 'image/webp', 'image/gif'].includes(file.type)) {
    return ElMessage.warning('请选择 JPG、PNG、WebP 或 GIF 图片')
  }
  if (!file.size || file.size > 10 * 1024 * 1024) return ElMessage.warning('图片不能为空且不能超过 10 MB')
  pendingImage.value = file
}

function emptyForm(): ProductInput {
  return { name: '', brandId: null, category: '', imageUrl: '', status: 'ACTIVE', demo: false }
}

async function load() {
  loading.value = true
  try {
    const result = await catalogApi.listProducts({ keyword: keyword.value || undefined, brandId: brandId.value || undefined, status: status.value, page: page.value, pageSize })
    items.value = result.items
    total.value = result.total
  } catch { ElMessage.error('商品资料加载失败，请检查业务服务后重试') }
  finally { loading.value = false }
}

async function loadBrands() {
  try { brands.value = (await catalogApi.listBrands({ status: 'ALL', page: 1, pageSize: 100 })).items }
  catch { ElMessage.error('品牌列表加载失败') }
}

function search() { page.value = 1; void load() }
function openCreate() { originalImage.value = ''; removeImageAssetId.value = undefined; pendingImage.value = null; editingId.value = null; Object.assign(form, emptyForm()); dialogVisible.value = true }
function openEdit(item: Product) {
  pendingImage.value = null
  originalImage.value = item.imageUrl ?? ''
  removeImageAssetId.value = undefined
  editingId.value = item.id
  Object.assign(form, { name: item.name, brandId: item.brandId, category: item.category ?? '', imageUrl: item.imageUrl ?? '', status: item.status, demo: item.demo })
  dialogVisible.value = true
}
function openFacts(item: Product) { factsProduct.value = item; factsVisible.value = true }

async function save() {
  if (saving.value) return
  if (!form.name.trim()) return ElMessage.warning('请填写商品名称')
  saving.value = true
  try {
    if (pendingImage.value) {
      try {
        const image = await materialsApi.upload(pendingImage.value, form.name.trim().slice(0, 196) + ' · 主图', editingId.value ?? undefined)
        form.imageUrl = image.fileUrl
        pendingImage.value = null
      } catch {
        ElMessage.error('主图上传失败，请检查图片和网络后重试')
        return
      }
    }
    await catalogApi.saveProduct(editingId.value, { ...form, removeImageAssetId: form.imageUrl === originalImage.value ? undefined : removeImageAssetId.value, name: form.name.trim(), brandId: form.brandId || null })
    ElMessage.success(editingId.value ? '商品资料已更新' : '商品已创建')
    dialogVisible.value = false
    await load()
  } catch (error) { ElMessage.error(isAxiosError(error) && error.response?.data?.message || '保存失败，请检查关联品牌和字段内容') }
  finally { saving.value = false }
}

onMounted(() => { void Promise.all([load(), loadBrands()]) })
const noticeRoute=useNoticeRoute()
watchNotice(()=>noticeRoute.query.facts,id=>{
  if(typeof id==='string'){factsProduct.value={id,name:'商品资料'};factsVisible.value=true}
},{immediate:true})
</script>

<template>
  <div class="catalog-page">
    <header class="page-heading">
      <div><span class="eyebrow">商品资料库</span><h1>商品管理</h1><p>查看商品档案和可追溯事实，已确认资料会用于文案生成。</p></div>
      <div class="heading-actions"><router-link to="/brands">品牌管理</router-link><el-button v-if="can('catalog.write')" type="primary" @click="openCreate">新建商品</el-button></div>
    </header>

    <section class="filter-bar">
      <el-input v-model="keyword" clearable placeholder="搜索商品名称" @keyup.enter="search" />
      <el-select v-model="brandId" clearable placeholder="全部品牌" @change="search"><el-option v-for="brand in brands" :key="brand.id" :label="brand.name" :value="brand.id" /></el-select>
      <el-select v-model="status" @change="search"><el-option label="全部状态" value="ALL" /><el-option label="启用" value="ACTIVE" /><el-option label="停用" value="INACTIVE" /></el-select>
      <el-button @click="search">查询</el-button>
    </section>

    <section class="table-card" v-loading="loading">
      <el-table :data="items" row-key="id" empty-text="暂无商品资料。">
        <el-table-column label="商品" min-width="220"><template #default="scope"><div class="product-name"><strong>{{ scope.row.name }}</strong><el-tag v-if="scope.row.demo" size="small" type="warning" effect="plain">演示</el-tag></div><small>{{ scope.row.id }}</small></template></el-table-column>
        <el-table-column prop="brandName" label="品牌" min-width="150" />
        <el-table-column prop="category" label="分类" min-width="120" />
        <el-table-column label="已确认事实" width="125"><template #default="scope"><el-button link type="primary" @click="openFacts(scope.row)">{{ scope.row.confirmedFactCount }} 条 · {{ can('catalog.write') ? '管理' : '查看' }}</el-button></template></el-table-column>
        <el-table-column prop="status" label="状态" width="95"><template #default="scope"><el-tag :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'" effect="light">{{ scope.row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag></template></el-table-column>
        <el-table-column v-if="can('catalog.write')" label="操作" width="90" fixed="right"><template #default="scope"><el-button link type="primary" @click="openEdit(scope.row)">编辑</el-button></template></el-table-column>
      </el-table>
      <div v-if="total > pageSize" class="pagination"><el-pagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="prev, pager, next" @current-change="load" /></div>
    </section>

    <el-dialog v-if="can('catalog.write')" v-model="dialogVisible" :title="editingId ? '编辑商品' : '新建商品'" width="620px" :show-close="!saving" :close-on-click-modal="!saving" :close-on-press-escape="!saving && !viewerOpen" destroy-on-close>
      <el-form label-position="top" class="product-form" :disabled="saving">
        <el-form-item label="商品名称" required><el-input v-model="form.name" maxlength="200" show-word-limit placeholder="填写商品名称" /></el-form-item>
        <div class="form-grid"><el-form-item label="关联品牌"><el-select v-model="form.brandId" clearable placeholder="选择品牌"><el-option v-for="brand in brands.filter(item => item.status === 'ACTIVE')" :key="brand.id" :label="brand.name" :value="brand.id" /></el-select></el-form-item><el-form-item label="商品分类"><el-input v-model="form.category" maxlength="120" placeholder="例如：饮品" /></el-form-item></div>
        <el-form-item label="商品主图">
          <el-input v-if="!pendingImage" v-model="form.imageUrl" :clearable="!savedAsset || form.imageUrl !== originalImage" maxlength="1000" placeholder="填写图片 URL，或选择本地图片" />
          <span v-else class="image-filename">{{ pendingImage.name }}</span>
          <button v-if="previewUrl" type="button" class="main-image-preview" aria-label="放大查看商品主图" @click="viewerOpen = true">
            <img :src="previewUrl" alt="商品主图" />
          </button>
          <ElImageViewer v-if="viewerOpen && previewUrl" :url-list="[previewUrl]" teleported hide-on-click-modal @close="viewerOpen = false" />
          <div v-if="can('material.write')" class="image-actions">
            <input ref="fileInput" hidden type="file" accept="image/jpeg,image/png,image/webp,image/gif" @change="chooseImage" />
            <el-button @click="fileInput?.click()">{{ pendingImage ? '重新选择' : '选择本地图片' }}</el-button>
            <el-button v-if="pendingImage" link @click="pendingImage = null">取消选择</el-button>
            <el-button v-if="!pendingImage && savedAsset && form.imageUrl === originalImage" type="danger" plain @click="markImageForRemoval">删除已上传图片</el-button>
            <small v-if="removeImageAssetId && form.imageUrl !== originalImage">保存商品后删除原图，共用图片将保留。</small>
            <small>JPG、PNG、WebP、GIF，最大 10 MB</small>
          </div>
        </el-form-item>
        <div class="form-grid"><el-form-item label="状态"><el-select v-model="form.status"><el-option label="启用" value="ACTIVE" /><el-option label="停用" value="INACTIVE" /></el-select></el-form-item><el-form-item label="资料标记"><el-checkbox v-model="form.demo">演示商品资料</el-checkbox></el-form-item></div>
      </el-form>
      <template #footer><el-button :disabled="saving" @click="dialogVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存商品</el-button></template>
    </el-dialog>

    <ProductFactsDialog v-if="factsProduct" :key="factsProduct.id" v-model="factsVisible" :product-id="factsProduct.id" :product-name="factsProduct.name" />
  </div>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.main-image-preview { display: block; width: 100px; height: 100px; padding: 3px; margin-top: 8px; border: 1px solid $border; border-radius: 6px; background: $surface; cursor: zoom-in; }
.main-image-preview img { display: block; width: 100%; height: 100%; object-fit: contain; }
.image-actions { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; width: 100%; margin-top: 8px; }
.image-actions small { color: $text-secondary; }
.image-filename { width: 100%; overflow-wrap: anywhere; }
.catalog-page{max-width:1440px;margin:0 auto}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;margin-bottom:22px}.page-heading h1{font-size:22px;margin:8px 0 6px}.page-heading p{color:$text-secondary;margin:0;font-size:13px}.eyebrow{font-size:12px;color:$brand;font-weight:600}.heading-actions{display:flex;align-items:center;gap:18px}.heading-actions>a{font-size:13px;color:$brand;text-decoration:none}.filter-bar{display:flex;gap:10px;align-items:center;margin-bottom:16px}.filter-bar .el-input{width:260px}.filter-bar .el-select{width:170px}.table-card{background:$surface;border:1px solid $border;border-radius:10px;padding:14px 18px 8px;box-shadow:0 2px 12px rgba(30,40,80,.04)}.product-name{display:flex;align-items:center;gap:8px}.product-name small,.el-table small{display:block;color:$text-muted;font-size:11px;margin-top:4px}.pagination{display:flex;justify-content:flex-end;padding:14px 0 6px}.product-form{padding:4px 4px 0}.form-grid{display:grid;grid-template-columns:1fr 1fr;gap:16px}.product-form .el-select{width:100%}@media(max-width:760px){.page-heading{align-items:flex-start;gap:14px;flex-direction:column}.filter-bar{flex-wrap:wrap}.filter-bar .el-input,.filter-bar .el-select{width:100%}.form-grid{grid-template-columns:1fr;gap:0}}
</style>
