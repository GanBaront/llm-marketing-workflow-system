<script setup lang="ts">
import { can, isPersonal } from '../../shared/workspace'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { FolderOpen, Plus, Trash2 } from 'lucide-vue-next'
import { projects, message, type Summary } from './projects'
const rows=ref<Summary[]>([]), name=ref(''), dialog=ref(false), busy=ref(false), error=ref('')
const router=useRouter()
const deleting=ref('')
async function remove(project:Summary){
  if(deleting.value)return
  deleting.value=project.id
  try {
    await ElMessageBox.confirm(
      '删除后无法恢复项目画布和项目归档。已入库的图片及任务中心的生成记录会保留。',
      '删除「'+project.name+'」？',
      {type:'warning', confirmButtonText:'删除项目', cancelButtonText:'取消', autofocus:false}
    )
    await projects.remove(project.id)
    rows.value=rows.value.filter(row=>row.id!==project.id)
    ElMessage.success('项目已删除')
  } catch(e) {
    if(e!=='cancel' && e!=='close')ElMessage.error(message(e))
  } finally { deleting.value='' }
}
async function load(){try{rows.value=await projects.list();error.value=''}catch(e){error.value=message(e)}}
async function create(){
  if(!name.value.trim()||busy.value)return
  busy.value=true
  try {const p=await projects.create(name.value.trim());await router.push('/workflows/'+p.id)}
  catch(e){ElMessage.error(message(e))}finally{busy.value=false}
}
onMounted(load)
</script>
<template><section><header><h1>{{ isPersonal ? '我的项目' : '创作项目' }}</h1><router-link v-if="can('campaign.read')" to="/campaigns">营销活动</router-link></header>
<el-alert v-if="error" :title="error" type="error" :closable="false"/><div class="projects">
<button v-if="can('workflow.write')" class="create" @click="dialog=true"><Plus/>新建项目</button>
<article v-for="p in rows" :key="p.id" class="project-card">
  <router-link :to="'/workflows/'+p.id"><FolderOpen/><strong>{{p.name}}</strong><small>{{p.updatedAt.slice(0,16)}}{{ !p.editable || !can('workflow.write') ? ' · 只读' : '' }}</small></router-link>
  <button v-if="can('workflow.write') && p.editable" class="remove" :aria-label="'删除项目「'+p.name+'」'" title="删除项目" :disabled="!!deleting" @click="remove(p)"><Trash2 :size="16"/></button>
</article>
</div><el-empty v-if="!error && !rows.length && !can('workflow.write')" description="暂无可查看的创作项目" /><el-dialog v-model="dialog" title="新建创作项目" width="min(420px,92vw)"><el-input v-model="name" placeholder="项目名称" maxlength="120" @keyup.enter="create"/><template #footer><el-button type="primary" :loading="busy" :disabled="!name.trim()" @click="create">创建项目</el-button></template></el-dialog></section></template>
<style scoped>
.project-card{position:relative;min-width:0}.project-card a{height:100%;box-sizing:border-box;padding-right:44px}.remove{position:absolute;top:10px;right:10px;display:grid;place-items:center;width:32px;height:32px;border:0;border-radius:6px;color:#777181;background:transparent;cursor:pointer}.remove:hover,.remove:focus-visible{color:#b3313e;background:#fff1f2}
header{display:flex;align-items:center;justify-content:space-between}header a,small{color:#737887;font-size:13px}.projects{display:grid;grid-template-columns:repeat(auto-fill,minmax(210px,1fr));gap:18px;margin-top:20px}.projects a,.create{border:1px solid #dcdde8;border-radius:14px;background:white;min-height:145px;padding:24px;display:flex;flex-direction:column;justify-content:center;align-items:flex-start;gap:12px;text-decoration:none;color:#27233a;overflow-wrap:anywhere}.create{border:1px dashed #9991c7;align-items:center;color:#60519a;cursor:pointer}
</style>
