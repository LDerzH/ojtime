<script setup lang="ts">
/**
 * CodeMirror 6 代码编辑器（Vue3 封装，可编辑 / 只读两用）。
 *
 * 设计要点：
 * - **按需引入**：只装 CM6 核心（state / view / commands / language / autocomplete）
 *   与评测机实际支持的语言包（cpp / java / python，与后端 Languages 一致），
 *   Pascal 走 `legacy-modes` 的 StreamLanguage（CM6 无官方 Pascal 包）。
 *   不引入 `codemirror` 整体包、不带 lint / search / 自动补全弹窗，控制体积。
 * - **主题联动**：编辑器本体配色全部走 CSS 变量（`--oj-*` / `--oj-hl-*` /
 *   `--el-*`），因此明暗切换靠站点 `html.dark` 里的变量覆盖自动完成，配色零 JS；
 *   同时监听 `stores/theme` 的 `isDark`，用 Compartment 重配 `dark` 标记，
 *   保证 CM 内置部件（光标、选区、面板）也走对分支。
 * - **CM 语义与 highlight.js 一致**：token 颜色复用 `assets/hljs-theme.css` 里
 *   那套 `--oj-hl-*` 变量（atom-one 系），与题面 Markdown 代码块观感统一。
 * - **形态适配**：`height` 支持 '100%'（撑满父容器，配合父级 flex:1）、具体长度
 *   （如 '420px'）与 'auto'（按内容自增，配合 maxHeight 限高滚动）；`rows` 可按
 *   行数估算高度。
 *
 * 用法：
 * ```vue
 * <CodeEditor v-model="code" language="cpp" placeholder="在此粘贴你的代码…" />
 * <CodeEditor :model-value="record.code" :language="record.language" readonly />
 * ```
 */
