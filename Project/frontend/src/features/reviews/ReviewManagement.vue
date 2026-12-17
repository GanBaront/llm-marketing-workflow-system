<script setup lang="ts">
import { useRoute } from 'vue-router'
import { computed, watch, ref } from 'vue'
import PublicationButton from './PublicationButton.vue'
import { ElImage, ElMessage, ElMessageBox, ElRadioGroup, ElRadioButton } from 'element-plus'
import { CircleCheck, RefreshCw, ShieldCheck, X } from 'lucide-vue-next'
import { can, isPersonal } from '../../shared/workspace'
import { errorMessage, displayTime } from '../../shared/api/knowledge'
import { decideReview, getReviews, type ReviewItem, type ReviewKind, type ReviewStatus } from '../../shared/api/reviews'

const route = useRoute()
const rows = ref<ReviewItem[]>([])
const loading = ref(false)
const saving = ref(false)
const page = ref(1)
const total = ref(0)
const kind = ref<ReviewKind>('copy')
const status = ref<ReviewStatus | 'ALL'>('PENDING')
const labels = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回' }
const taskId = computed(() => typeof route.query.taskId === 'string' ? route.query.taskId : undefined)
const reviewer = computed(() => !isPersonal.value && can('review'))
const publisher = computed(() => !isPersonal.value && can('publish'))
let sequence = 0

async function load() {
  const request = ++sequence
  rows.value = []
  if (!reviewer.value && !publisher.value) return
  loading.value = true
  try {
    const result = await getReviews(kind.value, reviewer.value ? status.value : 'APPROVED', page.value, taskId.value)
    if (request !== sequence) return
    total.value = result.total
    const lastPage = Math.max(1, Math.ceil(total.value / 20))
    if (page.value > lastPage) {
      page.value = lastPage
      await load()
      return
    }
    rows.value = result.items
  } catch (e) {
    if (request === sequence) { total.value = 0; ElMessage.error(errorMessage(e)) }
  } finally {
    if (request === sequence) loading.value = false
  }
}
function search() { page.value = 1; void load() }

async function act(row: ReviewItem, action: 'APPROVED' | 'REJECTED') {
  if (saving.value || !reviewer.value || !row.canDecide || row.status !== 'PENDING') return
  const type = kind.value
  const label = type === 'images' ? '图片' : '文案'
  let comment = ''
  saving.value = true
  try {
    if (action === 'REJECTED') {
      const result = await ElMessageBox.prompt('请填写驳回原因', '驳回' + label, {
        inputPattern: /\S+/, inputErrorMessage: '驳回原因不能为空',
      })
      comment = result.value.trim()
    } else {
      await ElMessageBox.confirm('确认通过这条' + label + '的审核？', '审核确认')
    }
    await decideReview(type, row.candidateId, action, comment)
    ElMessage.success('审核结果已保存')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(errorMessage(e))
  } finally { saving.value = false }
}

watch([taskId, () => route.query.kind, reviewer, publisher], () => {
  kind.value = route.query.kind === 'images' ? 'images' : 'copy'
  status.value = !reviewer.value ? 'APPROVED' : taskId.value ? 'ALL' : 'PENDING'
  search()
}, { immediate: true })
</script>

