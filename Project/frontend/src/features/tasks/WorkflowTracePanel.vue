<script setup lang="ts">
// 组件职责：工作流追踪面板，展示文案生成任务的执行记录：类别分支与模板版本、目标平台、模型参数、选入的商品事实与类别知识资料、触发改写原因，以及各执行节点的耗时与状态。
import { computed } from 'vue'
import type { WorkflowTrace } from '../../shared/api/generation'

const props = defineProps<{ trace: WorkflowTrace }>()
const snapshot = computed(() => props.trace.context)
const categories = { fresh: '生鲜', digital: '数码', general: '通用' }
const nodeNames: Record<string, string> = {
  prepare_context: '选取商品资料', generate_copy: '生成文案', check_fresh_copy: '生鲜事实检查',
  check_digital_copy: '数码规格检查', quality_check: '通用质量检查', rewrite_copy: '定向改写',
  finalize_result: '整理结果',
}
</script>

<template>
  <section class="workflow-trace" aria-label="工作流记录">
    <h2>工作流记录</h2>
    <dl class="settings">
      <dt>类别分支</dt><dd>{{ categories[snapshot.category] }} · {{ snapshot.templateVersion }}</dd>
      <dt v-if="snapshot.channels.length">目标平台</dt><dd v-if="snapshot.channels.length">{{ snapshot.channels.join('、') }}</dd>
      <dt>生成模型</dt><dd>{{ snapshot.model.name ?? '未记录' }}</dd>
      <template v-if="snapshot.model.temperature != null"><dt>采样温度</dt><dd>{{ snapshot.model.temperature }}</dd></template>
      <template v-if="snapshot.model.timeoutSeconds != null"><dt>单次超时上限</dt><dd>{{ snapshot.model.timeoutSeconds }} 秒</dd></template>
    </dl>
    <h3>商品事实</h3>
    <p v-if="!snapshot.selectedFacts.length">本次没有选入已确认事实。</p>
    <ul v-else class="facts">
      <li v-for="fact in snapshot.selectedFacts" :key="fact.id">
        <div><strong>{{ fact.name }}</strong> {{ fact.value }}</div>
        <small>#{{ fact.id }} · {{ snapshot.citedFactIds.includes(fact.id) ? '文案已引用' : '已选入上下文' }}</small>
      </li>
    </ul>
    <p v-if="snapshot.omittedFactCount">另有 {{ snapshot.omittedFactCount }} 条已确认事实因类别筛选或长度预算未选入。</p>
    <template v-if="snapshot.knowledgeSources">
      <h3>本次选入的类别资料</h3>
      <p v-if="!snapshot.knowledgeSources.length">本次未选入类别资料。</p>
      <ul v-else class="facts">
        <li v-for="item in snapshot.knowledgeSources" :key="item.articleId + ':' + item.chunkIndex">
          <strong>{{ item.title }}</strong> · v{{ item.version }} · 第 {{ item.chunkIndex }} 段
          <div>{{ item.text }}</div><small>{{ item.articleId }} · {{ item.channel || '所有渠道' }}</small>
        </li>
      </ul>
    </template>
    <h3 v-if="snapshot.rewriteReasons.length">触发改写的原因</h3>
    <ul v-if="snapshot.rewriteReasons.length"><li v-for="reason in snapshot.rewriteReasons" :key="reason">{{ reason }}</li></ul>
    <h3>执行节点</h3>
    <ol class="nodes">
      <li v-for="(node, index) in trace.nodes" :key="index">
        <span>{{ nodeNames[node.nodeKey] ?? node.nodeKey }}</span>
        <small>{{ node.status === 'FAILED' ? '执行失败' : '已执行' }} · {{ node.durationMs }} ms<span v-if="node.errorCode"> · {{ node.errorCode }}</span></small>
      </li>
    </ol>
  </section>
</template>

<style scoped>
.workflow-trace { border-top: 1px solid #e5e7eb; margin: 8px 0; padding: 16px 0; color: #303747; overflow-wrap: anywhere; }
h2 { margin: 0 0 14px; font-size: 15px; }
h3 { margin: 18px 0 8px; font-size: 14px; }
.settings { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
dt, small, p { color: #59647a; }
dd { margin: 0; }
ul, ol { padding-left: 20px; }
li, dd, dt, p { font-size: 13px; line-height: 1.65; }
.facts, .nodes { margin: 0; }
.facts li { margin-bottom: 6px; }
.nodes small { margin-left: 12px; }
</style>
