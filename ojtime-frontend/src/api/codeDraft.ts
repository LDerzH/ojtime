import request from './request'

/** 编程题代码草稿视图 */
export interface CodeDraftVO {
  code: string
  language: string
  updatedAt: string | null
}

/** 取本人某题某语言的代码草稿（无则空） */
export function getCodeDraft(problemId: number, language: string) {
  return request.get<unknown, CodeDraftVO>(`/code-drafts/${problemId}`, { params: { language } })
}

/** 保存本人某题某语言的代码草稿（空 code 视为清空） */
export function saveCodeDraft(problemId: number, language: string, code: string) {
  return request.put<unknown, CodeDraftVO>(`/code-drafts/${problemId}`, { language, code })
}
