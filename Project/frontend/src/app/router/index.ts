// 文件职责：应用路由配置，定义全部页面路由与全局登录守卫。
// 路由和侧栏使用同一组空间权限。后端独立校验每个请求。
import { createRouter, createWebHistory } from 'vue-router'
import { studioTools, toolPath } from '../../features/studio/tools'
import { loadWorkspace } from '../../shared/api/http'
import { clearWorkspace, landingPage, mayVisit } from '../../shared/workspace'
import { isAxiosError } from 'axios'
import { ElMessage } from 'element-plus'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/workspace' },
    { path: '/organizations', component: () => import('../../features/organizations/OrganizationPage.vue'), meta: { title: '我的组织' } },
    { path: '/settings', component: () => import('../../features/settings/SettingsPage.vue'), meta: { title: '系统设置', section: '工作空间' } },
    { path: '/workspace', component: () => import('../../features/studio/WorkspaceHome.vue'), meta: { title: '创作工作空间' } },
    { path: '/login', component: () => import('../../features/auth/AuthPage.vue'), meta: { public: true, authMode: 'login' } },
    { path: '/register', component: () => import('../../features/auth/AuthPage.vue'), meta: { public: true, authMode: 'register' } },
    { path: '/forgot-password', component: () => import('../../features/auth/AuthPage.vue'), meta: { public: true, authMode: 'forgot' } },
    { path: '/legal/terms', component: () => import('../../features/auth/LegalDocument.vue'), meta: { public: true } },
    { path: '/legal/privacy', component: () => import('../../features/auth/LegalDocument.vue'), meta: { public: true } },
    { path: '/dashboard', name: 'dashboard', component: () => import('../../features/dashboard/Dashboard.vue'), meta: { title: '数据概览', section: '工作空间' } },
    {
      path: '/generation/copy',
      alias: '/generation',
      name: 'generation',
      component: () => import('../../features/generation/GenerationWorkbench.vue'),
      meta: { title: '宣传文案', section: 'AI 内容生成' },
    },
    { path: '/workflows', component: () => import('../../features/workflows/ProjectList.vue'), meta: { title: '创作工作流', section: '工作空间' } },
    { path: '/workflows/:id', component: () => import('../../features/workflows/ProjectBoard.vue'), meta: { title: '项目画布', section: '工作空间' } },
    ...studioTools.filter(tool => tool.key !== 'copy').map(tool => ({
      path: toolPath(tool), component: tool.key === 'cutout'
        ? () => import('../../features/studio/CutoutWorkbench.vue')
        : tool.key === 'details' ? () => import('../../features/studio/ProductImageWorkbench.vue')
        : tool.key === 'remix' ? () => import('../../features/studio/RemixWorkbench.vue')
          : () => import('../../features/studio/PhotoEditWorkbench.vue'),
      props: tool.key === 'cutout' || tool.key === 'details' || tool.key === 'remix' ? false
        : { kind: tool.key },
      meta: { title: tool.title, section: 'AI 内容生成' },
    })),
    {
      path: '/products',
      name: 'products',
      component: () => import('../../features/products/ProductManagement.vue'),
      meta: { title: '商品管理', section: '内容管理' },
    },
    {
      path: '/brands',
      name: 'brands',
      component: () => import('../../features/brands/BrandManagement.vue'),
      meta: { title: '品牌管理', section: '内容管理' },
    },
    {
      path: '/tasks',
      name: 'tasks',
      component: () => import('../../features/tasks/TaskCenter.vue'),
      meta: { title: '任务中心', section: '工作空间' },
    },
    {
      path: '/campaigns',
      name: 'campaigns',
      component: () => import('../../features/campaigns/CampaignManagement.vue'),
      meta: { title: '营销活动', section: '工作空间' },
    },
    {
      path: '/reviews',
      name: 'reviews',
      component: () => import('../../features/reviews/ReviewManagement.vue'),
      meta: { title: '审核与发布', section: '内容管理' },
    },
    { path: '/knowledge', name: 'knowledge', component: () => import('../../features/knowledge/KnowledgeManagement.vue'), meta: { title: '类别知识库', section: '内容管理' } },
    { path: '/materials', name: 'materials', component: () => import('../../features/materials/MaterialManagement.vue'), meta: { title: '素材管理', section: '内容管理' } },
  ],
})

router.beforeEach(async (to, from) => {
  if (to.meta.public) return true
  try {
    if (!await loadWorkspace()) return false
  } catch (error) {
    if (isAxiosError(error) && error.response?.status === 401) clearWorkspace()
    else {
      ElMessage.error('无法读取工作空间，请检查服务后重试')
      if (from.matched.length) return false
    }
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.matched.length && mayVisit(to.path)) return true
  if (to.path !== '/workspace') ElMessage.warning('当前空间没有这个页面的访问权限')
  return { path: landingPage(), replace: true }
})

export default router
