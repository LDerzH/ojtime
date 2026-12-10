<script setup lang="ts">
import { computed } from 'vue'
import { MdEditor, config } from 'md-editor-v3'
import type { ToolbarNames } from 'md-editor-v3'
import katex from 'katex'
// md-editor-v3 样式与其预览渲染所需的 KaTeX 样式（MarkdownView 已引入，打包去重）
import 'md-editor-v3/lib/style.css'
import 'katex/dist/katex.min.css'
import { useThemeStore } from '@/stores/theme'
import { uploadFile } from '@/api/file'
// 本地 highlight.js 实例（按需语言），供预览区代码块高亮，不走 CDN
import hljs, { highlightCode } from '@/utils/highlight'
// 围栏代码块「按需行号」：与发布渲染（MarkdownView）共用同一套解析/拆行工具
import {
  buildLineNumberedHtml,
  countCodeLines,
  lineNumberStyle,
  parseFenceInfo,
  type LineNumberOption,
} from '@/utils/codeLineNumbers'

/**
 * 富 Markdown 编辑器（封装 md-editor-v3 的 MdEditor）。
 *
 * - v-model 双向绑定 markdown 文本
 * - 跟随站点主题：theme = dark | light（来自 stores/theme）
 * - 默认工具栏：标题 / 引用 / 加粗 / 斜体 / 列表 / 任务 / 代码 / 链接 / 图片 / 表格 / 撤销 / 预览…
 * - 公式：本地 KaTeX 实例（不依赖 CDN）
 * - 代码高亮：本地 highlight.js 实例（不依赖 CDN，language 按需注册）
 * - 关闭需要 CDN 的可选扩展（mermaid / echarts / prettier / 图片上传裁剪），
 *   与站点 MarkdownView（marked + katex + highlight.js，无 CDN）保持一致，且避免国内访问 unpkg 失败。
 * - 图片上传（135）：粘贴 / 拖拽 / 点工具栏图片按钮 → 逐张传到 /api/files → 回填 `![](url)`；
 *   仍不开启依赖 CDN 的「图片上传裁剪」扩展（只做上传，不做裁剪）。
 *
 * 体积说明：md-editor-v3 只在本组件内引入；调用方一律用
 * `defineAsyncComponent(() => import('@/components/MarkdownEditor.vue'))` 懒加载，
 * 因此不会进入主包。
 *
 * 用法：<MarkdownEditor v-model="form.content" placeholder="..." :rows="14" />
 */
const model = defineModel<string>({ default: '' })
const props = withDefaults(
  defineProps<{
    placeholder?: string
    /** 兼容旧调用：估算编辑区高度（行数） */
    rows?: number
    /** 是否只读预览 */
    readOnly?: boolean
    /** 字数上限（按原始字符数计，含 Markdown 符号 / 代码块 / 空白）；设置后显示计数器 */
    maxlength?: number
  }>(),
  {
    placeholder: '',
    rows: 14,
    readOnly: false,
    maxlength: undefined,
  },
)

/** 字数统计（与后端口径一致：原始字符数） */
const charCount = computed(() => model.value.length)
/** 是否超出字数上限 */
const overLimit = computed(() => props.maxlength != null && charCount.value > props.maxlength)
defineExpose({ overLimit, charCount })

const themeStore = useThemeStore()
const theme = computed(() => (themeStore.isDark ? 'dark' : 'light'))

/** 由 rows 估算高度：约 26px/行 + 工具栏/页脚空间，最小 320px */
const editorHeight = computed(() => `${Math.max(320, props.rows * 26 + 60)}px`)

