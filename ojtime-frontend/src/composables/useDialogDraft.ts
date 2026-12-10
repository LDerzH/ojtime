import { watch, isRef, type Ref, type UnwrapNestedRefs } from 'vue'
import { ElMessage } from 'element-plus'

const DRAFT_PREFIX = 'ojtime:draft:'

interface UseDialogDraftOptions<T extends object> {
  /** 弹窗可见性 ref */
  visible: Ref<boolean>
  /** 表单数据（reactive 对象） */
  form: UnwrapNestedRefs<T>
  /** 草稿唯一标识（如 'problem-create' / 'problem-edit-123'） */
  key: Ref<string> | string
  /** 防抖毫秒数，默认 500ms */
  debounceMs?: number
  /**
   * 恢复回调：在恢复草稿前调用，返回 true 才执行恢复。
   * 用于判断当前表单是否为空/是否允许覆盖。
   */
  shouldRestore?: (draft: T) => boolean
  /** 是否显示恢复提示，默认 true */
  showRestoreTip?: boolean
  /**
   * 草稿恢复后回调，可用于修正数据类型（如把日期字符串转回 Date 对象）。
   * 仅在实际恢复了草稿时调用。
   */
  onRestored?: (draft: T) => void
  /**
   * 自定义序列化，默认 JSON.stringify。
   * 可用于处理 Date / Map 等特殊类型。
   */
  serialize?: (data: T) => string
  /**
   * 自定义反序列化，默认 JSON.parse。
   * 可用于处理 Date / Map 等特殊类型。
   */
  deserialize?: (raw: string) => T
}

interface UseDialogDraftReturn {
  /** 手动清除草稿 */
  clearDraft: () => void
  /** 手动保存草稿（立即，不走防抖） */
  saveDraft: () => void
  /** 是否存在草稿 */
  hasDraft: () => boolean
}

/**
 * 弹窗编辑内容本机草稿自动保存。
 *
 * 行为：
 * - 表单内容变化时防抖写入 localStorage
 * - 弹窗打开时若存在草稿，自动恢复并轻提示
 * - 提交成功 / 主动取消时调用 clearDraft() 清除
 * - 刷新/关闭页面不丢失
 *
 * 用法：
 * ```ts
 * const { clearDraft } = useDialogDraft({
 *   visible: dialogVisible,
 *   form: form,
 *   key: () => `problem-${dialogMode.value}-${editingId.value ?? 'new'}`,
 * })
 * // 提交成功后：clearDraft()
 * // 取消时：clearDraft()
 * ```
 */
export function useDialogDraft<T extends object>(
  options: UseDialogDraftOptions<T>,
): UseDialogDraftReturn {
  const { visible, form, key, debounceMs = 500, showRestoreTip = true } = options

  const getKey = (): string => {
    const k = isRef(key) ? key.value : key
    return DRAFT_PREFIX + k
  }

  let saveTimer: ReturnType<typeof setTimeout> | null = null
  let isRestoring = false
  /** 显式清除草稿后置位，避免关闭弹窗时的刷写把草稿又写回 */
  let suppressSave = false

  function saveDraft(): void {
    try {
      const data = options.serialize ? options.serialize(form as T) : JSON.stringify(form)
      localStorage.setItem(getKey(), data)
    } catch {
      // localStorage 不可用（隐私模式等）静默失败
    }
  }

  function debouncedSave(): void {
    if (isRestoring || suppressSave) return
    if (saveTimer) clearTimeout(saveTimer)
    saveTimer = setTimeout(() => {
      saveDraft()
    }, debounceMs)
  }

  function clearDraft(): void {
    suppressSave = true
    if (saveTimer) {
      clearTimeout(saveTimer)
      saveTimer = null
    }
    try {
      localStorage.removeItem(getKey())
    } catch {
      // ignore
    }
    // 下一帧解除抑制，让后续真正的输入可以继续保存
    requestAnimationFrame(() => {
      suppressSave = false
    })
  }

  function hasDraft(): boolean {
    try {
      return localStorage.getItem(getKey()) !== null
    } catch {
      return false
    }
  }

  function restoreDraft(): boolean {
    try {
      const raw = localStorage.getItem(getKey())
      if (!raw) return false
      const draft = options.deserialize ? options.deserialize(raw) : (JSON.parse(raw) as T)
      if (options.shouldRestore && !options.shouldRestore(draft)) {
        return false
      }
      isRestoring = true
      // 浅拷贝到 reactive form
      Object.assign(form, draft)
      isRestoring = false
      options.onRestored?.(draft)
      if (showRestoreTip) {
        ElMessage.info('已恢复上次未提交的草稿')
      }
      return true
    } catch {
      return false
    }
  }

  // 监听表单变化，防抖保存
  watch(
    () => form,
    () => {
      if (!visible.value || suppressSave) return
      debouncedSave()
    },
    { deep: true },
  )

  // 弹窗打开时尝试恢复草稿
  watch(visible, (val) => {
    if (val) {
      // 下一帧恢复，确保表单已初始化（避免与重置逻辑竞争）
      requestAnimationFrame(() => {
        restoreDraft()
      })
    } else {
      // 关闭时刷一下未决的保存（但用户已显式清除时不再回写）
      if (saveTimer) {
        clearTimeout(saveTimer)
        saveTimer = null
      }
      if (!suppressSave) saveDraft()
    }
  })

  return { clearDraft, saveDraft, hasDraft }
}
