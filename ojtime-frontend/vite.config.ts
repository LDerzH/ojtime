import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vue(),
    // Element Plus 按需引入：自动 import API（ElMessage、ElMessageBox 等）
    AutoImport({
      resolvers: [ElementPlusResolver()],
      imports: ['vue', 'vue-router', 'pinia'],
      dts: 'src/auto-imports.d.ts',
    }),
    // Element Plus 按需引入：自动注册组件（ElButton、ElTable 等）
    Components({
      resolvers: [ElementPlusResolver()],
      dts: 'src/components.d.ts',
    }),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  build: {
    // 首屏优化：把「只有做题/查看记录才用」的重型依赖从 modulepreload 里剔除，
    // 避免一进首页就强制下载 codemirror 等大包（首屏传输量 -600KB+）。
    // 这些包仍会按需懒加载，只是不再预加载。
    modulePreload: {
      polyfill: false,
      resolveDependencies: (_filename, deps) =>
        deps.filter(
          (dep) =>
            !/codemirror|lezer|pptx-preview|markdown-editor|xlsx|docx-preview|highlight/i.test(
              dep,
            ),
        ),
    },
    rollupOptions: {
      output: {
        // 手动分包：大依赖独立拆包，减少主包体积 + 利用浏览器长缓存
        manualChunks(id) {
          if (id.includes('node_modules')) {
            if (id.includes('element-plus') || id.includes('@element-plus')) return 'element-plus'
            if (id.includes('vue') && !id.includes('vue-router') && !id.includes('pinia')) {
              // vue 自身及 @vue/* 运行时
              if (id.includes('/vue/') || id.includes('@vue/')) return 'vendor-vue'
            }
            if (id.includes('vue-router') || id.includes('pinia')) return 'vendor-vue'
            if (id.includes('md-editor-v3') || id.includes('marked') || id.includes('katex')) return 'markdown-editor'
            if (id.includes('highlight.js')) return 'highlight'
            if (id.includes('@codemirror') || id.includes('@lezer')) return 'codemirror'
            if (id.includes('xlsx')) return 'xlsx'
            if (id.includes('docx-preview')) return 'docx-preview'
            if (id.includes('pptx-preview')) return 'pptx-preview'
            if (id.includes('axios')) return 'axios'
            if (id.includes('dompurify')) return 'dompurify'
          }
          // 个性化学习规划（B6）：学生端 + 教练端业务代码独立 plan chunk，与 admin 主 chunk 隔离。
          // 注意 constants/plan.ts 被顶栏等主包模块引用，不做强制归并，交由 rollup 共享处理，避免主包反向依赖 plan chunk。
          if (
            id.includes('/src/views/plan/') ||
            id.includes('/src/views/admin/plan/') ||
            id.includes('/src/api/plan.ts') ||
            id.includes('/src/api/adminPlan.ts')
          ) {
            return 'plan'
          }
        },
      },
    },
  },
  server: {
    host: '0.0.0.0',
    port: 5173,
    proxy: {
      // 后端仅监听 127.0.0.1:8080 且未配置 CORS，因此 dev 环境必须走代理转发
      // 前端所有请求以 /api 开头，由 vite 转发到后端，避免跨域
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
})
