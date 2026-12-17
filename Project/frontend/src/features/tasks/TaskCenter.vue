<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
import ProjectArchive from "../workflows/ProjectArchive.vue"
// 组件职责：任务中心页，以表格分页展示 AI 生成任务列表（商品、生成类型、状态、进度、阶段/错误），并提供任务详情抽屉展示文案结果、图片结果、质量检查和工作流追踪。
// 主要交互：按关键词/商品/状态筛选，列表中有活跃任务时每 5 秒静默刷新，详情抽屉对处理中任务每 3 秒轮询，支持复制文案和通过 URL 参数 taskId 直达详情。
import { watch, computed, onBeforeUnmount, onMounted, ref } from 'vue'
import PublicationButton from '../reviews/PublicationButton.vue'
import { ElImageViewer, ElMessage, ElMessageBox, vLoading } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import { Check, Clipboard, Clock3, RefreshCw } from 'lucide-vue-next'
import { isAxiosError } from 'axios'
import { catalogApi, type Product } from '../../shared/api/catalog'
import { generationApi, type GenerationCandidate, type GenerationTask, type GenerationTaskSummary, type TaskStatus } from '../../shared/api/generation'
import WorkflowTracePanel from './WorkflowTracePanel.vue'
import ProductImageResults from '../studio/ProductImageResults.vue'

const route = useRoute()
const router = useRouter()

const items = ref<GenerationTaskSummary[]>([])
const products = ref<Product[]>([])
const loading = ref(false)
const listError = ref('')
const productLoading = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const keyword = ref('')
const productId = ref('')
const status = ref('ALL')
const page = ref(1)
const pageSize = 20
const total = ref(0)
const previewUrl = ref('')
const detailVisible = ref(false)
const selectedTaskId = ref('')
const taskDetail = ref<GenerationTask | null>(null)
let listTimer: ReturnType<typeof setInterval> | undefined
let detailTimer: ReturnType<typeof setInterval> | undefined
let detailRequest = 0

const modeLabels: Record<string, string> = {
  REMIX: '参考样式', RETOUCH: '产品精修', WATERMARK: '去除水印', CUTOUT: '一键抠图',
  IMAGE_ONLY: '商品详情图', TEXT_ONLY: '文案', TEXT_AND_IMAGE: '图文协同',
}
const statusOptions: { label: string; value: string }[] = [
  { label: '全部状态', value: 'ALL' }, { label: '排队中', value: 'QUEUED' },
  { label: '处理中', value: 'PROCESSING' }, { label: '已完成', value: 'SUCCEEDED' },
  { label: '失败', value: 'FAILED' }, { label: '已取消', value: 'CANCELLED' },
]
const detailCandidate = computed(() => taskDetail.value?.result?.candidates[0] ?? null)

function isActive(value?: TaskStatus) { return value === 'QUEUED' || value === 'PROCESSING' }
function statusLabel(value: TaskStatus) { return statusOptions.find(item => item.value === value)?.label ?? value }
function statusTag(value: TaskStatus) {
  return ({ QUEUED: 'info', PROCESSING: 'primary', SUCCEEDED: 'success', FAILED: 'danger', CANCELLED: 'info' } as const)[value]
}
function formatDate(value: string) { return new Date(value).toLocaleString('zh-CN', { hour12: false }) }

const archive = ref<InstanceType<typeof ProjectArchive>>()
const deleting = ref('')
let listRequest = 0
async function removeTask(row: Pick<GenerationTaskSummary, 'taskId' | 'status'>) {
  if (deleting.value) return
  deleting.value = row.taskId
  try {
    const count = await generationApi.deletionPreview(row.taskId)
    const action = isActive(row.status) ? '取消并删除' : '删除'
    await ElMessageBox.confirm(
      `确定${action}任务 ${row.taskId}？将永久删除任务记录、生成文案和已生成的图片（当前 ${count} 张），保留上传原图。`,
      '删除任务', { type: 'warning', confirmButtonText: action, cancelButtonText: '返回' })
    await generationApi.deleteTask(row.taskId)
    if (selectedTaskId.value === row.taskId) detailVisible.value = false
    if (items.value.length === 1 && page.value > 1) page.value--
    ElMessage.success('任务及生成素材已删除')
    await Promise.all([load(), archive.value?.load()])
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isAxiosError(error) && error.response?.status === 409) {
      ElMessage.error(isPersonal.value ? '任务包含已登记发布的内容，无法删除。' : '任务包含已通过审核或已登记发布的内容，无法删除。')
      await Promise.all([load(), archive.value?.load()])
    } else ElMessage.error('删除请求未完成，请刷新后重试。')
  } finally { deleting.value = '' }
}

