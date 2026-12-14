<script setup lang="ts">
// 组件职责：审核管理页，按状态（待审核/已通过/已驳回/全部）分页展示 AI 生成的候选文案供人工审核。
// 主要交互：对待审核文案执行通过（需确认）或驳回（弹窗必填原因）操作，提交后刷新列表。
import { useRoute } from 'vue-router'
import { watch, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, RefreshCw, ShieldCheck, X } from 'lucide-vue-next'
import { decideReview, getReviews, type ReviewItem } from '../../shared/api/reviews'

const rows = ref<ReviewItem[]>([])
const loading = ref(false)
const page = ref(1)
const total = ref(0)
const route=useRoute()
const status = ref('PENDING')
async function load() {
  loading.value = true
  try { const result = await getReviews(status.value, page.value, typeof route.query.taskId==='string'?route.query.taskId:undefined); rows.value = result.items; total.value = result.total }
  catch { ElMessage.error('审核列表加载失败，请检查业务服务和数据库迁移') }
  finally { loading.value = false }
}
async function decide(row: ReviewItem, decision: 'APPROVED' | 'REJECTED') {
  let comment = ''
  if (decision === 'REJECTED') {
    try { const result = await ElMessageBox.prompt('请填写驳回原因', '驳回文案', { inputPattern: /\S+/, inputErrorMessage: '驳回原因不能为空' }); comment = result.value }
    catch { return }
  } else {
    try { await ElMessageBox.confirm('确认审核通过这条候选文案？', '审核确认') } catch { return }
  }
  try { await decideReview(row.candidateId, decision, comment); ElMessage.success('审核结果已保存'); await load() }
  catch { ElMessage.error('提交审核结果失败') }
}
watch(()=>route.query.taskId,id=>{
  status.value=id?'ALL':'PENDING'
  page.value=1
  void load()
},{immediate:true})
</script>

<template>
  <router-link v-if="route.query.taskId" to="/reviews">← 查看全部任务的审核记录</router-link>
  <main class="reviews-page">
    <header class="page-header"><div><span class="eyebrow"><ShieldCheck :size="15" />内容安全</span><h1>审核管理</h1><p>审核 AI 生成的候选文案，确认内容符合事实与传播规范后再使用。</p></div><el-button :icon="RefreshCw" @click="load">刷新</el-button></header>
    <el-card shadow="never" class="review-card">
      <div class="toolbar"><div><h2>候选文案</h2><span>{{ total }} 条记录</span></div><el-select v-model="status" @change="page=1;load()"><el-option label="待审核" value="PENDING"/><el-option label="已通过" value="APPROVED"/><el-option label="已驳回" value="REJECTED"/><el-option label="全部" value="ALL"/></el-select></div>
      <el-skeleton v-if="loading" :rows="5" animated />
      <el-empty v-else-if="!rows.length" description="当前没有待审核文案" />
      <article v-for="row in rows" v-else :key="row.candidateId" class="review-item">
        <div class="item-meta"><el-tag :type="row.status==='PENDING'?'warning':row.status==='APPROVED'?'success':'danger'">{{ row.status==='PENDING'?'待审核':row.status==='APPROVED'?'已通过':'已驳回' }}</el-tag><span>{{ row.productName }} · 任务 {{ row.taskId }}</span></div>
        <h3>{{ row.title || '（无标题）' }}</h3><p class="body">{{ row.body }}</p><p class="tags">{{ row.hashtags }}</p><p v-if="row.comment" class="comment">审核意见：{{ row.comment }}</p>
        <p v-if="row.reviewedAt" class="item-meta"><span>审核人 {{ row.reviewer || '未记录' }} · {{ row.reviewedAt.replace('T', ' ').slice(0, 19) }}</span></p>
        <div v-if="row.status==='PENDING'" class="actions"><el-button type="danger" plain @click="decide(row,'REJECTED')"><X :size="15"/>驳回</el-button><el-button type="primary" @click="decide(row,'APPROVED')"><CircleCheck :size="15"/>通过</el-button></div>
      </article>
      <el-pagination v-if="total>20" v-model:current-page="page" :page-size="20" :total="total" layout="prev, pager, next" @current-change="load" />
    </el-card>
  </main>
</template>

<style scoped>
.reviews-page{padding:32px;max-width:1440px;margin:auto}.page-header,.toolbar,.item-meta,.actions{display:flex;align-items:center;justify-content:space-between}.eyebrow{display:flex;gap:8px;align-items:center;color:#6857e8}.page-header h1{margin:12px 0 6px}.page-header p,.toolbar>div>span,.item-meta span{color:#8490a6}.review-card{margin-top:24px;border-radius:12px}.toolbar{margin-bottom:18px}.toolbar h2{display:inline;margin-right:12px}.review-item{padding:22px 0;border-top:1px solid #edf0f5}.item-meta{justify-content:flex-start;gap:12px}.review-item h3{margin:16px 0 8px}.body{white-space:pre-wrap;line-height:1.8;color:#46536b}.tags,.comment{color:#6857e8}.actions{justify-content:flex-end;gap:8px}.el-pagination{justify-content:flex-end;margin-top:20px}
</style>