<template>
  <main v-if="reviewer || publisher" class="reviews-page">
    <router-link v-if="taskId" :to="{path:'/reviews', query:{kind}}">← 查看全部任务</router-link>
    <header class="page-header">
      <div>
        <span class="eyebrow"><ShieldCheck :size="15" />内容安全</span>
        <h1>{{ reviewer ? (publisher ? '审核与发布' : '内容审核') : '发布登记' }}</h1>
        <p v-if="reviewer">核对文案和图片，自己提交的内容需由其他成员审核。</p>
        <p v-if="publisher">仅可登记已通过审核的内容，登记后不会自动发送至外部平台。</p>
      </div>
      <el-button :icon="RefreshCw" :loading="loading" @click="load">刷新</el-button>
    </header>
    <el-card shadow="never" class="review-card">
      <div class="toolbar">
        <el-radio-group v-model="kind" aria-label="内容类型" @change="search">
          <el-radio-button value="copy">文案</el-radio-button>
          <el-radio-button value="images">图片</el-radio-button>
        </el-radio-group>
        <span>{{ total }} 条记录</span>
        <el-select v-if="reviewer" v-model="status" aria-label="审核状态" @change="search">
          <el-option v-for="(name, value) in labels" :key="value" :label="name" :value="value" />
          <el-option label="全部" value="ALL" />
        </el-select>
      </div>
      <el-skeleton v-if="loading" :rows="5" animated />
      <el-empty v-else-if="!rows.length" description="没有符合条件的内容" />
      <article v-for="row in rows" v-else :key="row.candidateId" class="review-item">
        <div class="item-meta">
          <el-tag :type="row.status === 'PENDING' ? 'warning' : row.status === 'APPROVED' ? 'success' : 'danger'">{{ labels[row.status] }}</el-tag>
          <el-tag v-if="row.published" type="success">已登记发布</el-tag>
          <span v-if="row.productName">{{ row.productName }}</span>
          <span v-if="row.taskId">任务 {{ row.taskId }}</span>
          <span>{{ displayTime(row.createdAt) }}</span>
        </div>
        <h3>{{ row.title || '（无标题）' }}</h3>
        <el-image v-if="row.imageUrl" :src="row.imageUrl" fit="contain" :preview-src-list="[row.imageUrl]"
          :alt="row.title || '图片素材'" preview-teleported hide-on-click-modal />
        <p v-if="row.body" class="body">{{ row.body }}</p><p v-if="row.hashtags" class="tags">{{ row.hashtags }}</p>
        <p v-if="row.comment" class="comment">审核意见 · {{ row.comment }}</p>
        <p v-if="row.reviewedAt" class="item-meta">审核人 {{ row.reviewer || '未记录' }} · {{ displayTime(row.reviewedAt) }}</p>
        <div v-if="reviewer && row.status === 'PENDING'" class="actions">
          <template v-if="row.canDecide">
            <el-button type="danger" plain :disabled="saving" @click="act(row, 'REJECTED')"><X :size="15"/>驳回</el-button>
            <el-button type="primary" :disabled="saving" @click="act(row, 'APPROVED')"><CircleCheck :size="15"/>通过</el-button>
          </template>
          <small v-else>请其他审核员处理</small>
        </div>
        <div v-if="publisher && row.status === 'APPROVED' && !row.published" class="actions">
          <PublicationButton :kind="kind" :id="row.candidateId" :published="row.published" @registered="row.published = true" />
        </div>
      </article>
      <el-pagination v-if="total > 20" v-model:current-page="page" :page-size="20" :total="total" layout="prev, pager, next" @current-change="load" />
    </el-card>
  </main>
</template>

<style scoped>
.reviews-page { max-width: 1440px; margin: auto }
.page-header,.toolbar,.item-meta,.actions { display:flex; align-items:center; gap:12px; flex-wrap:wrap }
.page-header { justify-content:space-between }
.eyebrow { display:flex; gap:8px; align-items:center; color:#6857e8 }
.page-header h1 { margin:12px 0 6px; font-size:24px }
.page-header p,.toolbar span,.item-meta,.actions small { color:var(--el-text-color-secondary); font-size:13px }
.page-header p { margin:6px 0 }
.review-card { margin-top:24px; border-radius:12px }
.toolbar { margin-bottom:18px }
.toolbar .el-select { width:138px; margin-left:auto }
.review-item { padding:22px 0; border-top:1px solid var(--el-border-color-light); overflow-wrap:anywhere }
.review-item h3 { margin:16px 0 8px }
.el-image { width:min(340px,100%); height:240px; background:var(--el-fill-color-light); border-radius:8px }
.body { white-space:pre-wrap; line-height:1.8 }
.tags,.comment { color:var(--el-color-primary) }
.actions,.el-pagination { justify-content:flex-end; margin-top:16px }
</style>