// 提供本地 KaTeX / highlight.js 实例，避免 md-editor-v3 从 unpkg 加载
// （传入 instance 后 md-editor-v3 不会再注入 hljs 的 CDN script/css，
//  代码块配色由 assets/hljs-theme.css 的 .hljs-* token 样式提供）
config({
  editorExtensions: {
    katex: { instance: katex },
    highlight: { instance: hljs },
  },
  /**
   * 预览区围栏代码块「按需行号」（与发布后 MarkdownView 表现一致）。
   *
   * 语法：```cpp ln / ```cpp showLineNumbers / ```cpp ln=10（大小写不敏感）。
   * 实现要点：
   * - 用 core 规则先把行号参数从 token.info 里摘掉，并把解析结果存进 token.meta：
   *   否则 md-editor-v3 的代码块插件会把 `ln=10` 当成语言附加参数显示在代码块头部。
   * - 覆盖 fence 渲染规则：不带行号参数时**原样委托**给 markdown-it 默认 fence
   *   （这样 md-editor-v3 自己的高亮、复制按钮、折叠等功能完全不受影响）；
   *   带参数时用 @/utils/highlight 的同一实例自行高亮，再拼成共享的行结构。
   */
  markdownItConfig: (md) => {
    md.core.ruler.push('oj-code-line-numbers', (state) => {
      for (const token of state.tokens) {
        if (token.type !== 'fence') continue
        const info = parseFenceInfo(token.info)
        if (info.lang || info.attrs || info.line.show) {
          // 去掉行号参数后再交给 md-editor-v3（其余参数保留）
          token.info = [info.lang, info.attrs].filter(Boolean).join(' ')
        }
        if (info.line.show) {
          token.meta = { ...(token.meta ?? {}), ojLineNumbers: info.line }
        }
      }
      return true
    })

    // 捕获 markdown-it 默认 fence（此时还未被 md-editor-v3 的插件包一层，渲染时
    // options.highlight 会被插件设为其自己的实现 → 语法高亮仍走插件链路）
    const defaultFence = md.renderer.rules.fence
    md.renderer.rules.fence = (tokens, idx, options, env, self) => {
      const token = tokens[idx]
      const lineOpt = token?.meta?.ojLineNumbers as LineNumberOption | undefined
      if (!token || !lineOpt?.show) {
        if (!defaultFence) return ''
        return defaultFence(tokens, idx, options, env, self)
      }

      const code = (token.content ?? '').replace(/\n$/, '')
      const info = parseFenceInfo(token.info)
      const { html, language } = highlightCode(code, info.lang)
      const lineCount = countCodeLines(token.content ?? '')
      const cls = `${language ? `hljs language-${language}` : 'hljs'} md-code-ln`
      return (
        `<pre><code class="${cls}" style="${lineNumberStyle(lineOpt.start, lineCount)}">` +
        buildLineNumberedHtml(html, lineCount, (token.content ?? '').endsWith('\n')) +
        `</code></pre>\n`
      )
    }
  },
})

/**
 * 图片上传（135）：把编辑器里「点按钮 / 粘贴 / 拖拽」进来的图片逐张传到 /api/files，
 * 上传完成后回填 `![](url)`（md-editor-v3 原生支持，无需额外处理粘贴与拖拽）。
 *
 * 失败（类型不符 / 超限 / 超配额 / 太频繁 / 未实名等）由 axios 拦截器弹具体原因，
 * 此处仅需不发回调（编辑器不会插入裂图）。
 */
async function onUploadImg(files: File[], callback: (urls: string[]) => void) {
  try {
    const urls: string[] = []
    for (const f of files) {
      const vo = await uploadFile(f, 'common')
      urls.push(vo.url)
    }
    callback(urls)
  } catch {
    // 具体错误提示已由 @/api/request 的响应拦截器给出
  }
}

/** 不显示与当前场景无关的工具栏项 */
const excludeToolbars: ToolbarNames[] = ['github', 'catalog', 'save']
</script>

<template>
  <div class="oj-md-editor">
    <MdEditor
      v-model="model"
      :theme="theme"
      language="zh-CN"
      :placeholder="placeholder"
      :read-only="readOnly"
      :toolbars-exclude="excludeToolbars"
      :style="{ minHeight: editorHeight }"
      :no-prettier="true"
      :no-mermaid="true"
      :no-echarts="true"
      :show-code-row-number="false"
      :on-upload-img="onUploadImg"
      :tab-width="4"
    />
    <div v-if="maxlength != null" class="oj-md-count" :class="{ 'is-over': overLimit }">
      已输入 {{ charCount }} / {{ maxlength }} 字<span v-if="overLimit">（已超出，请删减后再提交）</span>
    </div>
  </div>
