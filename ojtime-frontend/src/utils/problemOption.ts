import type { ProblemListItemVO } from '@/types/api'

export type ProblemOption = Pick<ProblemListItemVO, 'pid' | 'title' | 'dataIssue'>

export function problemOptionLabel(problem: ProblemOption) {
  const title = problem.title ? problem.pid + ' · ' + problem.title : problem.pid
  return problem.dataIssue ? title + '（' + problem.dataIssue + '）' : title
}
