import { ElMessageBox } from 'element-plus'
import { marked } from 'marked'

export const solutionTemplate = [
  '## 解题思路',
  '',
  '说明你如何想到这个方法。',
  '',
  '## 关键步骤',
  '',
  '说明算法如何执行，以及为什么正确。',
  '',
  '## 复杂度',
  '',
  '时间复杂度：',
  '空间复杂度：',
  '',
  '## 代码',
  '',
  '```cpp',
  '',
  '```',
].join('\n')

export function solutionFormatWarnings(content: string): string[] {
  const tokens = marked.lexer(content)
  const unfenced = tokens.filter((token) => token.type !== 'code').map((token) => token.raw).join('\n')
  const codeLine = /(?:^\s*#\s*include\b|\busing\s+namespace\b|\bint\s+main\s*\(|\b(?:printf|scanf)\s*\(|\b(?:cin|cout)\s*[<>]{2}|\b(?:def|function)\s+\w+\s*\(|[;{}]\s*$)/m
  const warnings: string[] = []
  if (codeLine.test(unfenced) || tokens.some((token) => token.type === 'code' && token.codeBlockStyle === 'indented')) {
    warnings.push('正文里可能有未用代码围栏包裹的代码。请用三反引号包住代码，保留换行和缩进。')
  }
  const prose = tokens.some((token) => token.type === 'paragraph' && !codeLine.test(token.raw)
    && /[\p{L}]{2,}/u.test(token.raw) && !/^\s*(?:\/\/|\/\*)/.test(token.raw))
  if (!prose && (codeLine.test(unfenced) || tokens.some((token) => token.type === 'code'))) {
    warnings.push('题解可能缺少解题思路。请补充算法想法、关键步骤和复杂度。')
  }
  return warnings
}

export async function confirmSolutionFormat(content: string): Promise<boolean> {
  const warnings = solutionFormatWarnings(content)
  if (!warnings.length) return true
  try {
    await ElMessageBox.confirm(warnings.join(' '), '提交前检查', {
      type: 'warning',
      confirmButtonText: '仍然提交',
      cancelButtonText: '返回修改',
    })
    return true
  } catch {
    return false
  }
}
