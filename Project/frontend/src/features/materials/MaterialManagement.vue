<script setup lang="ts">
import { isAxiosError } from 'axios'
import { onMounted, ref } from 'vue'
import PublicationButton from '../reviews/PublicationButton.vue'
import { ElImage, ElMessage, ElMessageBox } from 'element-plus'
import { Download, Upload } from 'lucide-vue-next'
import { materialsApi, type Asset } from '../../shared/api/materials'
import { catalogApi, type Product } from '../../shared/api/catalog'
import { campaignApi, type Campaign } from '../../shared/api/campaigns'
import { displayTime, errorMessage } from '../../shared/api/knowledge'
import { can, isPersonal } from '../../shared/workspace'
import ProjectArchive from '../workflows/ProjectArchive.vue'

const rows = ref<Asset[]>([])
const total = ref(0)
const loading = ref(false)
const uploading = ref(false)
const keyword = ref('')
const status = ref('ALL')
const page = ref(1)
const products = ref<Product[]>([])
const campaigns = ref<Campaign[]>([])
const productId = ref('')
const campaignId = ref('')
const editing = ref<Asset | null>(null)
const projectFiltered = ref(false)
let sequence = 0

async function load() {
  const request = ++sequence
  loading.value = true
  try {
    const result = await materialsApi.list({ keyword: keyword.value, status: status.value, page: page.value, pageSize: 20 })
    if (request !== sequence) return
    rows.value = result.items
    total.value = result.total
  } catch (e) {
    if (request === sequence) ElMessage.error(errorMessage(e))
  } finally {
    if (request === sequence) loading.value = false
  }
}

function search() { page.value = 1; void load() }

async function upload(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || uploading.value || !can('material.write')) return
  if (!file.size || file.size > 10 * 1024 * 1024 || !['image/jpeg','image/png','image/webp','image/gif'].includes(file.type)) {
    return ElMessage.warning('请选择 10 MB 以内的 JPG、PNG、WebP、GIF 图片')
  }
  uploading.value = true
  try {
    await materialsApi.upload(file, file.name, productId.value || undefined, campaignId.value || undefined)
    ElMessage.success('上传成功')
    keyword.value = ''
    status.value = 'ALL'
    search()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally { uploading.value = false }
}

async function save(row: Asset) {
  if (!row.editable || !can('material.write')) return
  try {
    await materialsApi.update(row)
    editing.value = null
    ElMessage.success('素材信息已保存')
    await load()
  } catch (error) { ElMessage.error(errorMessage(error)) }
}

async function remove(row: Asset) {
  try {
    await ElMessageBox.confirm(`确定永久删除“${row.name}”及其图片文件吗？历史任务中的这张图片也将无法查看，删除后不可恢复。`, '删除素材', {
      type: 'warning', confirmButtonText: '永久删除', cancelButtonText: '取消',
    })
  } catch { return }

  try {
    await materialsApi.delete(row.assetId)
    ElMessage.success('素材已删除')
  } catch (error) {
    if (!isAxiosError(error)) {
      ElMessage.error('删除失败，请稍后重试。')
      return
    }
    if (error.response?.status !== 404) {
      ElMessage.error(error.response?.data?.message || '删除失败，请检查网络后重试。')
      return
    }
    ElMessage.info('该素材已不存在，正在刷新列表。')
  }
  if (rows.value.length === 1 && page.value > 1) page.value--
  await load()
}

onMounted(() => {
  void load()
  if (can('catalog.read')) void catalogApi.listProducts({ status:'ACTIVE', pageSize:100 })
    .then(result => { products.value = result.items }).catch(e => ElMessage.error(errorMessage(e)))
  if (can('campaign.read')) void campaignApi.list({ status:'ACTIVE', pageSize:100 })
    .then(result => { campaigns.value = result.items }).catch(e => ElMessage.error(errorMessage(e)))
})
</script>

