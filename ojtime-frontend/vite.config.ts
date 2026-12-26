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
      resolvers: [ElementPlusResolver({ importStyle: false })],
      imports: ['vue', 'vue-router', 'pinia'],
      dts: 'src/auto-imports.d.ts',
    }),
    // Element Plus 按需引入：自动注册组件（ElButton、ElTable 等）
    Components({
      resolvers: [ElementPlusResolver({ importStyle: false })],
      // Both rename dialogs use explicit imports. Only auto-register the public one.
      globs: ['src/components/**/*.vue', '!src/components/admin/UserRenameDialog.vue'],
      dts: 'src/components.d.ts',
    }),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  build: {
    modulePreload: { polyfill: false },
    rolldownOptions: {
      output: {
        strictExecutionOrder: true,
        codeSplitting: {
          // Shared preload helpers must remain independent of lazy editor dependencies.
          includeDependenciesRecursively: false,
          groups: [
            { name: 'vendor-vue', priority: 30, test: /(?:vite[\\/]preload-helper|plugin-vue:export-helper|node_modules[\\/](?:vue|@vue|vue-router|pinia)[\\/])/ },
            { name: 'element-data', priority: 20, test: /element-plus[\\/](?:es[\\/]components[\\/]|theme-chalk[\\/]el-)(?:table|pagination|tree|date-picker|time-picker|calendar|cascader|upload|transfer|color-picker|slider|steps|descriptions|timeline|tabs|progress|skeleton|statistic|result|empty)(?:[\\/.-]|$)/ },
            { name: 'element-plus', priority: 10, includeDependenciesRecursively: true, test: /node_modules[\\/](?:element-plus|@element-plus)[\\/]/ },
            { name: 'axios', test: /node_modules[\\/]axios[\\/]/ },
            { name: 'markdown-editor', test: /node_modules[\\/]md-editor-v3[\\/]/ },
            { name: 'markdown-renderer', test: /node_modules[\\/](?:marked|marked-katex-extension|katex|dompurify|highlight\.js)[\\/]/ },
            { name: 'codemirror', test: /node_modules[\\/](?:@codemirror|@lezer)[\\/]/ },
            { name: 'xlsx', test: /node_modules[\\/]xlsx[\\/]/ },
            { name: 'docx-preview', test: /node_modules[\\/]docx-preview[\\/]/ },
            { name: 'pptx-preview', test: /node_modules[\\/]pptx-preview[\\/]/ },
            // The shell and dashboard always use these small modules together.
            { name: 'site-api', test: /src[\\/]api[\\/](?:auth|setting|coin|clazz|attendance|message|ai|announcement|forceNotice|problem|record|contest|training|banner|ranking|rating|badge|pm|discussion|checkin|tool)\.ts$/ },
            { name: 'site-ui', test: /src[\\/]components[\\/](?:RLink|UserName|BadgeIcon|UserAvatar|UserRenameDialog)\.vue/ },
            { name: 'site-shared', test: /src[\\/](?:composables[\\/](?:usePmUnread|usePmNotifier|useContestBanner|liveUpdates)|utils[\\/](?:format|ratingTier)|stores[\\/](?:aiWidget|badges))\.ts$/ },
            { name: 'plan', test: /src[\\/](?:views[\\/](?:admin[\\/])?plan[\\/]|api[\\/](?:plan|adminPlan)\.ts$)/ },
          ],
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
