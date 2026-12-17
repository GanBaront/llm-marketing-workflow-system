<script setup lang="ts">
import { can } from '../../shared/workspace'
// 组件职责：营销活动新建/编辑弹窗，以四步向导（活动信息、商品与客群、渠道与主题、确认）收集活动资料并在最后一步汇总。
// 主要交互：分步校验与上一步/下一步切换、多选营销渠道、编辑时回填活动数据，提交时向父组件 emit save 事件。
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { Product } from '../../shared/api/catalog'
import type { Campaign, CampaignInput, CampaignStatus } from '../../shared/api/campaigns'
import type { CopyTone } from '../../shared/api/generation'
import { copyPlatforms } from '../../shared/copyPlatforms'

const props = defineProps<{ modelValue: boolean; campaign: Campaign | null; products: Product[]; saving: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; save: [payload: CampaignInput] }>()
const visible = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) })
const step = ref(0)
const channels = ref<string[]>([])
const form = reactive<CampaignInput>(emptyForm())
const tones: { label: string; value: CopyTone }[] = [
  { label: '清新自然', value: 'FRESH_NATURAL' }, { label: '活泼有趣', value: 'PLAYFUL' },
  { label: '专业可信', value: 'PROFESSIONAL' }, { label: '温暖亲切', value: 'WARM' },
]
const statuses: { label: string; value: CampaignStatus }[] = [
  { label: '草稿', value: 'DRAFT' }, { label: '进行中', value: 'ACTIVE' },
  { label: '已完成', value: 'COMPLETED' }, { label: '已归档', value: 'ARCHIVED' },
]
const selectedProduct = computed(() => props.products.find(item => item.id === form.productId))

function emptyForm(): CampaignInput {
  return { name: '', productId: '', objective: '', targetAudience: '', channels: [], theme: '',
    copyTone: 'FRESH_NATURAL', requirements: '', status: 'DRAFT', startAt: null, endAt: null }
}

function reset() {
  step.value = 0
  const item = props.campaign
  Object.assign(form, item ? {
    name: item.name, productId: item.productId, objective: item.objective,
    targetAudience: item.targetAudience, channels: [...item.channels], theme: item.theme,
    copyTone: item.copyTone, requirements: item.requirements ?? '', status: item.status,
    startAt: item.startAt, endAt: item.endAt,
  } : emptyForm())
  channels.value = [...form.channels]
}

function next() {
  if (step.value === 0 && (!form.name.trim() || !form.objective.trim())) return ElMessage.warning('请填写活动名称和营销目标')
  if (step.value === 1 && (!form.productId || !form.targetAudience.trim())) return ElMessage.warning('请选择商品并填写目标客群')
  if (step.value === 2 && (!channels.value.length || !form.theme.trim())) return ElMessage.warning('请至少选择一个渠道并填写活动主题')
  if (step.value < 3) step.value += 1
}

function submit() {
  if (!form.name.trim() || !form.productId || !form.objective.trim() || !form.targetAudience.trim()
      || !channels.value.length || !form.theme.trim()) return ElMessage.warning('请完成活动必填资料')
  if (form.startAt && form.endAt && form.endAt < form.startAt) return ElMessage.warning('结束时间不能早于开始时间')
  form.channels = [...channels.value]
  emit('save', { ...form })
}

watch(() => [props.modelValue, props.campaign] as const, ([open]) => { if (open) reset() })
</script>