import { computed, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import type { CSSProperties } from 'vue'
import { Compartment, EditorState, RangeSet, StateEffect, StateField } from '@codemirror/state'
import type { Extension } from '@codemirror/state'
import {
  EditorView,
  Decoration,
  GutterMarker,
  gutter,
  dropCursor,
  highlightActiveLine,
  highlightActiveLineGutter,
  highlightSpecialChars,
  keymap,
  lineNumbers,
  placeholder as cmPlaceholder,
} from '@codemirror/view'
import { defaultKeymap, history, historyKeymap, indentWithTab } from '@codemirror/commands'
import {
  HighlightStyle,
  StreamLanguage,
  bracketMatching,
  indentOnInput,
  indentUnit,
  syntaxHighlighting,
} from '@codemirror/language'
import { closeBrackets, closeBracketsKeymap } from '@codemirror/autocomplete'
import { tags as t } from '@lezer/highlight'
import { cpp } from '@codemirror/lang-cpp'
import { java } from '@codemirror/lang-java'
import { python } from '@codemirror/lang-python'
import { pascal } from '@codemirror/legacy-modes/mode/pascal'
import { useThemeStore } from '@/stores/theme'

const model = defineModel<string>({ default: '' })

const props = withDefaults(
  defineProps<{
    /** 语言标识（cpp / c / java / python / pascal…），未知语言退化为纯文本 */
    language?: string
    /** 只读模式：不可编辑、不可聚焦（无当前行高亮），但可选中复制（提交结果页展示代码用） */
    readonly?: boolean
    /** 空内容时的占位提示 */
    placeholder?: string
    /** 高度：'100%'（撑满父容器）/ '420px' / 'auto'（按内容自增，配 maxHeight）；留空则按 rows 估算，再退回 '100%' */
    height?: string
    /** 仅 height='auto' 时生效：超过该高度后内部滚动，如 '60vh' '520px' */
    maxHeight?: string
    /** 按行数估算高度（height 未显式给定时生效） */
    rows?: number
    /** 无障碍标签（透传到 contenteditable 容器） */
    ariaLabel?: string
    /** 字号 px（184，来自用户偏好；10~32，默认 13） */
    fontSize?: number
    /** 等宽字体 font-family 栈（184）；''=跟随默认 CSS 变量 --oj-font-mono */
    fontFamily?: string
    /** 编辑器主题（184）：site=跟随站点明暗 / light=强制亮 / dark=强制暗 */
    themeOverride?: 'site' | 'light' | 'dark'
    debugGutter?: boolean
    debugLine?: number | null
  }>(),
  {
    language: '',
    readonly: false,
    placeholder: '',
    height: '',
    maxHeight: '',
    rows: 0,
    ariaLabel: '',
    fontSize: 13,
    fontFamily: '',
    themeOverride: 'site',
  },
)

const host = shallowRef<HTMLDivElement | null>(null)
const emit = defineEmits<{ breakpoints: [lines: number[]] }>()
const view = shallowRef<EditorView | null>(null)
const themeStore = useThemeStore()

/** 语言 / 主题 / 只读 / 占位各自的动态配置槽（运行时热切换，不重建编辑器） */
const languageSlot = new Compartment()
const themeSlot = new Compartment()
const readonlySlot = new Compartment()
const placeholderSlot = new Compartment()
const breakpointSlot = new Compartment()
const debugLineSlot = new Compartment()

const toggleBreakpoint = StateEffect.define<number>()
const breakpointMarker = new class extends GutterMarker {
  override toDOM() {
    const marker = document.createElement('span')
    marker.textContent = '●'
    marker.className = 'oj-breakpoint-marker'
    return marker
  }
}()
const breakpointState = StateField.define<RangeSet<GutterMarker>>({
  create: () => RangeSet.empty,
  update(markers, transaction) {
    if (transaction.docChanged) {
      const lines = new Set<number>()
      const mapped = markers.map(transaction.changes)
      mapped.between(0, transaction.newDoc.length, (position) => {
        lines.add(transaction.newDoc.lineAt(position).from)
      })
      markers = RangeSet.of([...lines].map((position) => breakpointMarker.range(position)))
    }
    for (const effect of transaction.effects) {
      if (!effect.is(toggleBreakpoint)) continue
      const position = effect.value
      let exists = false
      markers.between(position, position, () => { exists = true })
      markers = markers.update({
        filter: (from) => from !== position,
        add: exists ? [] : [breakpointMarker.range(position)],
      })
    }
    return markers
  },
})
const breakpointGutter = [
  breakpointState,
  gutter({
    class: 'oj-debug-gutter',
    renderEmptyElements: true,
    initialSpacer: () => breakpointMarker,
    markers: (editor) => editor.state.field(breakpointState),
    domEventHandlers: {
      mousedown(editor, line, event) {
        if (!(event instanceof MouseEvent) || event.button !== 0) return false
        editor.dispatch({ effects: toggleBreakpoint.of(line.from) })
        return true
      },
    },
  }),
]

function debugLineExtension(line: number | null | undefined): Extension {
  if (!line) return []
  return EditorView.decorations.compute(['doc'], (state) =>
    line <= state.doc.lines
      ? Decoration.set([Decoration.line({ class: 'oj-debug-current-line' }).range(state.doc.line(line).from)])
      : Decoration.none,
  )
}

/** 缩进：4 空格（Tab 键也插入 4 空格） */
const INDENT_UNIT = '    '
const TAB_SIZE = 4

/** 字号：限定在 10~32（与 stores/idePref 的 FONT_SIZE_MIN/MAX 一致），非法回退 13 */
const resolvedFontSize = computed<number>(() => {
  const n = Math.round(Number(props.fontSize))
  if (!Number.isFinite(n)) return 13
  return Math.min(32, Math.max(10, n))
})

/** 实际等宽字体栈：props 为空时用默认 CSS 变量 */
const resolvedFontFamily = computed<string>(() => props.fontFamily?.trim() || 'var(--oj-font-mono)')

/** 生效的明暗：themeOverride 优先，site 时跟随站点 store */
const effectiveDark = computed<boolean>(() => {
  if (props.themeOverride === 'dark') return true
  if (props.themeOverride === 'light') return false
  return themeStore.isDark
})

/** 解析后高度：'' → rows 估算 → 100% */
const resolvedHeight = computed(() => {
  if (props.height) return props.height
  if (props.rows && props.rows > 0) return `${props.rows * 21 + 18}px`
  return '100%'
})

/** 内容自适应高度模式 */
const autoHeight = computed(() => resolvedHeight.value === 'auto')

const rootStyle = computed<CSSProperties>(() => {
  if (autoHeight.value) {
    return { height: 'auto', '--oj-cm-max-height': props.maxHeight || 'none' } as CSSProperties
  }
  return { height: resolvedHeight.value }
})

/**
 * 语言扩展：按标识挑语言包。
 * - c / cpp：统一用 cpp（lezer-cpp 覆盖 C 语法）
 * - 无官方包的（如 pascal）走 legacy-modes 的 StreamLanguage
 * - 其它 / 空 → 无语言（纯文本，仅行号 + 缩进）
 */
function languageExtension(lang: string | undefined): Extension {
  switch ((lang ?? '').trim().toLowerCase()) {
    case 'c':
    case 'cpp':
    case 'c++':
    case 'cxx':
    case 'cc':
      return cpp()
    case 'java':
      return java()
    case 'python':
    case 'python3':
    case 'py':
      return python()
    case 'pascal':
    case 'pas':
    case 'delphi':
      return StreamLanguage.define(pascal)
    default:
      return []
  }
}

/** 只读扩展：仅禁止编辑（保留可选/可复制）；非只读时才开「当前行高亮」 */
function readonlyExtension(ro: boolean): Extension {
  return ro
    ? [EditorState.readOnly.of(true)]
    : [highlightActiveLine(), highlightActiveLineGutter()]
}

/** 编辑器外观主题：只写颜色变量，明暗由站点 CSS 变量决定；字号/字体来自用户偏好（184） */
function editorTheme(dark: boolean): Extension {
  return EditorView.theme(
    {
      '&': {
        color: 'var(--oj-text)',
        backgroundColor: 'var(--oj-card-bg)',
        fontSize: `${resolvedFontSize.value}px`,
        border: '1px solid var(--oj-border)',
        borderRadius: '4px',
        overflow: 'hidden',
      },
      '&.cm-focused': { outline: 'none', borderColor: 'var(--oj-accent)' },
      '.cm-scroller': { fontFamily: resolvedFontFamily.value, lineHeight: '1.65' },
      /* 关闭编程连字：JetBrains Mono / Fira Code 等会把 `!=` 合成为 `≠`、`>=` → `≥`；
         代码编辑需原样显示 ASCII 符号，故禁用连字替代特性。 */
      '.cm-scroller, .cm-content': {
        fontVariantLigatures: 'none',
        fontFeatureSettings: '"calt" 0, "liga" 0, "clig" 0, "dlig" 0',
      },
      '.cm-content': { padding: '8px 0', caretColor: 'var(--oj-accent)' },
      '.cm-gutters': {
        backgroundColor: 'var(--oj-bg)',
        color: 'var(--oj-text-muted)',
        borderRight: '1px solid var(--oj-border)',
      },
      '.cm-lineNumbers .cm-gutterElement': { padding: '0 10px 0 8px' },
      '.cm-activeLine': { backgroundColor: 'var(--el-fill-color-light)' },
      '.cm-activeLineGutter': {
        backgroundColor: 'var(--el-fill-color-light)',
        color: 'var(--oj-text)',
      },
      '.cm-cursor, .cm-dropCursor': {
        borderLeftColor: 'var(--oj-accent)',
        borderLeftWidth: '2px',
      },
      '.cm-selectionBackground': { backgroundColor: 'var(--oj-cm-selection, rgba(64,120,242,0.35))' },
      '&.cm-focused .cm-selectionBackground': {
        backgroundColor: 'var(--oj-cm-selection, rgba(64,120,242,0.35))',
      },
      '.cm-content ::selection': { backgroundColor: 'var(--oj-cm-selection, rgba(64,120,242,0.35))' },
      '.cm-content ::-moz-selection': { backgroundColor: 'var(--oj-cm-selection, rgba(64,120,242,0.35))' },
      '.cm-matchingBracket, .cm-nonmatchingBracket': {
        backgroundColor: 'var(--el-color-primary-light-8)',
        outline: '1px solid var(--oj-border-strong)',
      },
      '.cm-placeholder': { color: 'var(--oj-text-muted)' },
    },
    { dark },
  )
}

/** 语法高亮配色：复用 hljs 主题变量，与题面代码块同一套色板 */
const ojHighlight = HighlightStyle.define([
  { tag: t.comment, color: 'var(--oj-hl-comment)', fontStyle: 'italic' },
  {
    tag: [
      t.keyword,
      t.controlKeyword,
      t.moduleKeyword,
      t.definitionKeyword,
      t.operatorKeyword,
      t.modifier,
      t.self,
    ],
    color: 'var(--oj-hl-keyword)',
  },
  { tag: [t.bool, t.number, t.null, t.atom, t.literal], color: 'var(--oj-hl-literal)' },
  { tag: [t.string, t.special(t.string), t.character, t.regexp], color: 'var(--oj-hl-string)' },
  {
    tag: [t.function(t.variableName), t.function(t.propertyName), t.labelName],
    color: 'var(--oj-hl-title)',
  },
  { tag: [t.className, t.typeName, t.namespace, t.tagName], color: 'var(--oj-hl-builtin)' },
  { tag: [t.macroName, t.meta, t.processingInstruction], color: 'var(--oj-hl-attr)' },
  {
    tag: [t.propertyName, t.attributeName, t.definition(t.variableName), t.definition(t.propertyName)],
    color: 'var(--oj-hl-attr)',
  },
  { tag: [t.variableName, t.name], color: 'var(--oj-hl-fg)' },
  { tag: [t.operator, t.punctuation, t.separator, t.bracket], color: 'var(--oj-hl-fg)' },
  { tag: t.invalid, color: 'var(--oj-danger)' },
])

/** 主题扩展包（外观 + 高亮），明暗取 effectiveDark（184 支持编辑器单独指定亮/暗） */
function themeExtension(): Extension {
  return [editorTheme(effectiveDark.value), syntaxHighlighting(ojHighlight)]
}

/** contenteditable 上的固定属性（关闭拼写检查 / 自动补全，与原 textarea 行为一致） */
function contentAttributeExtension(): Extension {
  const attrs: Record<string, string> = {
    spellcheck: 'false',
    autocapitalize: 'off',
    autocomplete: 'off',
    autocorrect: 'off',
  }
  if (props.ariaLabel) attrs['aria-label'] = props.ariaLabel
  return EditorView.contentAttributes.of(attrs)
}

/** 组装全部扩展 */
function buildExtensions(): Extension[] {
  return [
    breakpointSlot.of(props.debugGutter ? breakpointGutter : []),
    debugLineSlot.of(debugLineExtension(props.debugLine)),
    lineNumbers(),
    highlightSpecialChars(),
    history(),
    dropCursor(),
    EditorState.allowMultipleSelections.of(true),
    EditorState.tabSize.of(TAB_SIZE),
    indentUnit.of(INDENT_UNIT),
    indentOnInput(),
    bracketMatching(),
    closeBrackets(),
    contentAttributeExtension(),
    keymap.of([...closeBracketsKeymap, ...defaultKeymap, ...historyKeymap, indentWithTab]),
    languageSlot.of(languageExtension(props.language)),
    themeSlot.of(themeExtension()),
    readonlySlot.of(readonlyExtension(props.readonly)),
    placeholderSlot.of(props.placeholder ? cmPlaceholder(props.placeholder) : []),
    EditorView.updateListener.of((update) => {
      if (update.docChanged) {
        model.value = update.state.doc.toString()
      }
      const markers = update.state.field(breakpointState, false)
      if (markers !== update.startState.field(breakpointState, false) || (markers && update.docChanged)) {
        const lines: number[] = []
        markers?.between(0, update.state.doc.length, (position) => {
          lines.push(update.state.doc.lineAt(position).number)
        })
        emit('breakpoints', lines)
      }
    }),
  ]
}

onMounted(() => {
  view.value = new EditorView({
    state: EditorState.create({ doc: model.value, extensions: buildExtensions() }),
    parent: host.value as HTMLDivElement,
  })
})

onBeforeUnmount(() => {
  view.value?.destroy()
  view.value = null
})

/** 外部 v-model 变更 → 同步进编辑器（内容一致时不动，避免打断输入/撤销栈） */
watch(model, (val) => {
  const v = view.value
  if (!v) return
  const next = val ?? ''
  if (next !== v.state.doc.toString()) {
    v.dispatch({ changes: { from: 0, to: v.state.doc.length, insert: next } })
  }
})

watch(() => props.debugGutter, (enabled) => {
  view.value?.dispatch({ effects: breakpointSlot.reconfigure(enabled ? breakpointGutter : []) })
})

watch(() => props.debugLine, (line) => {
  const editor = view.value
  if (!editor) return
  editor.dispatch({ effects: [
    debugLineSlot.reconfigure(debugLineExtension(line)),
    ...(line && line <= editor.state.doc.lines
      ? [EditorView.scrollIntoView(editor.state.doc.line(line).from, { y: 'nearest' })] : []),
  ] })
})

/** 语言热切换 */
watch(
  () => props.language,
  (lang) => {
    view.value?.dispatch({ effects: languageSlot.reconfigure(languageExtension(lang)) })
  },
)

/** 只读热切换 */
watch(
  () => props.readonly,
  (ro) => {
    view.value?.dispatch({ effects: readonlySlot.reconfigure(readonlyExtension(ro)) })
  },
)

/** 主题 / 字号 / 字体联动（184）：任一变化即热重配外观，不重建编辑器 */
watch(
  [() => themeStore.isDark, effectiveDark, resolvedFontSize, resolvedFontFamily],
  () => {
    view.value?.dispatch({ effects: themeSlot.reconfigure(themeExtension()) })
  },
)

/** 占位文案热切换 */
watch(
  () => props.placeholder,
  (p) => {
    view.value?.dispatch({
      effects: placeholderSlot.reconfigure(p ? cmPlaceholder(p) : []),
    })
  },
)

/** 让编辑器获得焦点（父组件可通过 ref 调用） */
defineExpose({
  focus: () => view.value?.focus(),
})
</script>

<template>
  <div
    class="oj-code-editor"
    :class="{
      'is-auto-height': autoHeight,
      'is-readonly': readonly,
      'oj-theme-dark': themeOverride === 'dark',
      'oj-theme-light': themeOverride === 'light',
    }"
    :style="rootStyle"
  >
    <div ref="host" class="oj-code-editor-host" />
  </div>
