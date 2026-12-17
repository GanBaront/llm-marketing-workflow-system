<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
import ProductAssetLibrary from "../studio/ProductAssetLibrary.vue"
// 组件职责：宣传文案生成工作台，左侧为创作设置（选择商品、上传关联物料、目标平台、语气、补充要求），右侧展示任务进度与生成的候选文案、标签和质量检查结果。
// 主要交互：支持从营销活动带参进入（固定商品与渠道）、提交生成任务并轮询状态、切换候选方案、复制文案、失败重试与重新生成。
import { computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  ArrowRight, Check, Copy, Layers2, RefreshCw,
  Sparkles, WandSparkles,
} from 'lucide-vue-next'
import { useGenerationWorkbench } from './useGenerationWorkbench'
import type { CopyTone } from '../../shared/api/generation'
import MaterialInput from '../studio/MaterialInput.vue'
import { copyPlatforms } from '../../shared/copyPlatforms'
const {
  platforms, requirementsLimit, copyTone, requirements, products, selectedProductId,
  campaign, campaignError,
  productLoading, productError, task, taskId, submitting, polling, taskError,
  activeCandidateIndex, activeCandidate, isBusy, taskIsDemo,
  loadProducts, startGeneration, retryTaskQuery, copyActiveCopy,
} = useGenerationWorkbench()
const toneOptions: { label: string; value: CopyTone }[] = [
  { label: '清新自然', value: 'FRESH_NATURAL' },
  { label: '活泼有趣', value: 'PLAYFUL' },
  { label: '专业可信', value: 'PROFESSIONAL' },
  { label: '温暖治愈', value: 'WARM' },
]
const isTaskActive = computed(() => task.value?.status === 'QUEUED' || task.value?.status === 'PROCESSING')
const resultTitle = computed(() => {
  if (submitting.value) return '正在提交生成任务'
  if (isTaskActive.value) return '任务处理中'
  if (task.value?.status === 'SUCCEEDED') return '任务已完成'
  if (task.value?.status === 'FAILED') return '生成失败'
  if (task.value?.status === 'CANCELLED') return '任务已取消'
  if (taskError.value) return '暂时无法完成'
  return '等待开始创作'
})
const resultDescription = computed(() => {
  if (task.value?.status === 'PROCESSING') return task.value.stage || '正在准备生成内容'
  if (task.value?.status === 'QUEUED') return '任务已排队，正在等待处理'
  if (task.value?.status === 'SUCCEEDED') return '结果来自当前后端响应，请核实商品信息后再使用'
  if (task.value?.status === 'FAILED') return task.value.error?.message || '任务处理失败，请调整要求后重试'
  if (task.value?.status === 'CANCELLED') return '本次生成任务已取消'
  if (taskError.value) return taskError.value
  return '完成左侧设置后，任务状态和生成结果会显示在这里'
})
function statusLabel(status: string) {
  const labels: Record<string, string> = {
    QUEUED: '排队中',
    PROCESSING: '处理中',
    SUCCEEDED: '已完成',
    FAILED: '失败',
    CANCELLED: '已取消',
  }
  return labels[status] ?? status
}
async function handleGenerate() {
  await startGeneration()
  if (task.value?.status === 'SUCCEEDED') ElMessage.success('任务结果已加载')
}
async function handleCopy() {
  const copied = await copyActiveCopy()
  ElMessage[copied ? 'success' : 'error'](copied ? '文案已复制' : '复制失败，请检查浏览器剪贴板权限')
}
onMounted(loadProducts)
</script>
<template>
  <div class="page-wrap">
    <header class="page-heading">
      <div>
        <h1>宣传文案</h1>
        <p>上传商品物料，选择目标平台，在右侧生成和复制文案。</p>
      </div>
    </header>
    <div v-if="campaign" class="campaign-banner">
      <div><strong>活动创作：{{ campaign.name }}</strong><p>{{ campaign.objective }} · {{ campaign.channels.join('、') }} · {{ campaign.theme }}</p></div>
      <router-link to="/campaigns">活动管理</router-link>
    </div>
    <div v-if="campaignError" class="inline-error campaign-error" role="alert"><span>{{ campaignError }}</span><router-link to="/campaigns">返回活动</router-link></div>
    <div class="workbench">
      <section class="config-panel panel" aria-labelledby="config-title">
        <div class="panel-heading">
          <div class="heading-icon"><WandSparkles :size="17" /></div>
          <div><h2 id="config-title">创作设置</h2><p>选择商品并描述创作方向</p></div>
        </div>
        <div class="field">
          <div class="label-row"><label for="product-select">关联商品 <b>*</b></label></div>
          <div v-if="productError" class="inline-error" role="alert">
            <span>{{ productError }}</span>
            <button type="button" @click="loadProducts">重试</button>
          </div>
          <div v-else-if="!productLoading && products.length === 0" class="inline-empty">
            当前没有可用于生成的商品，{{ can('catalog.write') ? '请先添加商品。' : '请联系有权限的成员添加商品。' }}
          </div>
          <el-select
            v-else
            id="product-select"
            v-model="selectedProductId"
            class="full-width"
            size="large"
            :loading="productLoading"
            :disabled="isBusy || productLoading || Boolean(campaign)"
            placeholder="请选择商品"
          >
            <el-option v-for="item in products" :key="item.id" :value="item.id" :label="item.name">
              <span>{{ item.name }}</span>
              <span class="product-meta">{{ item.brandName }}<i v-if="item.demo === 'DEMO'">演示</i></span>
            </el-option>
          </el-select>
          <small v-if="selectedProductId && !productError" class="field-hint">
            <Check :size="12" />仅使用已确认商品事实
            <router-link class="manage-link" to="/products">{{ can('catalog.write') ? '管理商品资料' : '查看商品资料' }}</router-link>
          </small>
        </div>
        <div class="field">
          <MaterialInput :key="selectedProductId" :product-id="selectedProductId" :campaign-id="campaign?.id" :disabled="!selectedProductId || isBusy || !!campaignError" />
          <small class="field-hint">物料关联到所选商品。文案取材于已确认的商品事实。</small>
        </div>
        <div class="field">
          <label for="platform-select">目标平台</label>
          <div v-if="campaign">{{ campaign.channels.join('、') }}</div>
          <el-select v-else id="platform-select" class="full-width" v-model="platforms" multiple :disabled="isBusy" placeholder="选择目标平台">
            <el-option v-for="name in copyPlatforms" :key="name" :label="name" :value="name"/>
          </el-select>
        </div>
        <div class="field">
          <label for="tone-select">整体语气</label>
          <el-select id="tone-select" v-model="copyTone" class="full-width" :disabled="isBusy">
            <el-option v-for="item in toneOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </div>
        <div class="field">
          <div class="label-row"><label for="requirements">补充创作要求</label><span class="optional">选填</span></div>
          <el-input
            id="requirements"
            v-model="requirements"
            type="textarea"
            :rows="3"
            :maxlength="requirementsLimit"
            show-word-limit
            resize="none"
            :disabled="isBusy"
            placeholder="描述希望呈现的场景或重点"
          />
        </div>
        <p v-if="requirements.length > requirementsLimit" role="alert">补充要求共 {{ requirements.length }} 字，请缩短至 {{ requirementsLimit }} 字以内。</p>
        <div class="config-note">
          <Sparkles :size="14" />
          <span>仅使用已确认商品事实生成文案，{{ isPersonal ? '使用前请核对结果' : '登记发布前需由其他成员审核' }}</span>
        </div>
      </section>
      <section class="result-panel panel" aria-labelledby="result-title">
        <div class="result-top">
          <div class="panel-heading">
            <div class="result-icon"><Layers2 :size="17" /></div>
            <div><h2 id="result-title">创作结果</h2><p>{{ resultDescription }}</p></div>
          </div>
          <span v-if="taskIsDemo" class="demo-badge"><i />演示商品资料</span>
        </div>
        <button
          class="generate-button"
          type="button"
          :disabled="isBusy || productLoading || products.length === 0 || !selectedProductId || Boolean(campaignError) || (!campaign && !platforms.length) || requirements.length > requirementsLimit"
          @click="handleGenerate"
        >
          <el-icon v-if="isBusy" class="is-loading"><RefreshCw :size="16" /></el-icon>
          <Sparkles v-else :size="16" />
          {{ submitting ? '正在提交…' : polling ? '正在查询任务…' : task?.status === 'SUCCEEDED' ? '重新生成宣传文案' : '一键生成宣传文案' }}
          <ArrowRight :size="15" />
        </button>
        <div v-if="taskError" class="task-error" role="alert">
          <span>{{ taskError }}</span>
          <button v-if="taskId" type="button" :disabled="isBusy" @click="retryTaskQuery">重试查询</button>
          <button v-else type="button" :disabled="isBusy || !selectedProductId" @click="handleGenerate">重新提交</button>
        </div>
        <div v-if="submitting || isTaskActive" class="task-progress" aria-live="polite">
          <div class="progress-label">
            <strong>{{ resultTitle }}</strong>
            <span>{{ task ? statusLabel(task.status) : '提交中' }}</span>
          </div>
          <el-progress :percentage="task?.progress ?? 0" :show-text="false" />
          <p>{{ task?.stage || (submitting ? '正在创建任务' : '等待下一次状态查询') }}</p>
        </div>
        <div v-else-if="task?.status === 'FAILED' || task?.status === 'CANCELLED'" class="task-state" role="status">
          <div class="state-mark failed"><RefreshCw v-if="task.status === 'FAILED'" :size="20" /><span v-else>×</span></div>
          <h3>{{ resultTitle }}</h3>
          <p>{{ resultDescription }}</p>
          <button v-if="task.status === 'FAILED'" class="primary-action" type="button" @click="handleGenerate">调整参数后重试</button>
        </div>
        <div v-else-if="task?.status === 'SUCCEEDED'" class="generated-content">
          <div v-if="task.result?.candidates.length" class="candidate-head">
            <strong>候选方案</strong>
            <div v-if="task.result.candidates.length > 1" class="candidate-switch">
              <button
                v-for="(item, index) in task.result.candidates"
                :key="item.id"
                type="button"
                :class="{ active: activeCandidateIndex === index }"
                :aria-label="'查看候选方案 ' + (index + 1)"
                @click="activeCandidateIndex = index"
              >{{ String(index + 1).padStart(2, '0') }}</button>
            </div>
          </div>
          <div v-if="activeCandidate" class="copy-preview">
            <div class="copy-label">
              <span>宣传文案</span>
              <button class="copy-button" type="button" @click="handleCopy"><Copy :size="13" />复制</button>
            </div>
            <h3>{{ activeCandidate.copyTitle }}</h3>
            <p>{{ activeCandidate.copyBody }}</p>
            <div v-if="activeCandidate.hashtags.length" class="hashtags">
              <span v-for="tag in activeCandidate.hashtags" :key="tag">#{{ tag }}</span>
            </div>
          </div>
          <div v-else class="inline-empty result-empty">任务已完成，但没有返回候选内容。</div>
          <div v-if="task.result?.qualityChecks.length" class="quality-checks">
            <strong>基础质量检查（辅助提示）</strong>
            <div v-for="check in task.result.qualityChecks" :key="check.name" class="quality-item">
              <span :class="{ passed: check.passed }">{{ check.passed ? '通过' : '未通过' }}</span>
              <span>{{ check.name }}：{{ check.message }}</span>
            </div>
          </div>
        </div>
        <div v-else-if="!taskError" class="empty-result">
          <div class="empty-art"><div class="empty-glow" /><div class="empty-card card-back"><span /><i /><b /></div><div class="empty-card card-front"><div class="empty-spark"><Sparkles :size="21" /></div><span /><i /><i /><b /></div></div>
          <h3>{{ resultTitle }}</h3>
          <p>{{ resultDescription }}</p>
          <div class="empty-steps"><span><i>1</i>选择商品</span><b /><span><i>2</i>完善创作要求</span><b /><span><i>3</i>提交生成任务</span></div>
        </div>
        <div class="result-footer">
          <div><span class="footer-dot" />{{ isPersonal ? '使用前请核对结果' : '文案审核通过后可登记发布' }}</div>
          <span v-if="task?.taskId">任务编号：{{ task.taskId }}</span>
        </div>
      </section>
    </div>
    <ProductAssetLibrary v-model="selectedProductId" :products="products" :disabled="isBusy || !!campaign" :revision="task?.updatedAt" @selected="p => { if (!products.some(item => item.id === p.id)) products.push({ ...p, demo: p.demo ? 'DEMO' : undefined }) }" />
    <aside class="bottom-tip">
      <span><Sparkles :size="13" />灵感提示</span>
      <p>试试描述具体的使用场景，例如「周末野餐时，与朋友分享的轻松氛围」。</p>
      <button type="button" :disabled="isBusy" @click="requirements = '周末野餐时，与朋友分享的轻松氛围'">试试这个 <ArrowRight :size="12" /></button>
    </aside>
  </div>
</template>
<style scoped lang="scss" src="./GenerationWorkbench.scss"></style>
