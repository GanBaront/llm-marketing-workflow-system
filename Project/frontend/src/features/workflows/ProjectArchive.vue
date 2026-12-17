<script setup lang="ts">
import { vLoading } from 'element-plus'
import { can } from '../../shared/workspace'
import { isAxiosError } from 'axios'
import { computed, onMounted, ref } from 'vue'
import { projects,message,type Project,type Summary } from './projects'
import { labels,type Result } from './model'
import { generationApi, type TaskStatus } from '../../shared/api/generation'
import { results } from './execute'
const props=defineProps<{mode:'tasks'|'materials'}>()
const emit=defineEmits<{filter:[boolean]; remove:[task:{taskId:string;status:TaskStatus}]}>()
const list=ref<Summary[]>([]), project=ref<Project>(), id=ref(''), error=ref(''), loading=ref(false)
const editableTasks = ref(new Set<string>())
async function load(){
  emit('filter',Boolean(id.value))
  const selected=id.value
  project.value=undefined;error.value=''
  if(!selected)return
  loading.value=true
  try{
    const p=await projects.get(selected)
    const editable = new Set<string>()
    await Promise.all([...p.board.nodes,...(p.board.archivedNodes??[])].map(async node => {
      const runs = await Promise.all(node.runs.map(async run => {
        try {
          const task = await generationApi.getTask(run.id)
          if (task.editable) editable.add(run.id)
          return {...run, status: task.status, results: results(task), error: task.error?.message}
        } catch (err) {
          if (isAxiosError(err) && err.response?.status === 404) return null
          throw err
        }
      }))
      node.runs = runs.filter(run => run !== null)
    }))
    if (selected === id.value) { editableTasks.value = editable; project.value = p }
  }catch(e){if(selected===id.value)error.value=message(e)}finally{if(selected===id.value)loading.value=false}
}
onMounted(async()=>{try{list.value=await projects.list()}catch(e){error.value=message(e)}})
defineExpose({load})
const rows=computed(()=>{
  const board=project.value?.board
  if(!board)return []
  return [...board.nodes,...(board.archivedNodes??[])].flatMap(n=>{
  const row=(item:Result,title:string,task?:{taskId:string;status:TaskStatus})=>({...item,title,task,node:n.id, archived:board.archivedNodes?.includes(n)})
  if(props.mode==='tasks')return n.runs.map((r,i)=>row({text:r.error||r.prompt},labels[n.kind]+' · 第 '+(i+1)+' 次 · '+r.status,{taskId:r.id,status:r.status as TaskStatus}))
  return [...n.inputs.map(r=>row(r,'原始素材')), ...n.runs.flatMap((r,i)=>r.saved===false ? [] : r.results.map(v=>row(v,labels[n.kind]+' · 第 '+(i+1)+' 次')))]
  })
})
</script>
<template><section class="archive"><label>项目归档 <el-select v-model="id" clearable filterable placeholder="选择创作项目" @change="load"><el-option v-for="p in list" :key="p.id" :value="p.id" :label="p.name"/></el-select></label><el-button v-if="id" link @click="load">刷新</el-button><p v-if="error">{{error}}</p>
<div v-if="id" v-loading="loading" class="items"><article v-for="(r,i) in rows" :key="i"><img v-if="r.url" :src="r.url" alt="项目素材"/><strong>{{r.title}}</strong><p v-if="r.text">{{r.text}}</p><small v-if="r.archived">来源节点已删除</small><router-link v-else :to="{path:'/workflows/'+id,query:{node:r.node}}">查看来源节点</router-link><el-button v-if="r.task && can('task.write') && editableTasks.has(r.task.taskId)" type="danger" link @click="emit('remove',r.task)">{{ ['QUEUED','PROCESSING'].includes(r.task.status) ? '取消并删除' : '删除' }}</el-button></article><small v-if="!loading&&!rows.length">项目中暂无记录</small></div></section></template>
<style scoped>.archive{padding:14px 16px;background:white;border:1px solid #e0e0e8;border-radius:10px;margin:12px 0}.archive .el-select{width:210px;margin-left:10px}.items{margin-top:12px;display:grid;grid-template-columns:repeat(auto-fill,minmax(210px,1fr));gap:12px}.items article{padding:12px;border:1px solid #dedee7;border-radius:8px;overflow-wrap:anywhere}.items img{width:100%;height:100px;object-fit:contain}.items p{white-space:pre-line;max-height:160px;overflow:auto}.items a{display:block;font-size:12px;margin-top:6px}</style>
