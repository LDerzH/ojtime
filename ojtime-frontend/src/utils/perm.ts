/**
 * 权限点工具（前端）。
 *
 * 与后端 `auth/perm/RolePermissions` 保持一致的「全员可达」定义：
 * 学生默认包 = 发帖/回复、发布题解、发私信、AI 答疑这 4 个点。
 * 其余任何权限点都视为「管理类」——只要用户持有任意一个管理类权限点，
 * 就应显示「管理」入口（对应后端 `/api/admin/**` 的 URL 级闸门）。
 *
 * 说明：以前这里散落着写死的「管理权限点清单」（ADMIN_PERMS）与
 * `permission >= 10/100` 档位判断；改用本工具后，前端显隐规则与后端
 * 权限点判定一致，自定义角色也能正确显示入口。
 */

/**
 * 「学生基线」权限点（= 内置「学生」角色的默认权限集）。
 * 持有其中任意点不代表“管理”；超出这份清单的点才视为“管理类”。
 * 与后端内置学生角色保持同步（role id=1）。
 */
export const STUDENT_BASELINE_PERMS: readonly string[] = [
  'problem.view', 'announcement.view', 'discuss.view', 'solution.view',
  'ranking.view', 'contest.view', 'training.view', 'shop.view', 'settings.view',
  'share.view', 'problem.submit', 'record.view.self', 'me.profile', 'me.files',
  'coin.view', 'coin.exchange', 'checkin.use', 'realname.submit', 'password.change',
  'content.report', 'contest.participate.student', 'training.learn', 'clazz.self',
  'file.upload', 'discuss.post', 'solution.post', 'message.send', 'ai.use',
]

/** 权限点集合中是否存在「管理类（超出学生基线）」权限点。 */
export function hasAnyManagement(perms: readonly string[] | undefined | null): boolean {
  return (perms ?? []).some((p) => !STUDENT_BASELINE_PERMS.includes(p))
}

/**
 * 「自己的 / 任意」通用判定（与后端 `assertCanWrite` 一致）：
 * 持有 `anyKey`（如 `problem.edit.any`）→ 对任意对象均允许；
 * 否则需持有 `ownKey`（如 `problem.edit.own`）且对象 `ownerId` 与当前用户一致。
 *
 * 用于管理页行操作按钮的显隐，复刻后端「管理员任意 / 教师仅自己的」规则，
 * 避免无权限或非属主的用户看到按钮、点击后才被后端 403。
 */
export function ownedAllowed(
  perms: readonly string[] | undefined | null,
  ownerId: number | null | undefined,
  myId: number | undefined,
  ownKey: string,
  anyKey: string,
): boolean {
  const list = perms ?? []
  if (list.includes(anyKey)) return true
  return list.includes(ownKey) && ownerId != null && myId != null && ownerId === myId
}

/** 校区级写权限判定（多校区 R7）：「持有 campusKey 且目标与本人同校区」。 */
export function campusAllowed(
  perms: readonly string[] | undefined | null,
  myCampusId: number | null | undefined,
  targetCampusId: number | null | undefined,
  campusKey: string,
): boolean {
  const list = perms ?? []
  return (
    list.includes(campusKey) &&
    myCampusId != null &&
    targetCampusId != null &&
    myCampusId === targetCampusId
  )
}

/** 「任意 / 本校区 / 自己的」写判定所需权限点（contest / training / clazz 同形） */
export interface ScopedWriteKeys {
  own: string
  any: string
  /** 校级权限点（可跨校区）；不传则 any 仅在本校区生效 */
  school?: string
}

/**
 * 「任意 / 本校区 / 自己的」写判定（复刻后端 `assertCanWrite`，contest / training / clazz 同形）：
 * - `any` 且（持 `school` 或目标与本人同校区）→ 允许；
 * - 或 `own` 且本人是 owner → 允许。
 *
 * 多校区 R8：后端把「全校任意」收窄成「本校区任意」，`school` 才放行跨校区；
 * 前端若只判 `any` 就会在别的校区的行上显示按钮、点了 403。
 */
