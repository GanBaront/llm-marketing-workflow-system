<script setup lang="ts">
import { ArrowUpRight } from 'lucide-vue-next'
import { studioTools, toolPath } from './tools'
</script>
<template>
  <section class="studio-home">
    <h1>创作工作空间</h1>
    <p>选择这次要制作的内容</p>
    <div class="tools">
      <router-link v-for="tool in studioTools" :key="tool.key" :to="toolPath(tool)" class="tool">
        <img :src="'/studio/' + tool.key + '.webp'" alt="" width="760" height="380">
        <div class="caption">
          <div class="title"><component :is="tool.icon" :size="19"/><h2>{{ tool.title }}</h2><ArrowUpRight class="arrow" :size="18"/></div>
          <p>{{ tool.description }}</p>
        </div>
      </router-link>
    </div>
  </section>
</template>
<style scoped>
.studio-home { max-width:1280px; margin:auto }
h1 { font-size:clamp(24px,3vw,34px); margin:4px 0 6px; letter-spacing:-.03em }
p { color:#606a7c; line-height:1.65; margin:0 }
.tools { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(100%,270px),1fr)); gap:20px; margin-top:24px }
.tool { color:inherit; text-decoration:none; background:#fff; border:1px solid #dfe3ec; border-radius:14px; overflow:hidden; transition:border-color .18s,box-shadow .18s }
.tool:hover,.tool:focus-visible { border-color:#8278ee; box-shadow:0 4px 15px #29305413 }
.tool img { width:100%; height:auto; aspect-ratio:2.3; object-fit:cover; display:block }
.caption { padding:18px 20px 20px }
.title { display:flex; align-items:center; gap:9px }
h2 { margin:0; font-size:17px }
.arrow { margin-left:auto; color:#766bd9 }
.caption p { font-size:13px; margin-top:8px }
@media(min-width:1080px) {
  .tools { grid-template-columns:repeat(6,minmax(0,1fr)) }
  .tool { grid-column:span 2 }
  .tool:nth-child(-n+2) { grid-column:span 3 }
  .tool img { height:155px }
  .tool:nth-child(-n+2) img { height:195px }
}
</style>
