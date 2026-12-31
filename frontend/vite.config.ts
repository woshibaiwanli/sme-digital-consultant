import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 后端地址可覆盖：VITE_PROXY_TARGET=http://localhost:18080 npm run dev
const proxyTarget = process.env.VITE_PROXY_TARGET || 'http://localhost:8080'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: proxyTarget, changeOrigin: true }
    }
  },
  build: {
    chunkSizeWarningLimit: 1500
  }
})