async function load(silent = false) {
  if (silent && loading.value) return
  const request = ++listRequest
  loading.value = true
  listError.value = ''
  try {
    const result = await generationApi.listTasks({
      keyword: keyword.value.trim() || undefined, productId: productId.value || undefined,
      status: status.value, page: page.value, pageSize,
    })
    if (request !== listRequest) return
    items.value = result.items
    total.value = result.total
  } catch {
    if (request !== listRequest) return
    listError.value = '任务列表加载失败，请检查业务服务后重试。'
    if (!silent) ElMessage.error(listError.value)
  } finally { if (request === listRequest) loading.value = false }
}

async function loadProducts() {
  productLoading.value = true
  try { products.value = (await catalogApi.listProducts({ status: 'ALL', page: 1, pageSize: 100 })).items }
  catch { ElMessage.error('商品筛选项加载失败') }
  finally { productLoading.value = false }
}

function search() { page.value = 1; void load() }

async function openDetail(item: Pick<GenerationTaskSummary, 'taskId'>) {
  clearInterval(detailTimer)
  if (route.query.taskId !== item.taskId) void router.replace({query: {...route.query, taskId: item.taskId}})
  selectedTaskId.value = item.taskId
  taskDetail.value = null
  detailError.value = ''
  detailVisible.value = true
  await loadDetail()
}

async function loadDetail(silent = false) {
  if (!selectedTaskId.value || (silent && detailLoading.value)) return
  const request = ++detailRequest
  detailLoading.value = true
  detailError.value = ''
  try {
    const task = await generationApi.getTask(selectedTaskId.value)
    if (request !== detailRequest) return
    taskDetail.value = task
    syncDetailTimer()
  } catch {
    if (request !== detailRequest) return
    detailError.value = '任务详情加载失败，请检查业务服务后重试。'
    if (!silent) ElMessage.error(detailError.value)
  }
  finally { if (request === detailRequest) detailLoading.value = false }
}

function syncDetailTimer() {
  clearInterval(detailTimer)
  if (detailVisible.value && isActive(taskDetail.value?.status)) {
    detailTimer = setInterval(() => { void loadDetail(true) }, 3000)
  }
}

function closeDetail() {
  detailRequest++
  detailLoading.value = false
  clearInterval(detailTimer)
  detailTimer = undefined
  selectedTaskId.value = ''
  taskDetail.value = null
  if (route.query.taskId) void router.replace({query: {...route.query, taskId: undefined}})
}

async function copyResult(candidate: GenerationCandidate) {
  const text = [candidate.copyTitle, candidate.copyBody, candidate.hashtags.join(' ')].filter(Boolean).join('\n\n')
  try { await navigator.clipboard.writeText(text); ElMessage.success('文案已复制') }
  catch { ElMessage.error('复制失败，请检查浏览器剪贴板权限') }
}

onMounted(() => {
  listTimer = setInterval(() => { if (!loading.value) void load(true) }, 5000)
  void Promise.all([load(), loadProducts()])
  if (typeof route.query.taskId === 'string') void openDetail({taskId: route.query.taskId})
})
onBeforeUnmount(() => { clearInterval(listTimer); clearInterval(detailTimer) })
watch(()=>route.query.taskId,id=>{
  if(typeof id==='string' && (id!==selectedTaskId.value || !detailVisible.value)) void openDetail({taskId:id})
})
const projectFiltered=ref(false)
</script>

