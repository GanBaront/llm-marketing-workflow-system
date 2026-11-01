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
  ],
})

export default router
