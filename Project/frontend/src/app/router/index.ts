// 文件职责：应用路由配置，定义全部页面路由与全局登录守卫。
// 主要内容：导出默认 router 实例，包含工作空间、AI 工具、商品/品牌/素材等内容管理路由；beforeEach 通过 /v1/auth/me 校验登录态。
import { createRouter, createWebHistory } from 'vue-router'
import { studioTools, toolPath } from '../../features/studio/tools'
import { http } from '../../shared/api/http'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/workspace' },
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
      meta: { title: '审核管理', section: '内容管理' },
    },
    { path: '/knowledge', name: 'knowledge', component: () => import('../../features/knowledge/KnowledgeManagement.vue'), meta: { title: '类别知识库', section: '内容管理' } },
    { path: '/materials', name: 'materials', component: () => import('../../features/materials/MaterialManagement.vue'), meta: { title: '素材管理', section: '内容管理' } },
  ],
})

router.beforeEach(async (to) => {
  if (to.meta.public) return true
  try { await http.get('/v1/auth/me'); return true }
  catch { return { path: '/login', query: { redirect: to.fullPath } } }
})

export default router
