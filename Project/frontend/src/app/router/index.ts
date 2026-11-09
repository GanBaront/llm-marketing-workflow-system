import { createRouter, createWebHistory } from 'vue-router'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/generation' },
    {
      path: '/generation',
      name: 'generation',
      component: () => import('../../features/generation/GenerationWorkbench.vue'),
      meta: { title: 'AI 内容生成', section: 'AI 内容生成' },
    },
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
  ],
})

export default router
