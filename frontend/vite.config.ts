import { fileURLToPath, URL } from 'node:url'

import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vue(),
    vueDevTools(),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    proxy: {
      // 前端 /api 请求代理到后端 8080
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
      // 上传图片的静态地址：浏览器 <el-image src="/files/xxx"> 直连的是 5173，
      // 不代理的话 vite 会把它当前端路由返回 index.html，图片永远是裂的
      '/files': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
})
