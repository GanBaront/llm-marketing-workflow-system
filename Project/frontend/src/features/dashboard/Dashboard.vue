<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
// 仅展示当前空间内可查看的业务指标。
// 主要交互：挂载时从后端拉取概览数据，支持手动刷新，加载中显示骨架屏、失败显示错误提示。
import { onMounted, ref } from 'vue'
import { http } from '../../shared/api/http'
import { Activity, Package, Megaphone, ShieldCheck, RefreshCw, Sparkles } from 'lucide-vue-next'

interface RecentTask { taskId: string; productName: string; status: string; progress: number; campaignName: string | null; createdAt: string }
interface DashboardSummary { products: number; campaigns: number; pendingReviews: number; taskStatuses: Record<string, number>; recentTasks: RecentTask[] }
const data = ref<DashboardSummary | null>(null)
const loading = ref(false)
const error = ref('')
const states = [{key:'QUEUED',label:'排队中'},{key:'PROCESSING',label:'处理中'},{key:'SUCCEEDED',label:'已完成'},{key:'FAILED',label:'失败'},{key:'CANCELLED',label:'已取消'}]
const stateLabel = (s:string) => states.find(x=>x.key===s)?.label || s
async function load() {
  if (!can('dashboard')) return
  loading.value = true
  error.value = ''
  try { data.value = (await http.get<DashboardSummary>('/v1/dashboard')).data }
  catch { error.value = '概览数据加载失败，请重试' }
  finally { loading.value = false }
}
onMounted(load)
</script>

<template>
  <main v-if="can('dashboard')" class="dashboard">
    <header class="heading"><div><span class="eyebrow"><Sparkles :size="15"/>工作空间</span><h1>数据概览</h1><p>查看当前空间的业务数据。</p></div><el-button :icon="RefreshCw" :loading="loading" @click="load">刷新数据</el-button></header>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-skeleton v-if="loading&&!data" :rows="6" animated />
    <template v-else-if="data">
      <section class="cards">
        <article v-if="can('task.read')" class="metric"><span class="icon violet"><Activity/></span><div><small>生成任务</small><strong>{{ Object.values(data.taskStatuses).reduce((a,b)=>a+b,0) }}</strong><small>累计任务数</small></div></article>
        <article v-if="can('catalog.read')" class="metric"><span class="icon blue"><Package/></span><div><small>可用商品</small><strong>{{ data.products }}</strong><small>商品资料总量</small></div></article>
        <article v-if="can('campaign.read')" class="metric"><span class="icon green"><Megaphone/></span><div><small>营销活动</small><strong>{{ data.campaigns }}</strong><small>已创建活动</small></div></article>
        <article v-if="!isPersonal && can('review')" class="metric"><span class="icon amber"><ShieldCheck/></span><div><small>待审核内容</small><strong>{{ data.pendingReviews }}</strong><small>等待人工审核</small></div></article>
      </section>
      <section v-if="can('task.read')" class="content-grid"><el-card shadow="never"><template #header><strong>任务状态</strong></template><div v-for="s in states" :key="s.key" class="state-row"><span>{{ s.label }}</span><el-progress :percentage="data.taskStatuses[s.key]&&Object.values(data.taskStatuses).reduce((a,b)=>a+b,0)?Math.round(data.taskStatuses[s.key]/Object.values(data.taskStatuses).reduce((a,b)=>a+b,0)*100):0" :stroke-width="9"/><b>{{ data.taskStatuses[s.key] }}</b></div></el-card>
        <el-card shadow="never"><template #header><strong>近期生成任务</strong></template><el-empty v-if="!data.recentTasks.length" description="还没有生成任务" :image-size="80"/><div v-for="task in data.recentTasks" :key="task.taskId" class="task-row"><div><strong>{{ task.productName }}</strong><small>{{ task.taskId }} · {{ task.campaignName || '未关联活动' }}</small></div><div class="task-end"><el-tag :type="task.status==='SUCCEEDED'?'success':task.status==='FAILED'?'danger':task.status==='PROCESSING'?'primary':'info'">{{ stateLabel(task.status) }}</el-tag><small>{{ task.createdAt }}</small></div></div></el-card></section>
    </template>
  </main>
</template>

<style scoped>
.dashboard{max-width:1440px;margin:auto}.heading{display:flex;justify-content:space-between;align-items:center;margin-bottom:24px}.eyebrow{display:flex;gap:8px;align-items:center;color:#6558f5}.heading h1{margin:10px 0 5px}.heading p{color:#8490a6;margin:0}.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:16px;margin:22px 0}.metric{background:#fff;border:1px solid #e8eaf0;border-radius:12px;padding:20px;display:flex;align-items:center;gap:16px}.icon{width:46px;height:46px;border-radius:12px;display:grid;place-items:center}.icon svg{width:22px}.violet{background:#f0eeff;color:#6558f5}.blue{background:#edf5ff;color:#4385ef}.green{background:#e9f8f1;color:#22a06b}.amber{background:#fff4e5;color:#e6a23c}.metric small,.metric strong{display:block}.metric small{color:#8992a4}.metric strong{font-size:27px;margin:3px 0}.content-grid{display:grid;grid-template-columns:.8fr 1.2fr;gap:16px}.state-row{display:grid;grid-template-columns:80px 1fr 35px;gap:12px;align-items:center;margin:18px 0}.task-row{display:flex;justify-content:space-between;align-items:center;padding:13px 0;border-bottom:1px solid #f0f1f5}.task-row:last-child{border:0}.task-row strong,.task-row small{display:block}.task-row small{color:#929bad;margin-top:5px}.task-end{text-align:right}.task-end small{margin-top:6px}@media(max-width:900px){.cards{grid-template-columns:repeat(2,1fr)}.content-grid{grid-template-columns:1fr}}@media(max-width:520px){.heading{align-items:flex-start}.cards{grid-template-columns:1fr}.metric{padding:15px}}
</style>