<template>
  <main class="materials">
    <header>
      <div>
        <h1>素材管理</h1>
        <p>{{ isPersonal ? '查看和管理个人空间的图片素材。' : '可预览和下载当前组织的共享素材。' }}</p>
      </div>
      <div v-if="can('material.write') && !projectFiltered" class="upload-area">
        <el-select v-model="productId" clearable placeholder="关联商品" aria-label="上传时关联商品">
          <el-option v-for="p in products" :key="p.id" :label="p.name" :value="p.id" />
        </el-select>
        <el-select v-if="can('campaign.read')" v-model="campaignId" clearable placeholder="关联活动" aria-label="上传时关联活动">
          <el-option v-for="c in campaigns" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <label class="upload">
          <input type="file" accept="image/jpeg,image/png,image/webp,image/gif" :disabled="uploading" @change="upload">
          <Upload :size="16" />{{ uploading ? '上传中…' : '上传图片' }}
        </label>
      </div>
    </header>
    <ProjectArchive v-if="can('workflow.read') && can('task.read')" mode="materials" @filter="projectFiltered = $event" />
    <el-card v-if="!projectFiltered" shadow="never">
      <div class="filters">
        <el-input v-model="keyword" placeholder="搜索素材名称" clearable @keyup.enter="search" @clear="search" />
        <el-select v-model="status" aria-label="使用状态" @change="search">
          <el-option label="使用中" value="ACTIVE" /><el-option label="已停用" value="INACTIVE" /><el-option label="全部" value="ALL" />
        </el-select>
        <el-button @click="search">搜索</el-button>
      </div>
      <el-skeleton v-if="loading" :rows="4" animated />
      <el-empty v-else-if="!rows.length" description="暂无素材" />
      <div v-else class="grid">
        <article v-for="row in rows" :key="row.assetId" class="asset">
          <el-image :src="row.fileUrl" :alt="row.name" fit="contain" :preview-src-list="[row.fileUrl]"
            preview-teleported hide-on-click-modal lazy />
          <div class="asset-info">
            <strong :title="row.name">{{ row.name }}</strong>
            <small>{{ (row.fileSize / 1024).toFixed(1) }} KB · {{ displayTime(row.createdAt) }}</small>
            <small>
              商品 · {{ products.find(p => p.id === row.productId)?.name || (row.productId ? '已关联' : '未关联') }}
              <template v-if="can('campaign.read')">
                / 活动 · {{ campaigns.find(c => c.id === row.campaignId)?.name || (row.campaignId ? '已关联' : '未关联') }}
              </template>
            </small>
            <div class="actions">
              <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ row.status === 'ACTIVE' ? '使用中' : '已停用' }}</el-tag>
              <a :href="row.fileUrl" :download="row.name" :aria-label="'下载' + row.name"><Download :size="14" />下载</a>
              <PublicationButton v-if="isPersonal && row.mediaType === 'IMAGE' && (row.status === 'ACTIVE' || row.published)"
                kind="images" :id="row.assetId" :published="row.published" @registered="row.published = true" />
              <template v-if="can('material.write') && row.editable && !row.published">
                <el-button link type="primary" @click="editing = {...row}">编辑</el-button>
                <el-button link @click="save({...row, status: row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'})">
                  {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
                </el-button>
                <el-button link type="danger" @click="remove(row)">删除</el-button>
              </template>
            </div>
          </div>
        </article>
      </div>
      <el-pagination v-if="total > 20" v-model:current-page="page" :page-size="20" :total="total"
        layout="prev,pager,next" @current-change="load" />
    </el-card>
    <el-dialog v-if="editing && can('material.write')" :model-value="true" title="编辑素材"
      width="min(520px, 94vw)" @close="editing = null">
      <el-form label-position="top">
        <el-form-item label="名称"><el-input v-model="editing.name" maxlength="200" /></el-form-item>
        <el-form-item label="关联商品">
          <el-select v-model="editing.productId" clearable placeholder="未关联">
            <el-option v-for="p in products" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="can('campaign.read')" label="关联活动">
          <el-select v-model="editing.campaignId" clearable placeholder="未关联">
            <el-option v-for="c in campaigns" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="标签（JSON 数组）">
          <el-input v-model="editing.tags" placeholder='例如 ["夏日","主图"]' />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editing = null">取消</el-button>
        <el-button type="primary" @click="save(editing)">保存</el-button>
      </template>
    </el-dialog>
  </main>
</template>

<style scoped>
.materials { max-width:1400px; margin:auto }
header,.upload-area,.filters,.actions { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
header { justify-content:space-between; margin-bottom:22px }
header h1 { margin:0 0 8px; font-size:24px }
header p { color:var(--el-text-color-secondary); margin:0; font-size:13px }
.upload-area .el-select { width:170px }
.upload { background:#6558f5; color:white; border-radius:8px; padding:10px 18px; cursor:pointer; position:relative }
.upload input { position:absolute; inset:0; opacity:0; width:100%; cursor:pointer }
.upload:focus-within { outline:2px solid var(--el-color-primary); outline-offset:3px }
.filters { margin-bottom:20px }
.filters .el-input { max-width:320px }
.filters .el-select { width:140px }
.grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(min(260px,100%),1fr)); gap:18px }
.asset { border:1px solid var(--el-border-color-light); border-radius:10px; overflow:hidden }
.asset .el-image { width:100%; height:170px; background:var(--el-fill-color-light) }
.asset-info { padding:12px }
.asset-info strong,.asset-info small { display:block; overflow:hidden; white-space:nowrap; text-overflow:ellipsis }
.asset-info small { color:var(--el-text-color-secondary); margin:6px 0 10px }
.actions a,.upload { display:inline-flex; align-items:center; gap:4px; font-size:14px }
.actions a { color:var(--el-color-primary); text-decoration:none }
.actions .el-button { margin-left:0 }
.el-pagination { justify-content:flex-end; margin-top:20px }
</style>
