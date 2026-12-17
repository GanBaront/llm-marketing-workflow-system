<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
// 组件职责：类别知识库资料详情抽屉，支持新建/编辑资料草稿（标题、适用渠道、编辑指引），并处理提交审核、审核通过/退回、发布、停用和创建修订草稿等流转操作，展示完整版本记录。
// 主要交互：按查看者权限（可编辑/可审核/可发布）动态渲染操作按钮，操作后刷新详情并通知父组件更新列表。
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { categoryLabel, displayTime, errorMessage, knowledgeApi, statusNames } from '../../shared/api/knowledge'
import type { Action, Detail, Draft, Status, Version } from '../../shared/api/knowledge'

const props = defineProps<{ articleId?: string; categories: string[] }>()
const emit = defineEmits<{ close: []; changed: [] }>()
const open = ref(true)
const busy = ref(false)
const error = ref('')
const detail = ref<Detail>()
const id = ref(props.articleId)
const category = ref('通用')
const draft = reactive({ title: '', channel: '', body: '' })
const note = ref('')
const requestId = crypto.randomUUID()
const latest = computed(() => detail.value?.versions[0])
const live = computed(() => detail.value?.versions.find(v => v.version === detail.value?.article.publishedVersion))
const editable = computed(() => can('knowledge.write') && (!id.value || (latest.value?.status === 'DRAFT' &&
  (isPersonal.value || can('manage') || latest.value.authorId === detail.value?.viewer.userId))))
const canReview = computed(() => !isPersonal.value && can('knowledge.review') && detail.value?.viewer.canReview &&
  latest.value?.status === 'PENDING' && !latest.value.contributed && latest.value.authorId !== detail.value.viewer.userId)
const canPublish = computed(() => can('knowledge.publish') && detail.value?.viewer.canPublish)
const readyToPublish = computed(() => canPublish.value && latest.value &&
  (latest.value.status === 'APPROVED' || (isPersonal.value && ['DRAFT', 'PENDING', 'REJECTED'].includes(latest.value.status))))
const canRevise = computed(() => can('knowledge.write') && latest.value && ['PUBLISHED', 'RETIRED', 'REJECTED'].includes(latest.value.status))
function statusLabel(status: Status) {
  return isPersonal.value && ['PENDING', 'APPROVED', 'REJECTED'].includes(status) ? '未发布' : statusNames[status]
}
const changed = computed(() => draft.title !== latest.value?.title || draft.body !== latest.value?.body ||
  draft.channel !== (latest.value?.channel ?? ''))
const valid = computed(() => !!category.value.trim() && !!draft.title.trim() && !!draft.body.trim())

function suggestCategories(query: string, done: (items: { value: string }[]) => void) {
  const names = props.categories.map(categoryLabel)
  const matches = names.includes(query) ? names : names.filter(name => name.includes(query.trim()))
  done(matches.map(value => ({ value })))
}

function display(data: Detail) {
  detail.value = data
  id.value = data.article.id
  category.value = categoryLabel(data.article.category)
  const current = data.versions[0]
  Object.assign(draft, { title: current.title, channel: current.channel ?? '', body: current.body })
  note.value = ''
}
async function run(operation: () => Promise<Detail>, success?: string) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    display(await operation())
    if (success) { ElMessage.success(success); emit('changed') }
  } catch (e) {
    error.value = errorMessage(e)
  } finally { busy.value = false }
}
function reload() {
  const key = id.value
  if (key) void run(() => knowledgeApi.get(key))
}
function save() {
  if (!valid.value) return
  const payload: Draft = { title: draft.title.trim(), channel: draft.channel.trim() || null, body: draft.body.trim() }
  const key = id.value
  const version = latest.value
  if (key && version) void run(() => knowledgeApi.edit(key, version, payload), '草稿已保存')
  else void run(() => knowledgeApi.create(requestId, props.categories.find(key => categoryLabel(key) === category.value.trim()) ?? category.value.trim(), payload), '草稿已创建')
}
function revise() {
  const article = detail.value?.article
  if (article) void run(() => knowledgeApi.revise(article), '已创建修订草稿')
}
const results: Record<Action, string> = {
  SUBMIT: '已提交审核', APPROVE: '审核已通过', REJECT: '已退回稿件', PUBLISH: '新版本已上线', RETIRE: '线上版本已停用',
}
function act(version: Version, action: Action) {
  const key = id.value
  if (key) void run(() => knowledgeApi.act(key, version, action, note.value.trim() || undefined), results[action])
}
onMounted(reload)
</script>

