import { createApp } from 'vue'
import { createPinia } from 'pinia'
// Element Plus 按需引入已由 unplugin-vue-components / unplugin-auto-import 处理
// 这里只引入 locale 和需要修改全局默认 props 的组件
import { ElDialog, ElDrawer } from 'element-plus'
// 函数式调用的组件（ElMessageBox / ElMessage / ElNotification）样式不会被 unplugin 自动注入，需手动引入
import 'element-plus/theme-chalk/el-message-box.css'
import 'element-plus/theme-chalk/el-message.css'
import 'element-plus/theme-chalk/el-notification.css'
import 'element-plus/theme-chalk/el-overlay.css'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import App from './App.vue'
import router from './router'
import { useThemeStore } from './stores/theme'
import { useSettingsStore } from './stores/settings'
import './style.css'
// 自托管等宽编程字体（185）：@font-face 指向站内 /fonts/*.woff2，全局生效
import './assets/fonts.css'
// 代码块语法高亮（hljs token）亮/暗双主题配色，全局生效
import './assets/hljs-theme.css'
// 围栏代码块「按需显示行号」样式（发布渲染 + 编辑器预览共用），全局生效
import './assets/code-line-numbers.css'
// 提供给 el-config-provider 使用的全局中文 locale
export { zhCn }

const app = createApp(App)

const pinia = createPinia()
app.use(pinia)

// 尽早应用主题 class（store state 初始化即读取 localStorage 并设置 html.dark）
useThemeStore(pinia)
// 尽早拉取系统设置（站点名 / Dashboard 文案），失败静默降级
useSettingsStore(pinia).load()
app.use(router)

// 全局禁用「点击遮罩关闭」弹窗/抽屉（防误触导致编辑内容丢失）
// Esc 键、关闭按钮、取消按钮仍可正常关闭
// 个别弹窗如需开启，可单独设置 :close-on-click-modal="true" 覆盖
;(ElDialog.props as any).closeOnClickModal.default = false
;(ElDrawer.props as any).closeOnClickModal.default = false

app.mount('#app')
