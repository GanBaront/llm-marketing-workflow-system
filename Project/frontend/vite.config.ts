// 文件职责：Vite 构建配置，含 Vue 插件、Worker 格式、分包策略、开发代理（/api → 127.0.0.1:8080）。
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => ({
  plugins: [vue()],
  worker: { format: 'es' },
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) return
          if (id.includes('/lucide-vue-next/')) return 'lucide-icons'
          if (/\/(vue|@vue|vue-router|pinia)\//.test(id)) return 'vue-vendor'
        },
      },
    },
  },
  server: {
    proxy: {
      '/api': { target: `http://127.0.0.1:${loadEnv(mode, ".", "API_PROXY_").API_PROXY_PORT || "8080"}`, changeOrigin: true },
    },
  },
}))
