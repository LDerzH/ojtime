import { ElInput, ElMessageBox } from 'element-plus'
import { h, ref } from 'vue'
import ReasonPresets from '@/components/admin/ReasonPresets.vue'
import type { ReasonPreset } from '@/constants/moderationReasons'

export async function moderationPrompt(
  title: string,
  description: string,
  presets: readonly ReasonPreset[],
  options: { confirm?: string; optional?: boolean; maxLength?: number } = {},
): Promise<string> {
  const reason = ref('')
  const error = ref('')
  const setReason = (text: string) => {
    reason.value = text
    error.value = ''
  }

  await ElMessageBox({
    title,
    message: () => h('div', [
      h('p', description),
      h(ReasonPresets, { presets, onSelect: setReason }),
      h(ElInput, {
        modelValue: reason.value,
        'onUpdate:modelValue': setReason,
        type: 'textarea',
        rows: 3,
        maxlength: options.maxLength,
        showWordLimit: Boolean(options.maxLength),
        ariaLabel: '处理理由',
      }),
      error.value ? h('div', { role: 'alert', style: 'color: var(--el-color-danger)' }, error.value) : null,
    ]),
    showCancelButton: true,
    confirmButtonText: options.confirm ?? '确认',
    cancelButtonText: '取消',
    beforeClose(action, _, done) {
      if (action === 'confirm' && !options.optional && !reason.value.trim()) {
        error.value = '请填写处理理由'
        return
      }
      done()
    },
  })
  return reason.value.trim()
}
