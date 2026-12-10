import { listProblems } from './problem'
import request from './request'
import type { ProblemListItemVO, ProblemReferenceVO } from '@/types/api'

/**
 * 题目 360 档案页专用薄封装（信息架构重构二期 A 批）。
 *
 * 只复用现成只读 GET 接口，不新增任何写操作。
 * 其余数据块（题面详情 / 测试数据 / 附件 / checker / 题解 / 提交 / 讨论）
 * 直接复用 problem.ts / solution.ts / record.ts / discussion.ts 里的既有封装。
 */

/**
 * 兜底解析：题目数字主键 → 题目列表项（含展示编号 pid）。
 *
 * 正常路径下，题目管理跳转时会通过路由 query 带上 pid（见 ProblemManage.goProblem360），
 * 档案页直接拿 query.pid 调一次题面详情即可，不需要翻列表。
 *
 * 仅当 query 缺失（旧书签 / 手动输入只有数字 id 的 URL）时才走本兜底：
 * 复用分页列表逐页查找，硬上限 3 页（每页 100 条），仍找不到就放弃，
 * 由页面提示「请从题目管理的档案按钮进入」。禁止无上限翻页。
 *
 * @returns 匹配的列表项；找不到（或无权限）返回 null
 */
export async function resolveProblemListItemFallback(
  id: number,
  maxPages = 3,
): Promise<ProblemListItemVO | null> {
  for (let page = 1; page <= maxPages; page++) {
    const res = await listProblems({ page, size: 100 })
    const items = res.items ?? []
    const hit = items.find((p) => p.id === id)
    if (hit) return hit
    if (page * res.size >= res.total) break
  }
  return null
}

/**
 * 题目反向引用（B 批新增，只读，problem.create 权限）。
 * GET /api/admin/problems/{id}/references：比赛 / 题单 / 训练节点三类引用，
 * 后端任一类查不到都返回空列表；无权限 / 失败由调用方整块隐藏。
 */
export function getProblemReferences(id: number) {
  return request.get<unknown, ProblemReferenceVO>(`/admin/problems/${id}/references`)
}