</template>

<style scoped>
.oj-code-editor :deep(.oj-debug-gutter) {
  min-width: 16px;
  text-align: center;
  cursor: pointer;
}
.oj-code-editor :deep(.oj-breakpoint-marker) {
  color: var(--el-color-danger);
}
.oj-code-editor :deep(.oj-debug-current-line) {
  background-color: var(--el-color-warning-light-8);
  box-shadow: inset 3px 0 var(--el-color-warning);
}
.oj-code-editor {
  display: flex;
  flex-direction: column;
  min-width: 0;
  /* 作为 flex 子项时允许被压缩，避免撑破父容器 */
  min-height: 0;
}

.oj-code-editor-host {
  display: flex;
  flex: 1 1 auto;
  min-width: 0;
  min-height: 0;
}

/* 撑满容器（默认 100% 高） */
.oj-code-editor :deep(.cm-editor) {
  flex: 1 1 auto;
  height: 100%;
  min-width: 0;
  min-height: 0;
  /* 锁死高度：代码行数过多时由 .cm-scroller 内部滚动，不把外层撑高 */
  overflow: hidden;
}

/* auto 高度：编辑器随内容增长，超过 maxHeight 后内部滚动 */
.oj-code-editor.is-auto-height :deep(.cm-editor) {
  height: auto;
}

.oj-code-editor.is-auto-height :deep(.cm-scroller) {
  max-height: var(--oj-cm-max-height, none);
}

.oj-code-editor :deep(.cm-scroller) {
  overflow: auto;
}

/* 只读展示：选中即高亮，不再出现输入光标 */
.oj-code-editor.is-readonly :deep(.cm-cursor) {
  display: none;
}
</style>
