import { createRouter, createWebHistory } from 'vue-router'
import { studioTools, toolPath } from '../../features/studio/tools'
import { http } from '../../shared/api/http'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/workspace' },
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
      meta: { title: '营销文案', section: 'AI 内容生成' },
    },
    ...studioTools.filter(tool => tool.key !== 'copy').map(tool => ({
      path: toolPath(tool), component: tool.key === 'cutout'
        ? () => import('../../features/studio/CutoutWorkbench.vue')
        : tool.key === 'details' ? () => import('../../features/studio/ProductImageWorkbench.vue')
        : tool.key === 'watermark' || tool.key === 'retouch'
          ? () => import('../../features/studio/PhotoEditWorkbench.vue')
          : () => import('../../features/studio/ImageWorkbench.vue'),
      props: tool.key === 'cutout' || tool.key === 'details' ? false
        : tool.key === 'watermark' || tool.key === 'retouch' ? { kind: tool.key }
        : { tool },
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
