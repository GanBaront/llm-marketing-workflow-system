<script setup lang="ts">
import { can } from '../../shared/workspace'
// 组件职责：品牌管理页，以表格分页展示品牌资料，支持按关键词和状态筛选，并通过弹窗新建/编辑品牌（名称、定位、语气、视觉规范、状态）。
// 主要交互：搜索与状态筛选、分页加载、打开弹窗填写表单并保存到后端。
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, vLoading } from 'element-plus'
import { catalogApi, type Brand, type BrandInput } from '../../shared/api/catalog'

const items = ref<Brand[]>([])
const loading = ref(false)
const saving = ref(false)
const keyword = ref('')
const status = ref('ALL')
const page = ref(1)
const pageSize = 20
const total = ref(0)
const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const form = reactive<BrandInput>(emptyForm())

function emptyForm(): BrandInput {
  return { name: '', description: '', positioning: '', tone: '', visualGuidelines: '', status: 'ACTIVE' }
}

async function load() {
  loading.value = true
  try {
    const result = await catalogApi.listBrands({ keyword: keyword.value || undefined, status: status.value, page: page.value, pageSize })
    items.value = result.items
    total.value = result.total
  } catch {
    ElMessage.error('品牌资料加载失败，请检查业务服务后重试')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, emptyForm())
  dialogVisible.value = true
}

function openEdit(item: Brand) {
  editingId.value = item.id
  Object.assign(form, {
    name: item.name,
    description: item.description ?? '',
    positioning: item.positioning ?? '',
    tone: item.tone ?? '',
    visualGuidelines: item.visualGuidelines ?? '',
    status: item.status,
  })
  dialogVisible.value = true
}

async function save() {
  if (!form.name.trim()) return ElMessage.warning('请填写品牌名称')
  saving.value = true
  try {
    await catalogApi.saveBrand(editingId.value, { ...form, name: form.name.trim() })
    ElMessage.success(editingId.value ? '品牌资料已更新' : '品牌已创建')
    dialogVisible.value = false
    await load()
  } catch {
    ElMessage.error('保存失败，请检查字段内容和业务服务')
  } finally {
    saving.value = false
  }
}

function search() { page.value = 1; void load() }
onMounted(load)
</script>

<template>
  <div class="catalog-page">
    <header class="page-heading">
      <div><span class="eyebrow">品牌资料库</span><h1>品牌管理</h1><p>查看品牌定位、语气和视觉规范。</p></div>
      <el-button v-if="can('catalog.write')" type="primary" @click="openCreate">新建品牌</el-button>
    </header>

    <section class="filter-bar">
      <el-input v-model="keyword" clearable placeholder="搜索品牌名称" @keyup.enter="search" />
      <el-select v-model="status" @change="search"><el-option label="全部状态" value="ALL" /><el-option label="启用" value="ACTIVE" /><el-option label="停用" value="INACTIVE" /></el-select>
      <el-button @click="search">查询</el-button>
      <router-link class="related-link" to="/products">前往商品管理</router-link>
    </section>

    <section class="table-card" v-loading="loading">
      <el-table :data="items" row-key="id" empty-text="暂无品牌资料。">
        <el-table-column prop="name" label="品牌名称" min-width="180"><template #default="scope"><strong>{{ scope.row.name }}</strong></template></el-table-column>
        <el-table-column prop="positioning" label="品牌定位" min-width="220" show-overflow-tooltip />
        <el-table-column prop="tone" label="品牌语气" min-width="140" />
        <el-table-column prop="status" label="状态" width="100"><template #default="scope"><el-tag :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'" effect="light">{{ scope.row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag></template></el-table-column>
        <el-table-column label="操作" width="100" fixed="right"><template #default="scope"><el-button link type="primary" @click="openEdit(scope.row)">{{ can('catalog.write') ? '编辑' : '详情' }}</el-button></template></el-table-column>
      </el-table>
      <div v-if="total > pageSize" class="pagination"><el-pagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="prev, pager, next" @current-change="load" /></div>
    </section>

    <el-dialog v-model="dialogVisible" :title="can('catalog.write') ? (editingId ? '编辑品牌' : '新建品牌') : '品牌详情'" width="620px" destroy-on-close>
      <el-form label-position="top" class="brand-form" :disabled="!can('catalog.write')">
        <el-form-item label="品牌名称" required><el-input v-model="form.name" maxlength="120" show-word-limit placeholder="例如：晨光森林" /></el-form-item>
        <div class="form-grid"><el-form-item label="品牌定位"><el-input v-model="form.positioning" maxlength="500" type="textarea" :rows="2" placeholder="描述品牌希望传达的价值" /></el-form-item><el-form-item label="品牌语气"><el-input v-model="form.tone" maxlength="120" placeholder="例如：清新自然、专业可信" /></el-form-item></div>
        <el-form-item label="品牌介绍"><el-input v-model="form.description" maxlength="5000" type="textarea" :rows="3" placeholder="简要介绍品牌" /></el-form-item>
        <el-form-item label="视觉规范"><el-input v-model="form.visualGuidelines" maxlength="5000" type="textarea" :rows="3" placeholder="记录颜色、字体、视觉风格等规范" /></el-form-item>
        <el-form-item label="状态"><el-select v-model="form.status"><el-option label="启用" value="ACTIVE" /><el-option label="停用" value="INACTIVE" /></el-select></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogVisible = false">{{ can('catalog.write') ? '取消' : '关闭' }}</el-button><el-button v-if="can('catalog.write')" type="primary" :loading="saving" @click="save">保存品牌</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.catalog-page{max-width:1440px;margin:0 auto}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;margin-bottom:22px}.page-heading h1{font-size:22px;margin:8px 0 6px}.page-heading p{color:$text-secondary;margin:0;font-size:13px}.eyebrow{font-size:12px;color:$brand;font-weight:600}.filter-bar{display:flex;gap:10px;align-items:center;margin-bottom:16px}.filter-bar .el-input{width:260px}.filter-bar .el-select{width:150px}.related-link{margin-left:auto;color:$brand;text-decoration:none;font-size:13px}.table-card{background:$surface;border:1px solid $border;border-radius:10px;padding:14px 18px 8px;box-shadow:0 2px 12px rgba(30,40,80,.04)}.pagination{display:flex;justify-content:flex-end;padding:14px 0 6px}.brand-form{padding:4px 4px 0}.form-grid{display:grid;grid-template-columns:1fr 1fr;gap:16px}.brand-form .el-select{width:100%}@media(max-width:700px){.page-heading{align-items:flex-start;gap:16px}.filter-bar{flex-wrap:wrap}.filter-bar .el-input{width:100%}.related-link{margin-left:0}.form-grid{grid-template-columns:1fr;gap:0}}
</style>
