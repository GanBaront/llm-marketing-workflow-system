// 文件职责：宣传文案生成工作台的状态管理组合式函数，负责任务提交与轮询。
// 主要内容：导出 useGenerationWorkbench，封装商品/活动加载、文案任务创建（generationApi）、按递增间隔轮询任务结果与文案复制。
import { pref } from '../settings/preferences'
import { retainWhileGenerating } from '../../shared/runningWorkbench'
import { computed, onBeforeUnmount, ref } from 'vue'
import { AxiosError } from 'axios'
import { useRoute } from 'vue-router'
import { COPY_REQUIREMENTS_LIMIT, generationApi, type CopyTone, type GenerationTask, type ProductSummary, type TaskStatus } from '../../shared/api/generation'
import { campaignApi, type Campaign } from '../../shared/api/campaigns'

const POLL_DELAYS = [1_000, 2_000, 3_000, 5_000]
const TERMINAL_STATUSES: TaskStatus[] = ['SUCCEEDED', 'FAILED', 'CANCELLED']

function getErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof AxiosError) {
    const message = error.response?.data?.message
    if (typeof message === 'string' && message.trim()) return message
  }
  return fallback
}

export function useGenerationWorkbench() {
  const route = useRoute()
  const campaignId = ref(typeof route.query.campaignId === 'string' ? route.query.campaignId : '')
  const campaign = ref<Campaign | null>(null)
  const campaignError = ref('')
  const platforms = ref<string[]>([...pref.platforms])
  const copyTone = ref<CopyTone>(pref.tone)
  const requirements = ref(pref.prompt)
  const platformBrief = computed(() => campaign.value || !platforms.value.length ? '' : '按平台分别写一段文案并标出平台名（' + platforms.value.join('、') + '）。')
  const requirementsLimit = computed(() => COPY_REQUIREMENTS_LIMIT - platformBrief.value.length)
  const products = ref<ProductSummary[]>([])
  const selectedProductId = ref('')
  const productLoading = ref(true)
  const productError = ref('')
  const task = ref<GenerationTask | null>(null)
  const taskId = ref('')
  const taskIsDemo = ref(false)
  const submitting = ref(false)
  const polling = ref(false)
  const taskError = ref('')
  const activeCandidateIndex = ref(0)
  const pollAttempt = ref(0)
  let disposed = false
  let pollTimer: number | undefined

  const isBusy = computed(() => submitting.value || polling.value)
  retainWhileGenerating(isBusy)
  const selectedProduct = computed(() => products.value.find(item => item.id === selectedProductId.value) ?? null)
  const selectedProductIsDemo = computed(() => selectedProduct.value?.demo === 'DEMO')
  const activeCandidate = computed(() => task.value?.result?.candidates[activeCandidateIndex.value] ?? null)

  function clearPollTimer() {
    if (pollTimer !== undefined) {
      window.clearTimeout(pollTimer)
      pollTimer = undefined
    }
  }

  async function loadProducts() {
    productLoading.value = true
    productError.value = ''
    campaignError.value = ''
    campaign.value = null
    try {
      const response = await generationApi.listProducts(1, 100)
      products.value = response.items
      if (!products.value.some(item => item.id === selectedProductId.value)) {
        selectedProductId.value = products.value[0]?.id ?? ''
      }
      if (campaignId.value) {
        campaign.value = await campaignApi.get(campaignId.value)
        if (campaign.value.status === 'COMPLETED' || campaign.value.status === 'ARCHIVED') {
          campaignError.value = '已完成或归档的活动不能发起新文案任务。'
        } else if (!products.value.some(item => item.id === campaign.value?.productId)) {
          campaignError.value = '活动关联商品当前不可用，请先启用商品后再创作。'
        } else {
          selectedProductId.value = campaign.value.productId
          copyTone.value = campaign.value.copyTone
          requirements.value = campaign.value.requirements ?? ''
        }
      }
    } catch (error) {
      if (campaignId.value) campaignError.value = getErrorMessage(error, '活动资料加载失败，请返回活动列表重试。')
      else productError.value = getErrorMessage(error, '商品加载失败，请检查网络后重试。')
    } finally {
      productLoading.value = false
    }
  }

  async function fetchTask(scheduleNextPoll: boolean) {
    if (disposed || !taskId.value) return
    clearPollTimer()
    taskError.value = ''
    polling.value = true
    try {
      const result = await generationApi.getTask(taskId.value)
      if (disposed) return
      task.value = result
      activeCandidateIndex.value = 0
      if (TERMINAL_STATUSES.includes(result.status)) {
        polling.value = false
        return
      }
      if (scheduleNextPoll) {
        const delay = POLL_DELAYS[Math.min(pollAttempt.value, POLL_DELAYS.length - 1)]
        pollAttempt.value += 1
        pollTimer = window.setTimeout(() => void fetchTask(true), delay)
      } else {
        polling.value = false
      }
    } catch (error) {
      taskError.value = getErrorMessage(error, '任务状态查询失败，可重试查询。')
      polling.value = false
    }
  }

  async function startGeneration() {
    if (isBusy.value || !selectedProductId.value || campaignError.value ||
        (!campaign.value && !platforms.value.length) || requirements.value.length > requirementsLimit.value) return
    clearPollTimer()
    submitting.value = true
    taskError.value = ''
    task.value = null
    taskId.value = ''
    taskIsDemo.value = selectedProductIsDemo.value
    pollAttempt.value = 0
    try {
      const created = await generationApi.createTask({
        productId: selectedProductId.value,
        campaignId: campaignId.value || undefined,
        mode: 'TEXT_ONLY',
        copyTone: copyTone.value,
        imageRatio: 'PORTRAIT_3_4',
        requirements: (platformBrief.value + requirements.value.trim()) || undefined,
      })
      taskId.value = created.taskId
      await fetchTask(true)
    } catch (error) {
      taskError.value = getErrorMessage(error, '生成任务提交失败，请稍后重试。')
    } finally {
      submitting.value = false
    }
  }

  async function retryTaskQuery() {
    if (isBusy.value || !taskId.value) return
    pollAttempt.value = 0
    await fetchTask(true)
  }

  async function copyActiveCopy(): Promise<boolean> {
    if (!activeCandidate.value) return false
    const text = [activeCandidate.value.copyTitle, activeCandidate.value.copyBody].filter(Boolean).join('\n\n')
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch {
      return false
    }
  }

  onBeforeUnmount(() => { disposed = true; clearPollTimer() })

  return {
    platforms, requirementsLimit, copyTone, requirements, products, selectedProductId, campaignId, campaign, campaignError,
    productLoading, productError, task, taskId, submitting, polling, taskError,
    activeCandidateIndex, activeCandidate, isBusy, selectedProductIsDemo, taskIsDemo,
    loadProducts, startGeneration, retryTaskQuery, copyActiveCopy,
  }
}
