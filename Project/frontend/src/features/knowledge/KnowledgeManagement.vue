<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
import { useRoute as useNoticeRoute } from 'vue-router'
import { watch as watchNotice } from 'vue'
// 组件职责：类别知识库管理页，以表格分页展示各品类文案指引资料，支持按标题关键词、类别、修订状态筛选，并显示当前账号的资料权限说明。
// 主要交互：筛选与分页查询（带过期请求丢弃）、点击标题或新建按钮打开 KnowledgeDrawer 抽屉进行编辑与流转。
import { computed, onMounted, ref } from 'vue'
import { isAxiosError } from 'axios'
import { categoryLabel, categoryOptions, displayTime, errorMessage, knowledgeApi, statusNames } from '../../shared/api/knowledge'
import type { Article, Status, Viewer } from '../../shared/api/knowledge'
import KnowledgeDrawer from './KnowledgeDrawer.vue'

const items = ref<Article[]>([])
const viewer = ref<Viewer>()
const keyword = ref('')
const category = ref('')
const categories = ref(categoryOptions())
const status = ref<Status | 'ALL'>('ALL')
const availableStatuses = computed<Partial<Record<Status, string>>>(() => isPersonal.value
  ? { DRAFT: statusNames.DRAFT, PUBLISHED: statusNames.PUBLISHED, RETIRED: statusNames.RETIRED }
  : statusNames)
const page = ref(1)
const pageSize = 20
const total = ref(0)
const loading = ref(false)
const error = ref('')
const drawer = ref<{ id?: string }>()
let sequence = 0

async function load() {
  const token = ++sequence
  loading.value = true
  error.value = ''
  try {
    const data = await knowledgeApi.list({ keyword: keyword.value.trim() || undefined, category: category.value || undefined,
      status: status.value === 'ALL' ? undefined : status.value, page: page.value, pageSize })
    if (token !== sequence) return
    categories.value = categoryOptions(data.categories)
    items.value = data.items
    total.value = data.total
    viewer.value = data.viewer
  } catch (e) {
    if (token === sequence) {
      error.value = isAxiosError(e) && e.response?.status === 404
        ? '当前业务服务未加载类别知识库接口，请重启新版业务服务后重新加载。' : errorMessage(e)
    }
  } finally {
    if (token === sequence) loading.value = false
  }
}
function search() { page.value = 1; void load() }
onMounted(load)
const noticeRoute=useNoticeRoute()
watchNotice(()=>noticeRoute.query.article,id=>{ if(typeof id==='string') drawer.value={id} },{immediate:true})
</script>

<template>
  <section class="library">
    <header>
      <div><h1>类别知识库</h1><p>维护各品类的文案指引。发布后的资料可按商品类别和活动渠道进入生成任务。</p></div>
      <el-button v-if="can('knowledge.write')" type="primary" :disabled="!viewer" @click="drawer = {}">新建资料</el-button>
    </header>
    <form class="filters" @submit.prevent="search">
      <el-input v-model="keyword" clearable aria-label="资料标题" placeholder="搜索资料标题" @clear="search" />
      <el-select v-model="category" aria-label="筛选类别" placeholder="全部类别" @change="search"><el-option label="全部类别" value="" />
        <el-option v-for="key in categories" :key="key" :label="categoryLabel(key)" :value="key" /></el-select>
      <el-select v-model="status" aria-label="筛选当前修订状态" placeholder="全部修订状态" @change="search"><el-option label="全部修订状态" value="ALL" />
        <el-option v-for="(label, key) in availableStatuses" :key="key" :label="label" :value="key" /></el-select>
      <el-button native-type="submit">查询</el-button>
    </form>
    <div class="catalog" :aria-busy="loading">
      <p v-if="error" role="alert">{{ error }} <el-button link type="primary" @click="load">重新加载</el-button></p>
      <el-table v-else :data="items" row-key="id" :empty-text="loading ? '正在加载资料…' : '没有符合条件的资料'">
        <el-table-column label="资料标题" min-width="200"><template #default="{ row }">
          <button class="title-link" @click="drawer = { id: row.id }">{{ row.title }}</button>
          <el-tag v-if="row.demo" size="small" type="info">演示</el-tag>
        </template></el-table-column>
        <el-table-column label="类别" width="82"><template #default="{ row }: { row: Article }">{{ categoryLabel(row.category) }}</template></el-table-column>
        <el-table-column label="当前修订" min-width="125"><template #default="{ row }: { row: Article }">v{{ row.latestVersion }} · {{ availableStatuses[row.status] ?? '未发布' }}</template></el-table-column>
        <el-table-column label="线上版本" width="102"><template #default="{ row }"><span :class="{ live: row.publishedVersion }">{{ row.publishedVersion ? 'v' + row.publishedVersion : '未上线' }}</span></template></el-table-column>
        <el-table-column label="更新时间" min-width="165"><template #default="{ row }">{{ displayTime(row.updatedAt) }}</template></el-table-column>
      </el-table>
      <footer v-if="!error"><span>{{ total }} 条资料</span>
        <el-pagination v-if="total > pageSize" v-model:current-page="page" :page-size="pageSize" :total="total" layout="prev, pager, next" @current-change="load" />
      </footer>
    </div>
    <details v-if="viewer && !isPersonal" class="permissions"><summary>我的资料权限</summary>
      <p>可查看资料{{ can('knowledge.write') ? '、起草资料' : '' }}{{ viewer.canReview && can('knowledge.review') ? '、审核他人稿件' : '' }}{{ viewer.canPublish && can('knowledge.publish') ? '、发布及停用资料' : '' }}。</p>
      <p>当前账号 ID <code>{{ viewer.userId }}</code></p>
    </details>
    <KnowledgeDrawer v-if="drawer" :key="drawer.id" :article-id="drawer.id" :categories="categories" @close="drawer = undefined" @changed="load" />
  </section>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.library { max-width: 1440px; margin: auto; }
header, footer { display: flex; justify-content: space-between; align-items: center; gap: 18px; }
h1 { margin: 0 0 8px; font-size: 24px; }
header p, .permissions, footer { color: $text-secondary; font-size: 13px; }
header p { margin: 0; line-height: 1.65; }
.filters { display: flex; flex-wrap: wrap; gap: 10px; margin: 24px 0 16px; }
.filters .el-input { width: min(100%, 265px); }
.filters .el-select { width: 148px; }
.catalog { background: $surface; border: 1px solid $border; border-radius: 10px; padding: 10px 16px 0; }
.title-link { border: 0; padding: 5px 0; margin-right: 8px; text-align: left; background: none; color: $text-primary; font-weight: 600; }
.title-link:hover, .title-link:focus-visible { color: $brand; text-decoration: underline; }
.live { color: #23735b; font-weight: 600; }
footer { min-height: 48px; }
.permissions { margin-top: 16px; }
summary { cursor: pointer; width: fit-content; }
code { overflow-wrap: anywhere; }
@media(max-width: 680px) { header { align-items: flex-start; } .filters .el-input { width: 100%; } }
</style>
