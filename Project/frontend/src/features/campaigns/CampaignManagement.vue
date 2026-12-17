<script setup lang="ts">
import { can } from '../../shared/workspace'
import { useRoute as useNoticeRoute } from 'vue-router'
import { watch as watchNotice } from 'vue'
// 组件职责：营销活动管理页，以表格分页展示活动列表，支持按关键词、商品、状态筛选，并承载新建/编辑弹窗与活动详情抽屉。
// 主要交互：筛选与分页、打开编辑器对话框保存活动、查看详情抽屉、从活动跳转生成工作台发起文案创作。
import { onMounted, ref } from 'vue'
import { ElMessage, vLoading } from 'element-plus'
import { CalendarDays } from 'lucide-vue-next'
import CampaignEditorDialog from './CampaignEditorDialog.vue'
import { errorMessage } from '../../shared/api/knowledge'
import { campaignApi, type Campaign, type CampaignInput, type CampaignStatus } from '../../shared/api/campaigns'
import { catalogApi, type Product } from '../../shared/api/catalog'

const items = ref<Campaign[]>([])
const products = ref<Product[]>([])
const loading = ref(false)
const keyword = ref('')
const productId = ref('')
const status = ref('ALL')
const page = ref(1)
const pageSize = 20
const total = ref(0)
const detailVisible = ref(false)
const selectedCampaign = ref<Campaign | null>(null)
const editorOpen = ref(false)
const saving = ref(false)
const editing = ref<Campaign | null>(null)

function edit(campaign: Campaign | null) {
  editing.value = campaign
  detailVisible.value = false
  editorOpen.value = true
}

async function save(payload: CampaignInput) {
  if (saving.value || !can('campaign.write')) return
  saving.value = true
  try {
    await campaignApi.save(editing.value?.id ?? null, payload)
    editorOpen.value = false
    ElMessage.success('活动已保存')
    if (!editing.value) {
      keyword.value = productId.value = ''
      status.value = 'ALL'
      page.value = 1
    }
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally { saving.value = false }
}

const statusLabels: Record<CampaignStatus, string> = {
  DRAFT: '草稿', ACTIVE: '进行中', COMPLETED: '已完成', ARCHIVED: '已归档',
}
function statusTag(value: CampaignStatus) {
  return ({ DRAFT: 'info', ACTIVE: 'success', COMPLETED: 'warning', ARCHIVED: 'info' } as const)[value]
}
function statusLabel(value: string) { return statusLabels[value as CampaignStatus] ?? value }
function formatDate(value: string | null) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '未设置'
}

async function load() {
  loading.value = true
  try {
    const result = await campaignApi.list({ keyword: keyword.value.trim() || undefined,
      productId: productId.value || undefined, status: status.value, page: page.value, pageSize })
    items.value = result.items
    total.value = result.total
  } catch { ElMessage.error('活动列表加载失败，请检查业务服务后重试') }
  finally { loading.value = false }
}

async function loadProducts() {
  try { products.value = (await catalogApi.listProducts({ status: 'ALL', page: 1, pageSize: 100 })).items }
  catch { ElMessage.error('商品筛选项加载失败') }
}

function search() { page.value = 1; void load() }
async function openDetail(campaign: Pick<Campaign,'id'>) {
  try { selectedCampaign.value = await campaignApi.get(campaign.id); detailVisible.value = true }
  catch { ElMessage.error('活动详情加载失败') }
}

onMounted(() => { void Promise.all([load(), loadProducts()]) })
const noticeRoute=useNoticeRoute()
watchNotice(()=>noticeRoute.query.campaign,id=>{ if(typeof id==='string') void openDetail({id}) },{immediate:true})
</script>

