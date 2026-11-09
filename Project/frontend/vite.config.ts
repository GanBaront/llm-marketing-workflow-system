import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) return
          if (id.includes('/element-plus/')) return
          if (id.includes('/@element-plus/')) return
          if (id.includes('/lucide-vue-next/')) return 'lucide-icons'
          if (/\/(vue|@vue|vue-router|pinia)\//.test(id)) return 'vue-vendor'
        },
      },
    },
  },
  server: {
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },
})
