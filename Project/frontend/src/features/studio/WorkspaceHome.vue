<script setup lang="ts">
import { can } from '../../shared/workspace'
// 组件职责：创作工作空间首页，以卡片网格展示全部六种创作工具（文案、详情图、参考样式、抠图、去水印、精修），每张卡片带输入/效果示例图与说明。
// 主要交互：点击卡片跳转到对应工具的工作台页面。
import { ArrowUpRight } from 'lucide-vue-next'
import { studioTools, toolPath, type StudioTool } from './tools'

const comparison: Record<StudioTool['key'], [string, string]> = {
  copy: ['商品物料', '文案样例'],
  details: ['商品原图', '主图与细节'],
  remix: ['参考海报', '同品类创作'],
  cutout: ['实景原图', '透明背景'],
  watermark: ['带水印原图', '去水印效果'],
  retouch: ['表面磨损', '精修效果'],
}
</script>
<template>
  <section v-if="can('create')" class="studio-home">
    <h1>创作工作空间</h1>
    <p>从输入与效果示例中，选择这次要用的创作工具。</p>
    <div class="tools">
      <router-link v-for="tool in studioTools" :key="tool.key" :to="toolPath(tool)" class="tool">
        <div class="comparison">
          <img :src="'/studio/' + tool.key + '.webp'" alt="" width="960" height="417">
          <div v-if="tool.key === 'copy'" class="copy-sample">
            <strong>把茶香留给午后</strong>
            <span>打开茶罐，给忙碌的日常<br>留一杯茶的时间。</span>
          </div>
          <div class="legend">
            <span v-for="label in comparison[tool.key]" :key="label">{{ label }}</span>
          </div>
        </div>
        <div class="caption">
          <div class="title"><component :is="tool.icon" :size="19"/><h2>{{ tool.title }}</h2><ArrowUpRight class="arrow" :size="18"/></div>
          <p>{{ tool.description }}</p>
        </div>
      </router-link>
    </div>
  </section>
</template>
<style scoped>
.studio-home { container:workspace / inline-size; max-width:2500px; margin:auto }
h1 { font-size:clamp(24px,3vw,34px); margin:4px 0 6px; letter-spacing:-.03em }
p { color:#606a7c; line-height:1.65; margin:0 }
.tools { display:grid; grid-template-columns:repeat(var(--columns, 1), minmax(0,1fr)); gap:20px; margin-top:24px }
.tool { color:inherit; text-decoration:none; background:#fff; border:1px solid #dfe3ec; border-radius:14px; overflow:hidden; transition:border-color .18s,box-shadow .18s }
.tool:hover,.tool:focus-visible { border-color:#8278ee; box-shadow:0 4px 15px #29305413 }
.comparison { position:relative; container-type:inline-size; aspect-ratio:2.3; overflow:hidden }
.comparison img { width:100%; height:100%; object-fit:cover; display:block }
.legend { position:absolute; inset:auto 0 0; display:grid; grid-template-columns:1fr 1fr; padding-bottom:7px }
.legend span { justify-self:start; margin-left:8px; padding:3px 7px; border-radius:4px; background:rgb(27 30 35 / 80%); color:#fff; font-size:11px; line-height:1.3 }
.copy-sample { position:absolute; left:55%; right:3%; top:12%; bottom:22%; display:flex; flex-direction:column; justify-content:center; color:#4b3024; gap:5px }
.copy-sample::before { content:''; width:17%; height:2px; margin-bottom:3px; background:#b65431 }
.copy-sample strong { font-family:Georgia,'Songti SC','SimSun',serif; font-size:clamp(14px,5cqw,25px); line-height:1.3 }
.copy-sample span { font-size:clamp(10px,3.1cqw,16px); line-height:1.55 }
.caption { padding:18px 20px 20px }
.title { display:flex; align-items:center; gap:9px }
h2 { margin:0; font-size:17px }
.arrow { margin-left:auto; color:#766bd9 }
.caption p { font-size:13px; margin-top:8px }
/* Six tools fill every row at each supported column count. */
@container workspace (min-width:620px) { .tools { --columns:2 } }
@container workspace (min-width:1000px) { .tools { --columns:3 } }
@container workspace (min-width:2020px) { .tools { --columns:6 } }
</style>