<template>
  <div class="campaign-page">
    <header class="page-heading">
      <div><span class="eyebrow">活动策划</span><h1>营销活动</h1><p>查看活动的商品、渠道和创作要求。</p></div>
      <el-button v-if="can('campaign.write')" type="primary" @click="edit(null)">新建活动</el-button>
    </header>

    <section class="filter-bar">
      <el-input v-model="keyword" clearable placeholder="搜索活动或商品名称" @keyup.enter="search" />
      <el-select v-model="productId" clearable filterable placeholder="全部商品" @change="search"><el-option v-for="product in products" :key="product.id" :label="product.name" :value="product.id" /></el-select>
      <el-select v-model="status" @change="search"><el-option label="全部状态" value="ALL" /><el-option label="草稿" value="DRAFT" /><el-option label="进行中" value="ACTIVE" /><el-option label="已完成" value="COMPLETED" /><el-option label="已归档" value="ARCHIVED" /></el-select>
      <el-button @click="search">筛选</el-button>
    </section>

    <section class="table-card" v-loading="loading">
      <el-table :data="items" row-key="id" empty-text="暂无营销活动。">
        <el-table-column label="活动名称" min-width="220"><template #default="scope"><button class="campaign-link" @click="openDetail(scope.row)">{{ scope.row.name }}</button><small>{{ scope.row.id }}</small></template></el-table-column>
        <el-table-column label="关联商品" min-width="190"><template #default="scope"><span>{{ scope.row.productName }}</span><el-tag v-if="scope.row.productDemo" size="small" type="warning" effect="plain">演示</el-tag></template></el-table-column>
        <el-table-column prop="objective" label="营销目标" min-width="220" show-overflow-tooltip />
        <el-table-column label="渠道" min-width="180"><template #default="scope"><div class="channel-tags"><el-tag v-for="channel in scope.row.channels.slice(0, 2)" :key="channel" size="small" effect="plain">{{ channel }}</el-tag><span v-if="scope.row.channels.length > 2">+{{ scope.row.channels.length - 2 }}</span></div></template></el-table-column>
        <el-table-column label="状态" width="105"><template #default="scope"><el-tag :type="statusTag(scope.row.status)" effect="light">{{ statusLabel(scope.row.status) }}</el-tag></template></el-table-column>
        <el-table-column label="活动时间" min-width="190"><template #default="scope"><span class="date-cell"><CalendarDays :size="14" />{{ scope.row.startAt ? formatDate(scope.row.startAt) : '未设置' }}</span></template></el-table-column>
        <el-table-column label="操作" width="205" fixed="right"><template #default="scope"><el-button link type="primary" @click="openDetail(scope.row)">详情</el-button>
          <el-button v-if="can('campaign.write')" link type="primary" @click="edit(scope.row)">编辑</el-button>
        </template></el-table-column>
      </el-table>
      <div v-if="total > pageSize" class="pagination"><el-pagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="total, prev, pager, next" @current-change="load" /></div>
    </section>


    <CampaignEditorDialog v-if="can('campaign.write')" v-model="editorOpen" :campaign="editing"
      :products="products" :saving="saving" @save="save" />
    <el-drawer v-model="detailVisible" title="活动详情" size="min(560px, 94vw)">
      <div v-if="selectedCampaign" class="detail-panel">
        <div class="detail-title"><h2>{{ selectedCampaign.name }}</h2><el-tag :type="statusTag(selectedCampaign.status)">{{ statusLabels[selectedCampaign.status] }}</el-tag></div>
        <div class="detail-grid"><small>关联商品</small><span>{{ selectedCampaign.productName }}<el-tag v-if="selectedCampaign.productDemo" size="small" type="warning" effect="plain">演示</el-tag></span><small>营销目标</small><span>{{ selectedCampaign.objective }}</span><small>目标客群</small><span>{{ selectedCampaign.targetAudience }}</span><small>营销渠道</small><span>{{ selectedCampaign.channels.join('、') }}</span><small>活动主题</small><span>{{ selectedCampaign.theme }}</span><small>文案风格</small><span>{{ selectedCampaign.copyTone }}</span><small>额外要求</small><span>{{ selectedCampaign.requirements || '无' }}</span><small>活动时间</small><span>{{ formatDate(selectedCampaign.startAt) }} 至 {{ formatDate(selectedCampaign.endAt) }}</span></div>
        <div v-if="can('campaign.write') || can('create')" class="detail-actions">
          <el-button v-if="can('campaign.write')" @click="edit(selectedCampaign)">编辑活动</el-button>
          <router-link v-if="can('create') && ['DRAFT','ACTIVE'].includes(selectedCampaign.status)"
            :to="{ path: '/generation/copy', query: { campaignId: selectedCampaign.id } }">生成宣传文案</router-link>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.campaign-page{max-width:1440px;margin:0 auto}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;margin-bottom:22px}.page-heading h1{font-size:22px;margin:8px 0 6px}.page-heading p{color:$text-secondary;margin:0;font-size:13px}.eyebrow{font-size:12px;color:$brand;font-weight:600}.filter-bar{display:flex;gap:10px;align-items:center;margin-bottom:16px}.filter-bar .el-input{width:280px}.filter-bar .el-select{width:190px}.table-card{background:$surface;border:1px solid $border;border-radius:10px;padding:14px 18px 8px;box-shadow:0 2px 12px rgba(30,40,80,.04)}.pagination{display:flex;justify-content:flex-end;padding:14px 0 6px}.campaign-link{border:0;padding:0;background:none;color:$brand;font:inherit;font-weight:600;text-align:left}.el-table small{display:block;margin-top:5px;color:$text-muted;font-size:11px}.el-table .el-tag{margin-left:8px}.channel-tags{display:flex;align-items:center;gap:5px}.channel-tags span{color:$text-muted;font-size:12px}.date-cell{display:flex;align-items:center;gap:6px;color:$text-secondary;font-size:12px}.detail-title{display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid $border;padding-bottom:14px}.detail-title h2{font-size:18px;margin:0}.detail-grid{display:grid;grid-template-columns:100px 1fr;gap:15px 12px;padding:20px 0;line-height:1.6}.detail-grid small{color:$text-muted}.detail-grid span{color:$text-primary;overflow-wrap:anywhere}.detail-actions{display:flex;align-items:center;gap:10px;border-top:1px solid $border;padding-top:18px}@media(max-width:800px){.page-heading{align-items:flex-start;gap:12px;flex-direction:column}.filter-bar{flex-wrap:wrap}.filter-bar .el-input,.filter-bar .el-select{width:100%}.detail-grid{grid-template-columns:1fr;gap:4px}.detail-grid small:not(:first-child){margin-top:10px}}
</style>