<template>
  <el-dialog v-model="visible" :title="campaign ? '编辑营销活动' : '创建营销活动'" width="min(720px,94vw)" destroy-on-close>
    <el-steps :active="step" align-center finish-status="success" class="wizard-steps">
      <el-step title="活动信息" /><el-step title="商品与客群" /><el-step title="渠道与主题" /><el-step title="确认" />
    </el-steps>
    <el-form label-position="top" class="campaign-form">
      <template v-if="step === 0">
        <el-form-item label="活动名称" required><el-input v-model="form.name" maxlength="160" show-word-limit placeholder="例如：夏日清爽饮品推广" /></el-form-item>
        <el-form-item label="营销目标" required><el-input v-model="form.objective" maxlength="500" type="textarea" :rows="3" placeholder="描述希望通过本次活动达成的目标" /></el-form-item>
        <div class="form-grid"><el-form-item label="开始时间"><el-date-picker v-model="form.startAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm" placeholder="选填" /></el-form-item><el-form-item label="结束时间"><el-date-picker v-model="form.endAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm" placeholder="选填" /></el-form-item></div>
      </template>
      <template v-else-if="step === 1">
        <el-form-item label="关联商品" required><el-select v-model="form.productId" filterable placeholder="选择启用中的商品"><el-option v-for="product in products.filter(item => item.status === 'ACTIVE')" :key="product.id" :label="product.name" :value="product.id" /></el-select><small v-if="selectedProduct?.demo" class="demo-hint">当前为演示商品资料</small></el-form-item>
        <p v-if="!products.some(item => item.status === 'ACTIVE')" class="no-products">当前没有启用商品，{{ can('catalog.write') ? '请先到商品管理添加并启用商品。' : '请联系有权限的成员添加并启用商品。' }}</p>
        <el-form-item label="目标客群" required><el-input v-model="form.targetAudience" maxlength="500" type="textarea" :rows="3" placeholder="描述活动希望触达的人群" /></el-form-item>
      </template>
      <template v-else-if="step === 2">
        <el-form-item label="营销渠道" required><el-select v-model="channels" multiple filterable placeholder="选择目标平台"><el-option v-for="name in copyPlatforms" :key="name" :label="name" :value="name" /></el-select></el-form-item>
        <el-form-item label="内容主题" required><el-input v-model="form.theme" maxlength="500" type="textarea" :rows="2" placeholder="描述活动内容主题与创意方向" /></el-form-item>
        <div class="form-grid"><el-form-item label="文案风格"><el-select v-model="form.copyTone"><el-option v-for="tone in tones" :key="tone.value" :label="tone.label" :value="tone.value" /></el-select></el-form-item><el-form-item label="活动状态"><el-select v-model="form.status"><el-option v-for="item in statuses" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item></div>
        <el-form-item label="额外创作要求"><el-input v-model="form.requirements" maxlength="200" type="textarea" :rows="2" show-word-limit placeholder="选填" /></el-form-item>
      </template>
      <template v-else>
        <div class="summary-card"><div><small>活动名称</small><strong>{{ form.name }}</strong></div><div><small>营销目标</small><span>{{ form.objective }}</span></div><div><small>关联商品</small><span>{{ selectedProduct?.name || '请选择商品' }}</span></div><div><small>目标客群</small><span>{{ form.targetAudience }}</span></div><div><small>渠道 / 主题</small><span>{{ channels.join('、') }} · {{ form.theme }}</span></div><div><small>文案风格 / 状态</small><span>{{ tones.find(item => item.value === form.copyTone)?.label }} · {{ statuses.find(item => item.value === form.status)?.label }}</span></div></div>
        <p class="summary-note">有创作权限的成员可从活动发起文案生成，活动目标、客群、渠道和主题会作为创作方向传入 AI 工作流。</p>
      </template>
    </el-form>
    <template #footer><div class="dialog-footer"><el-button @click="visible = false">取消</el-button><span /><el-button v-if="step > 0" @click="step -= 1">上一步</el-button><el-button v-if="step < 3" type="primary" @click="next">下一步</el-button><el-button v-else type="primary" :loading="saving" :disabled="saving" @click="submit">保存活动</el-button></div></template>
  </el-dialog>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.wizard-steps{margin:4px 0 25px}.campaign-form{padding:0 5px;min-height:300px}.campaign-form .el-select,.campaign-form .el-date-editor{width:100%}.form-grid{display:grid;grid-template-columns:1fr 1fr;gap:16px}.demo-hint{display:block;color:$warning;margin-top:6px}.no-products{color:$warning;background:#fff9ed;padding:10px 12px;border-radius:6px;font-size:12px}.summary-card{display:grid;gap:13px;padding:18px;background:#fafbfc;border:1px solid $border;border-radius:8px}.summary-card>div{display:grid;grid-template-columns:130px 1fr;gap:12px;line-height:1.6}.summary-card small{color:$text-muted}.summary-card strong{font-weight:600}.summary-note{color:$text-secondary;background:#f7f6ff;padding:11px 13px;border-radius:6px;font-size:12px;line-height:1.6}.dialog-footer{display:flex;align-items:center;gap:8px}.dialog-footer>span{flex:1}@media(max-width:650px){.form-grid{grid-template-columns:1fr;gap:0}.summary-card>div{grid-template-columns:1fr;gap:3px}.campaign-form{min-height:0}}
</style>