</template>

<style scoped>
.oj-md-editor {
  width: 100%;
  /* 与渲染区统一 tab 宽度（默认浏览器为 8，易导致编辑/渲染不一致）*/
  tab-size: 4;
  -moz-tab-size: 4;
}

/* 编辑器源码/预览区 TAB 宽度统一为 4，避免与渲染区不一致 */
.oj-md-editor :deep(.md-editor-content),
.oj-md-editor :deep(.cm-content),
.oj-md-editor :deep(pre),
.oj-md-editor :deep(.md-editor-input-wrapper) {
  tab-size: 4;
  -moz-tab-size: 4;
}

.oj-md-count {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oj-text-muted);
  text-align: right;
}

.oj-md-count.is-over {
  color: #f56c6c;
  font-weight: 600;
}

/* 将 md-editor-v3 的 CSS 变量对齐站点 --oj-* 纸张风 / 亮暗双主题 */
.oj-md-editor :deep(.md-editor) {
  min-height: 320px;
  --md-color: var(--oj-text);
  --md-hover-color: var(--oj-text-muted);
  --md-bk-color: var(--oj-card-bg);
  --md-bk-color-outstand: var(--oj-bg);
  --md-bk-hover-color: var(--el-fill-color-light);
  --md-border-color: var(--oj-border);
  --md-border-hover-color: var(--oj-border-strong);
  --md-border-active-color: var(--oj-accent);
  --md-scrollbar-bg-color: var(--oj-bg);
  --md-scrollbar-thumb-color: var(--oj-border-strong);
  --md-modal-mask: rgba(0, 0, 0, 0.45);
  border: 1px solid var(--oj-border);
  border-radius: 3px;
  font-family: var(--oj-font-sans);
}

.oj-md-editor :deep(.md-editor-toolbar-wrapper) {
  background-color: var(--oj-card-bg);
  border-bottom: 1px solid var(--oj-border);
}

/* 窄屏工具栏换行：md-editor-v3 默认 nowrap，右侧图标会被推到容器外不可点（阶段167）。
 * 允许工具栏与左右两组图标换行，窄屏下所有图标都可见可点。 */
.oj-md-editor :deep(.md-editor-toolbar) {
  flex-wrap: wrap;
  justify-content: flex-start;
  width: 100%;
  box-sizing: border-box;
}
.oj-md-editor :deep(.md-editor-toolbar-left),
.oj-md-editor :deep(.md-editor-toolbar-right) {
  flex-wrap: wrap;
  flex: 1 1 auto;
}

.oj-md-editor :deep(.md-editor-preview-wrapper) {
  font-family: var(--oj-font-sans);
  font-size: 14px;
  line-height: 1.7;
}

/* 编辑区等宽字体，贴合判题/代码场景 */
.oj-md-editor :deep(.cm-editor),
.oj-md-editor :deep(.md-editor-input-wrapper textarea) {
  font-family: var(--oj-font-mono);
  font-size: 13.5px;
}

/* 关闭编程连字：编辑器/预览区里 `!=` / `>=` / `->` 保持原样，不被合成为 ≠ / ≥ / → */
.oj-md-editor :deep(.cm-editor),
.oj-md-editor :deep(.cm-content),
.oj-md-editor :deep(.cm-scroller),
.oj-md-editor :deep(textarea),
.oj-md-editor :deep(pre),
.oj-md-editor :deep(code) {
  font-variant-ligatures: none;
  font-feature-settings: 'calt' 0, 'liga' 0, 'clig' 0, 'dlig' 0;
}

/* 光标可见性：CodeMirror 6 默认光标为 1.2px 竖线且紧贴字符右缘，
   在中文全角字（如「例」）后会被字形覆盖、看起来与字重合。
   加宽到 2px 并右移 1px，使其与字符间留出可见间隙（颜色沿用默认，不改主题）。 */
.oj-md-editor :deep(.cm-cursor),
.oj-md-editor :deep(.cm-cursor-primary),
.oj-md-editor :deep(.cm-cursor-secondary) {
  border-left-width: 2px;
  margin-left: 1px;
}
</style>
