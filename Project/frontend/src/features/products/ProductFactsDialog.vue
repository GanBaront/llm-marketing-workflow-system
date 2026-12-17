<script setup lang="ts">
import { can } from '../../shared/workspace'
// 组件职责：商品事实弹窗，展示某商品的事实清单（用户录入/图片观察/AI 推测三类来源），只有已确认的用户事实会传入文案生成。
// 主要交互：添加新事实（含来源类型与来源说明）、用开关确认或撤销确认用户录入的事实。
import { computed, ref, watch } from 'vue'
import { ElMessage, vLoading } from 'element-plus'
import { catalogApi, type FactSource, type ProductFact } from '../../shared/api/catalog'

const props = defineProps<{ modelValue: boolean; productId: string; productName: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const visible = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) })
const facts = ref<ProductFact[]>([])
const loading = ref(false)
const saving = ref(false)
const name = ref('')
const value = ref('')
const sourceNote = ref('')
const sourceType = ref<FactSource>('USER_CONFIRMED')
const sourceLabels: Record<FactSource, string> = {
  USER_CONFIRMED: '用户录入', IMAGE_OBSERVED: '图片观察', AI_INFERRED: 'AI 推测',
}

async function load() {
  loading.value = true
  try { facts.value = await catalogApi.listFacts(props.productId) }
  catch { ElMessage.error('商品事实加载失败') }
  finally { loading.value = false }
}

async function add() {
  if (!name.value.trim() || !value.value.trim()) return ElMessage.warning('请填写事实名称和内容')
  saving.value = true
  try {
    await catalogApi.addFact(props.productId, {
      name: name.value.trim(), value: value.value.trim(), sourceType: sourceType.value, sourceNote: sourceNote.value.trim(),
    })
    name.value = ''; value.value = ''; sourceNote.value = ''
    ElMessage.success(sourceType.value === 'USER_CONFIRMED' ? '已添加并确认为商品事实' : '资料已添加，当前未确认')
    await load()
  } catch { ElMessage.error('添加失败，请检查内容和服务状态') }
  finally { saving.value = false }
}

async function toggleFact(fact: ProductFact, confirmed: string | number | boolean) {
  try {
    await catalogApi.confirmFact(fact.id, Boolean(confirmed))
    ElMessage.success(Boolean(confirmed) ? '事实已确认' : '已撤销确认')
    await load()
  } catch { ElMessage.error('事实状态更新失败') }
}

watch(() => [props.modelValue, props.productId] as const, ([isOpen]) => {
  if (isOpen) void load()
}, { immediate: true })
</script>

<template>
  <el-dialog v-model="visible" :title="`${productName} · 商品事实`" width="760px" destroy-on-close>
    <p class="fact-intro">只有已确认的用户事实会传入文案生成。图片观察和 AI 推测仅供参考。</p>
    <div v-loading="loading" class="facts-list">
      <div v-if="!loading && facts.length === 0" class="empty">还没有商品事实，添加商品资料可提升生成内容的事实依据。</div>
      <article v-for="fact in facts" :key="fact.id" class="fact-row">
        <div class="fact-main"><div class="fact-title"><strong>{{ fact.name }}</strong><el-tag size="small" :type="fact.sourceType === 'USER_CONFIRMED' ? 'info' : 'warning'" effect="plain">{{ sourceLabels[fact.sourceType] }}</el-tag></div><p>{{ fact.value }}</p><small v-if="fact.sourceNote">来源说明：{{ fact.sourceNote }}</small></div>
        <el-tag v-if="fact.sourceType === 'USER_CONFIRMED' && !can('catalog.write')" :type="fact.confirmed ? 'success' : 'info'">{{ fact.confirmed ? '已确认' : '未确认' }}</el-tag>
        <el-switch v-else-if="fact.sourceType === 'USER_CONFIRMED'" :model-value="fact.confirmed" active-text="已确认" inactive-text="未确认" inline-prompt @change="toggleFact(fact, $event)" />
        <el-tag v-else type="warning" effect="light">不可作为生成事实</el-tag>
      </article>
    </div>
    <template v-if="can('catalog.write')">
    <el-divider />
    <h3 class="form-title">添加商品资料</h3>
    <div class="fact-form">
      <el-input v-model="name" maxlength="120" placeholder="事实名称，例如：原料" />
      <el-select v-model="sourceType"><el-option label="用户录入（默认确认）" value="USER_CONFIRMED" /><el-option label="图片观察（未确认）" value="IMAGE_OBSERVED" /><el-option label="AI 推测（未确认）" value="AI_INFERRED" /></el-select>
      <el-input v-model="value" maxlength="2000" type="textarea" :rows="2" placeholder="填写事实内容；不要录入未经核实的功效、成分等信息" />
      <el-input v-model="sourceNote" maxlength="500" placeholder="来源说明（选填，如产品包装、品牌资料）" />
    </div>
    </template>
    <template #footer><el-button @click="visible = false">关闭</el-button><el-button v-if="can('catalog.write')" type="primary" :loading="saving" @click="add">添加资料</el-button></template>
  </el-dialog>
</template>

<style scoped lang="scss">
@use '../../styles/variables' as *;
.fact-intro{font-size:13px;color:$text-secondary;background:#f7f6ff;border-radius:6px;padding:10px 12px;margin:0 0 14px}.facts-list{max-height:300px;overflow:auto}.empty{padding:28px 12px;text-align:center;color:$text-muted;background:#fafbfc;border-radius:8px}.fact-row{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:13px 4px;border-bottom:1px solid $border}.fact-main{min-width:0;flex:1}.fact-title{display:flex;align-items:center;gap:9px}.fact-title strong{font-size:14px}.fact-main p{margin:7px 0 4px;line-height:1.6;color:$text-primary;white-space:pre-wrap;overflow-wrap:anywhere}.fact-main small{color:$text-muted}.form-title{font-size:15px;margin:0 0 12px}.fact-form{display:grid;grid-template-columns:1fr 1fr;gap:10px}.fact-form .el-textarea,.fact-form .el-input:last-child{grid-column:1/-1}@media(max-width:620px){.fact-row{align-items:flex-start;flex-direction:column}.fact-form{grid-template-columns:1fr}.fact-form .el-textarea,.fact-form .el-input:last-child{grid-column:auto}}
</style>
