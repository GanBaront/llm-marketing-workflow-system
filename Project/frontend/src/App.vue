<template>
  <router-view v-if="$route.meta.public" />
  <AppLayout v-else-if="$route.matched.length" />
</template>

<script setup lang="ts">
// 组件职责：应用根组件，公开路由（登录/注册/协议）直接渲染 router-view，其余路由包在 AppLayout 主框架内。
import AppLayout from './shared/layouts/AppLayout.vue'
</script>