export function canWriteScoped(
  perms: readonly string[] | undefined | null,
  ownerId: number | null | undefined,
  myId: number | undefined,
  myCampusId: number | null | undefined,
  targetCampusId: number | null | undefined,
  keys: ScopedWriteKeys,
): boolean {
  const list = perms ?? []
  const cross = keys.school != null && list.includes(keys.school)
  const sameCampus = myCampusId != null && targetCampusId != null && myCampusId === targetCampusId
  if (list.includes(keys.any) && (cross || sameCampus)) return true
  return list.includes(keys.own) && ownerId != null && myId != null && ownerId === myId
}

/**
 * 题目可写判定（复刻后端 `ProblemService.assertCanWrite`，三档）：
 * 1) `problem.edit.any` → 任意题；
 * 2) `problem.edit.campus` 且题目与本人同校区（多校区 R7）；
 * 3) `problem.edit.own` 且本人是题目 owner。
 */
export function canWriteProblem(
  perms: readonly string[] | undefined | null,
  ownerId: number | null | undefined,
  myId: number | undefined,
  myCampusId: number | null | undefined,
  problemCampusId: number | null | undefined,
): boolean {
  const list = perms ?? []
  if (list.includes('problem.edit.any')) return true
  if (campusAllowed(list, myCampusId, problemCampusId, 'problem.edit.campus')) return true
  if (campusAllowed(list, myCampusId, problemCampusId, 'problem.contribute.campus')) return true
  return ownedAllowed(list, ownerId, myId, 'problem.edit.own', 'problem.edit.any')
}

/**
 * 测试数据可写判定：
 * 1) 持有 `problem.data` 且可写本题（任意 / 本校区 / 自己的）；
 * 2) 或持有学生数据协作 `problem.data.campus` 且题目与本人同校区。
 */
export function canEditProblemData(
  perms: readonly string[] | undefined | null,
  ownerId: number | null | undefined,
  myId: number | undefined,
  myCampusId: number | null | undefined,
  problemCampusId: number | null | undefined,
): boolean {
  const list = perms ?? []
  if (list.includes('problem.data') && canWriteProblem(list, ownerId, myId, myCampusId, problemCampusId)) {
    return true
  }
  return campusAllowed(list, myCampusId, problemCampusId, 'problem.data.campus')
}

/**
 * 测试数据可下载判定（与后端 `ProblemService.requireDataDownloadable` 一致）：
 * 1) 员工（`problem.view.staff`）：仅允许站长（`isOwner`）、校级（`problem.view.school`）或同校区；
 * 2) 其余角色：回退到 `canEditProblemData`（如学生本校区数据协作 `problem.data.campus`）。
 */
export function canDownloadProblemData(
  perms: readonly string[] | undefined | null,
  ownerId: number | null | undefined,
  myId: number | undefined,
  myCampusId: number | null | undefined,
  problemCampusId: number | null | undefined,
  isOwner = false,
): boolean {
  const list = perms ?? []
  if (list.includes('problem.view.staff')) {
    if (isOwner || list.includes('problem.view.school')) return true
    return myCampusId != null && problemCampusId != null && myCampusId === problemCampusId
  }
  return canEditProblemData(list, ownerId, myId, myCampusId, problemCampusId)
}

/**
 * 删除题目判定（复刻 `ProblemService.delete`）：
 * - 持有 `problem.delete` → 再按 owner 判定（有 `problem.edit.any` 可删任意，否则仅自己的）；
 * - 仅持有 `problem.delete.own` → 仅自己的。
 */
export function canDeleteProblem(
  perms: readonly string[] | undefined | null,
  ownerId: number | null | undefined,
  myId: number | undefined,
): boolean {
  const list = perms ?? []
  const isOwner = ownerId != null && myId != null && ownerId === myId
  const full = list.includes('problem.delete')
  const ownOnly = list.includes('problem.delete.own')
  if (!full && !ownOnly) return false
  if (full) return isOwner || list.includes('problem.edit.any')
  return isOwner
}