<template>
  <div class="task-page">
    <header class="page-heading">
      <div><span class="eyebrow">执行记录</span><h1>任务中心</h1><p>查看生成任务进度、失败原因和已保存的文案与图片。</p></div>
      <el-button :loading="loading" @click="load"><RefreshCw :size="15" />刷新</el-button>
    </header>
    <ProjectArchive v-if="can('workflow.read')" ref="archive" mode="tasks" @remove="removeTask" @filter="projectFiltered=$event"/>

    <template v-if="!projectFiltered"><section class="filter-bar">
      <el-input v-model="keyword" clearable placeholder="搜索任务编号或商品名称" @keyup.enter="search" />
      <el-select v-model="productId" clearable filterable placeholder="全部商品" :loading="productLoading" @change="search"><el-option v-for="product in products" :key="product.id" :label="product.name" :value="product.id" /></el-select>
      <el-select v-model="status" @change="search"><el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select>
      <el-button @click="search">筛选</el-button>
    </section>

    <div v-if="listError" class="inline-error"><span>{{ listError }}</span><el-button link type="primary" @click="load()">重试</el-button></div>

    <section class="table-card" v-loading="loading && !items.length">
      <el-table :data="items" row-key="taskId" empty-text="没有找到生成任务。">
        <el-table-column label="任务编号" min-width="190"><template #default="scope"><button class="task-link" @click="openDetail(scope.row)">{{ scope.row.taskId }}</button><small>{{ formatDate(scope.row.createdAt) }}</small></template></el-table-column>
        <el-table-column label="商品" min-width="190"><template #default="scope"><span>{{ scope.row.productName || '未关联商品' }}</span><el-tag v-if="scope.row.productDemo" size="small" type="warning" effect="plain">演示</el-tag></template></el-table-column>
        <el-table-column label="生成类型" width="110"><template #default="scope">{{ modeLabels[scope.row.mode] }}</template></el-table-column>
        <el-table-column label="状态" width="125"><template #default="scope"><el-tag :type="statusTag(scope.row.status)" effect="light">{{ statusLabel(scope.row.status) }}</el-tag><el-progress v-if="isActive(scope.row.status)" :percentage="scope.row.progress" :show-text="false" :stroke-width="4" /></template></el-table-column>
        <el-table-column label="当前阶段 / 错误" min-width="190" show-overflow-tooltip><template #default="scope">{{ scope.row.errorCode || (scope.row.stage === 'COMPLETED' ? '已完成' : scope.row.stage) || '—' }}</template></el-table-column>
        <el-table-column label="更新时间" width="180"><template #default="scope">{{ formatDate(scope.row.updatedAt) }}</template></el-table-column>
        <el-table-column label="操作" width="172" fixed="right"><template #default="scope"><el-button link type="primary" @click="openDetail(scope.row)">查看详情</el-button>
          <el-button v-if="can('task.write') && scope.row.editable" link type="danger" :disabled="!!deleting" :loading="deleting === scope.row.taskId" @click="removeTask(scope.row)">{{ isActive(scope.row.status) ? '取消并删除' : '删除' }}</el-button></template></el-table-column>
      </el-table>
      <div v-if="total > pageSize" class="pagination"><el-pagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="total, prev, pager, next" @current-change="load" /></div>
    </section>

    </template>
    <el-drawer v-model="detailVisible" :title="`任务详情 · ${selectedTaskId}`" size="min(620px, 100vw)" @closed="closeDetail">
      <div v-loading="detailLoading" class="detail-content">
        <div v-if="detailError" class="detail-error"><span>{{ detailError }}</span><el-button link type="primary" @click="loadDetail()">重试</el-button></div>
        <template v-else-if="taskDetail">
          <div class="detail-status"><el-tag :type="statusTag(taskDetail.status)" effect="light">{{ statusLabel(taskDetail.status) }}</el-tag><span><Clock3 :size="14" />更新于 {{ formatDate(taskDetail.updatedAt) }}</span></div>
          <div v-if="isActive(taskDetail.status)" class="progress-box"><el-progress :percentage="taskDetail.progress" /><p>{{ taskDetail.stage || '任务处理中' }}</p></div>
          <el-alert v-if="taskDetail.error" type="error" :title="taskDetail.error.message" :description="taskDetail.error.errorCode" :closable="false" show-icon />
          <section v-if="taskDetail.mode && ['REMIX','RETOUCH','WATERMARK','CUTOUT'].includes(taskDetail.mode)" class="result-section">
            <div v-for="image in taskDetail.result?.candidates" :key="image.id">
              <h2>{{ image.copyTitle }}</h2>
              <button v-if="image.imageUrl" type="button" class="preview-trigger" title="双击预览大图"
                      :aria-label="`预览${image.copyTitle}`" @dblclick="previewUrl = image.imageUrl"
                      @keydown.enter.prevent="previewUrl = image.imageUrl" @keydown.space.prevent="previewUrl = image.imageUrl">
                <img class="replica-preview" :src="image.imageUrl" :alt="image.copyTitle">
              </button>
              <p v-else>素材已删除</p>
            </div>
          </section>
          <ProductImageResults v-else-if="taskDetail.imageInput" :task="taskDetail" show-input @retried="loadDetail()"/>
          <template v-else>
            <section v-for="candidate in taskDetail.result?.candidates" :key="candidate.id" class="result-section">
              <div class="section-heading">
                <h2>生成文案</h2>
                <div>
                  <PublicationButton v-if="isPersonal && taskDetail.status === 'SUCCEEDED' && taskDetail.mode === 'TEXT_ONLY'" kind="copy"
                    :id="candidate.id" :published="candidate.published" @registered="candidate.published = true; load()" />
                  <el-button link type="primary" @click="copyResult(candidate)"><Clipboard :size="14" />复制</el-button>
                </div>
              </div>
              <h3>{{ candidate.copyTitle }}</h3>
              <p class="copy-body">{{ candidate.copyBody }}</p>
              <div class="hashtags">{{ candidate.hashtags.join('　') }}</div>
            </section>
          </template>
          <section v-if="taskDetail.result?.qualityChecks.length" class="result-section"><h2>质量检查（辅助提示）</h2><div v-for="check in taskDetail.result.qualityChecks" :key="check.name" class="check-row"><Check :size="15" :class="check.passed ? 'passed' : 'failed'" /><span>{{ check.name }}</span><small>{{ check.message }}</small></div></section>
          <div v-if="taskDetail.status === 'SUCCEEDED' && !detailCandidate && !taskDetail.imageInput" class="detail-empty">任务已完成，但没有可展示的文案候选。</div>
          <WorkflowTracePanel v-if="taskDetail.workflowTrace" :trace="taskDetail.workflowTrace" />
          <div class="review-note">
            <span v-if="isPersonal">生成内容仅供参考，使用前请核对商品事实。</span>
            <template v-else>
              团队内容需通过审核后才能登记发布。
              <router-link v-if="(can('review') || can('publish')) && taskDetail.result"
                :to="{ path: '/reviews', query: { taskId: taskDetail.taskId, kind: taskDetail.mode === 'TEXT_ONLY' ? 'copy' : 'images' } }">
                {{ can('review') ? '查看审核记录' : '查看可发布内容' }}
              </router-link>
            </template>
          </div>
        </template>
      </div>
      <ElImageViewer v-if="previewUrl" :url-list="[previewUrl]" teleported hide-on-click-modal @close="previewUrl = ''" />
    </el-drawer>
  </div>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.replica-preview{max-width:100%;max-height:60vh;object-fit:contain}.task-page{max-width:1440px;margin:0 auto}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;margin-bottom:22px}.page-heading h1{font-size:22px;margin:8px 0 6px}.page-heading p{color:$text-secondary;margin:0;font-size:13px}.eyebrow{font-size:12px;color:$brand;font-weight:600}.filter-bar{display:flex;gap:10px;align-items:center;margin-bottom:16px}.filter-bar .el-input{width:280px}.filter-bar .el-select{width:190px}.table-card{background:$surface;border:1px solid $border;border-radius:10px;padding:14px 18px 8px;box-shadow:0 2px 12px rgba(30,40,80,.04)}.pagination{display:flex;justify-content:flex-end;padding:14px 0 6px}.task-link{border:0;padding:0;background:none;color:$brand;font:inherit;font-weight:600}.el-table small{display:block;margin-top:5px;color:$text-muted;font-size:11px}.el-table .el-tag{margin-left:8px}.el-progress{margin-top:8px}.detail-content{min-height:180px}.detail-status{display:flex;justify-content:space-between;align-items:center;margin-bottom:18px}.detail-status>span{display:flex;align-items:center;gap:6px;color:$text-muted;font-size:12px}.progress-box{background:#f8f8fc;border-radius:8px;padding:16px;margin-bottom:18px}.progress-box p{margin:10px 0 0;font-size:13px;color:$text-secondary}.result-section{border-top:1px solid $border;padding:18px 0}.section-heading{display:flex;align-items:center;justify-content:space-between}.result-section h2{font-size:15px;margin:0 0 14px}.section-heading h2{margin:0}.result-section h3{font-size:17px;line-height:1.5;margin:16px 0 8px}.copy-body{line-height:1.8;color:$text-secondary;white-space:pre-wrap}.hashtags{color:$brand;line-height:1.8}.check-row{display:grid;grid-template-columns:18px 130px 1fr;gap:8px;align-items:start;padding:9px 0;border-top:1px solid #f0f1f4;font-size:13px}.check-row small{color:$text-secondary;line-height:1.5}.passed{color:$success}.failed{color:$danger}.review-note,.detail-empty{padding:12px;border-radius:6px;background:#fff9ed;color:#9d7535;font-size:12px}.detail-empty{margin-bottom:14px;text-align:center}.inline-error,.detail-error{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:11px 13px;margin-bottom:14px;border:1px solid #f5d8d5;border-radius:6px;background:#fff6f5;color:$danger;font-size:13px}@media(max-width:800px){.page-heading{align-items:flex-start;gap:12px;flex-direction:column}.filter-bar{flex-wrap:wrap}.filter-bar .el-input,.filter-bar .el-select{width:100%}.check-row{grid-template-columns:18px 105px 1fr}}
</style>
