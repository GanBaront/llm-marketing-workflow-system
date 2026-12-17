import { computed } from 'vue'
import { can, isPersonal } from '../../shared/workspace'

const labels: Record<string,string> = {
  COPY:'宣传文案生成完成', IMAGE:'商品图生成完成', REMIX:'参考样式生成完成', PHOTO:'图片处理完成',
  FAILED:'生成任务失败', PARTIAL:'批量任务部分失败', FLOW_DONE:'工作流全部完成', FLOW_FAILED:'工作流节点失败',
  FLOW_BATCH:'所选节点完成', FLOW_PARTIAL:'工作流部分完成', PENDING:'新增待审核文案',
  APPROVED:'文案审核通过', REJECTED:'文案审核退回', RISK:'文案质量风险',
  START:'活动即将开始', END:'活动即将结束', FACT:'商品资料待确认',
  KNOW_PENDING:'知识待审核', KNOW_RESULT:'知识审核结果', KNOW_PUBLISHED:'知识发布更新', SERVICE:'AI 服务异常'
}

export const types = computed<Record<string,string>>(() => Object.fromEntries(Object.entries(labels).filter(([key]) => {
  if (key === 'PENDING') return !isPersonal.value && can('review')
  if (key === 'KNOW_PENDING') return !isPersonal.value && can('knowledge.review')
  if (key === 'KNOW_RESULT') return !isPersonal.value && can('knowledge.write')
  if (key === 'APPROVED' || key === 'REJECTED') return !isPersonal.value && can('create')
  if (key === 'START' || key === 'END') return can('campaign.read')
  if (key === 'FACT') return can('catalog.write')
  if (key === 'KNOW_PUBLISHED') return can('knowledge.read')
  if (key === 'SERVICE') return can('platform') || can('create')
  return can('create')
})))
