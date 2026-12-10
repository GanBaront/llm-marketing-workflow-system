<script setup lang="ts">
import ProjectArchive from "../workflows/ProjectArchive.vue"
// 组件职责：素材管理页，以卡片网格展示营销图片素材，支持上传图片（可预先选择关联商品/活动）、按名称与状态筛选、分页浏览。
// 主要交互：上传后刷新列表、编辑素材名称/关联/标签弹窗、启用停用切换、二次确认后永久删除素材。
import { isAxiosError } from 'axios'
import { onMounted,ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { materialsApi,type Asset } from '../../shared/api/materials'
import { catalogApi,type Product } from '../../shared/api/catalog'
import { campaignApi,type Campaign } from '../../shared/api/campaigns'
const rows=ref<Asset[]>([]), total=ref(0), loading=ref(false), keyword=ref(''), status=ref('ALL'), page=ref(1)
const products=ref<Product[]>([]), campaigns=ref<Campaign[]>([]), productId=ref(''), campaignId=ref('')
const editing=ref<Asset|null>(null)
async function load(){loading.value=true;try{const r=await materialsApi.list({keyword:keyword.value,status:status.value,page:page.value,pageSize:20});rows.value=r.items;total.value=r.total}catch{ElMessage.error('素材加载失败，请检查服务和数据库')}finally{loading.value=false}}
async function upload(e:Event){const file=(e.target as HTMLInputElement).files?.[0];if(!file)return;try{await materialsApi.upload(file,file.name,productId.value||undefined,campaignId.value||undefined);ElMessage.success('上传成功');await load()}catch{ElMessage.error('上传失败：仅支持 10 MB 内 JPG、PNG、WebP、GIF 图片')}finally{(e.target as HTMLInputElement).value=''}}
async function toggle(row:Asset){try{await materialsApi.update({...row,status:row.status==='ACTIVE'?'INACTIVE':'ACTIVE'});ElMessage.success('素材状态已更新');await load()}catch{ElMessage.error('更新失败')}}
async function remove(row: Asset) {
  try {
    await ElMessageBox.confirm(`确定永久删除“${row.name}”及其图片文件吗？历史任务中的这张图片也将无法查看，删除后不可恢复。`, '删除素材', {
      type: 'warning', confirmButtonText: '永久删除', cancelButtonText: '取消',
    })
  } catch { return }

  try {
    await materialsApi.delete(row.assetId)
    ElMessage.success('素材已删除')
  } catch (error) {
    if (!isAxiosError(error)) {
      ElMessage.error('删除失败，请稍后重试。')
      return
    }
    if (error.response?.status !== 404) {
      ElMessage.error(error.response?.data?.message || '删除失败，请检查网络后重试。')
      return
    }
    ElMessage.info('该素材已不存在，正在刷新列表。')
  }
  if (rows.value.length === 1 && page.value > 1) page.value--
  await load()
}
function edit(row:Asset){editing.value={...row}}
async function saveEdit(){if(!editing.value)return;try{await materialsApi.update(editing.value);editing.value=null;ElMessage.success('素材信息已保存');await load()}catch{ElMessage.error('保存失败，请检查商品或活动关联')}}
onMounted(async()=>{await load();try{const [p,c]=await Promise.all([catalogApi.listProducts({status:'ACTIVE',pageSize:100}),campaignApi.list({status:'ACTIVE',pageSize:100})]);products.value=p.items;campaigns.value=c.items}catch{}})
const projectFiltered=ref(false)
</script>
<template><main class="materials"><header><div><h1>素材管理</h1><p>集中管理营销图片，并关联商品或活动。</p></div><div class="upload-area"><el-select v-model="productId" clearable placeholder="关联商品"><el-option v-for="p in products" :key="p.id" :label="p.name" :value="p.id"/></el-select><el-select v-model="campaignId" clearable placeholder="关联活动"><el-option v-for="c in campaigns" :key="c.id" :label="c.name" :value="c.id"/></el-select><label class="upload"><input type="file" accept="image/jpeg,image/png,image/webp,image/gif" @change="upload">上传图片</label></div></header>
<ProjectArchive mode="materials" @filter="projectFiltered=$event"/>
<el-card v-if="!projectFiltered" shadow="never"><div class="filters"><el-input v-model="keyword" placeholder="搜索素材名称" clearable @keyup.enter="page=1;load()"/><el-select v-model="status" @change="page=1;load()"><el-option label="使用中" value="ACTIVE"/><el-option label="已停用" value="INACTIVE"/><el-option label="全部" value="ALL"/></el-select><el-button @click="page=1;load()">搜索</el-button></div>
<el-skeleton v-if="loading" :rows="4" animated/><el-empty v-else-if="!rows.length" description="暂无素材"/><div v-else class="grid"><article v-for="row in rows" :key="row.assetId" class="asset"><img :src="row.fileUrl" :alt="row.name"><div class="asset-info"><strong>{{row.name}}</strong><small>{{(row.fileSize/1024).toFixed(1)}} KB · {{row.createdAt}}</small><small>商品：{{products.find(p=>p.id===row.productId)?.name||'未关联'}} · 活动：{{campaigns.find(c=>c.id===row.campaignId)?.name||'未关联'}}</small><div><el-tag :type="row.status==='ACTIVE'?'success':'info'">{{row.status==='ACTIVE'?'使用中':'已停用'}}</el-tag><el-button link type="primary" @click="edit(row)">编辑</el-button><el-button link @click="toggle(row)">{{row.status==='ACTIVE'?'停用':'启用'}}</el-button><el-button link type="danger" @click="remove(row)">删除</el-button></div></div></article></div>
<el-pagination v-if="total>20" v-model:current-page="page" :page-size="20" :total="total" layout="prev,pager,next" @current-change="load"/></el-card>
<el-dialog v-model="editing" title="编辑素材" width="520px"><el-form v-if="editing" label-position="top"><el-form-item label="名称"><el-input v-model="editing.name" maxlength="200"/></el-form-item><el-form-item label="关联商品"><el-select v-model="editing.productId" clearable placeholder="未关联"><el-option v-for="p in products" :key="p.id" :label="p.name" :value="p.id"/></el-select></el-form-item><el-form-item label="关联活动"><el-select v-model="editing.campaignId" clearable placeholder="未关联"><el-option v-for="c in campaigns" :key="c.id" :label="c.name" :value="c.id"/></el-select></el-form-item><el-form-item label="标签（JSON 数组）"><el-input v-model="editing.tags" placeholder='例如 ["夏日","主图"]'/></el-form-item></el-form><template #footer><el-button @click="editing=null">取消</el-button><el-button type="primary" @click="saveEdit">保存</el-button></template></el-dialog></main></template>
<style scoped>.materials{max-width:1400px;margin:auto}header,.upload-area{display:flex;justify-content:space-between;align-items:center;gap:10px}header{margin-bottom:22px}header p{color:#8490a6}.upload-area .el-select{width:170px}.upload{background:#6558f5;color:white;border-radius:8px;padding:10px 18px;cursor:pointer}.upload input{display:none}.filters{display:flex;gap:12px;margin-bottom:20px}.filters .el-input{max-width:320px}.filters .el-select{width:140px}.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(230px,1fr));gap:18px}.asset{border:1px solid #e8eaf0;border-radius:10px;overflow:hidden}.asset img{width:100%;height:170px;object-fit:cover;background:#f5f6fa}.asset-info{padding:12px}.asset-info strong,.asset-info small{display:block}.asset-info small{color:#8992a4;margin:6px 0 10px}.asset-info>div{display:flex;align-items:center;gap:4px}.el-pagination{justify-content:flex-end;margin-top:20px}@media(max-width:700px){header,.upload-area{align-items:flex-start;flex-direction:column}}</style>