<template>
  <el-drawer v-model="open" :title="id ? '资料详情' : '新建资料'" size="min(600px, 94vw)" @closed="emit('close')">
    <p v-if="error" class="error" role="alert">{{ error }} <el-button v-if="id" link type="primary" @click="reload">重新加载</el-button></p>
    <p v-if="id && !detail && busy">正在读取版本…</p>
    <template v-if="!id || detail">
      <div v-if="detail && latest" class="summary">
        <span>{{ categoryLabel(detail.article.category) }} · 当前修订 v{{ latest.version }} · {{ statusLabel(latest.status) }}</span>
        <strong>{{ live ? '线上 v' + live.version : '未上线' }}</strong>
      </div>
      <el-form v-if="editable" label-position="top" @submit.prevent="save">
        <el-form-item v-if="!id" label="商品类别"><el-autocomplete v-model="category" :maxlength="16" placeholder="选择或输入商品类别"
          :fetch-suggestions="suggestCategories" /></el-form-item>
        <el-form-item label="标题" required><el-input v-model="draft.title" maxlength="120" /></el-form-item>
        <el-form-item label="适用渠道"><el-input v-model="draft.channel" maxlength="40" placeholder="留空适用此类别的所有渠道" /></el-form-item>
        <el-form-item label="编辑指引" required><el-input v-model="draft.body" type="textarea" :rows="7"
          maxlength="2000" show-word-limit placeholder="按段落填写写作要求和需要核对的内容" /></el-form-item>
        <el-button type="primary" native-type="submit" :disabled="busy || !valid || (!!id && !changed)">保存草稿</el-button>
        <el-button v-if="latest && !isPersonal" :disabled="busy || changed" @click="act(latest, 'SUBMIT')">提交审核</el-button>
      </el-form>
      <div v-else-if="latest">
        <h2>{{ latest.title }}</h2><small>{{ latest.channel || '所有渠道' }}</small><p class="body">{{ latest.body }}</p>
        <p v-if="!isPersonal && latest.reviewNote">审核意见 · {{ latest.reviewNote }}</p>
      </div>
      <div v-if="detail && latest" class="actions">
        <template v-if="canReview">
          <label for="review-note">审核意见</label>
          <el-input id="review-note" v-model="note" maxlength="500" placeholder="退回时请说明原因" />
          <el-button type="primary" :disabled="busy" @click="act(latest, 'APPROVE')">审核通过</el-button>
          <el-button :disabled="busy || !note.trim()" @click="act(latest, 'REJECT')">退回修改</el-button>
        </template>
        <el-button v-if="readyToPublish"
          type="primary" :disabled="busy || (editable && changed)"
          @click="act(latest, 'PUBLISH')">发布 v{{ latest.version }}</el-button>
        <el-button v-if="canRevise" :disabled="busy" @click="revise">创建修订草稿</el-button>
        <el-button v-if="canPublish && live" type="danger" plain :disabled="busy"
          @click="act(live, 'RETIRE')">停用线上 v{{ live.version }}</el-button>
      </div>
      <section v-if="detail" class="history">
        <h2>版本记录</h2>
        <details v-for="v in detail.versions" :key="v.version" :open="v.version === latest?.version">
          <summary><b>v{{ v.version }}</b> {{ statusLabel(v.status) }} · {{ v.author }}</summary>
          <dl>
            <dt>最后更新</dt><dd>{{ displayTime(v.updatedAt) }}</dd>
            <template v-if="!isPersonal && v.submittedAt"><dt>提交</dt><dd>{{ v.author }} · {{ displayTime(v.submittedAt) }}</dd></template>
            <template v-if="!isPersonal && v.reviewedAt"><dt>审核</dt><dd>{{ v.reviewer }} · {{ displayTime(v.reviewedAt) }}<p v-if="v.reviewNote">{{ v.reviewNote }}</p></dd></template>
            <template v-if="v.publishedAt"><dt>发布</dt><dd>{{ v.publisher }} · {{ displayTime(v.publishedAt) }}</dd></template>
            <template v-if="v.retiredAt"><dt>停用</dt><dd>{{ v.retiredBy }} · {{ displayTime(v.retiredAt) }}</dd></template>
          </dl>
          <template v-if="v.version !== latest?.version"><strong>{{ v.title }}</strong> · {{ v.channel || '所有渠道' }}<p class="body">{{ v.body }}</p></template>
        </details>
      </section>
    </template>
  </el-drawer>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.summary { border-left: 3px solid $brand; display: flex; justify-content: space-between; gap: 12px;
  padding: 10px 12px; background: $brand-soft; margin-bottom: 20px; font-size: 13px; }
.summary strong { white-space: nowrap; }
h2 { font-size: 16px; margin: 0 0 8px; }
small, dt { color: $text-secondary; }
.body { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }
.actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 16px; }
.actions .el-button { margin-left: 0; }
.history { margin-top: 26px; border-top: 1px solid $border; padding-top: 16px; }
.history details { padding: 12px 0; border-bottom: 1px solid $border; }
.history summary { cursor: pointer; }
.history b { margin-right: 8px; }
dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 12px; font-size: 13px; }
dd { margin: 0; overflow-wrap: anywhere; }
dd p { margin: 5px 0; }
.error { color: #a33d36; }
</style>
