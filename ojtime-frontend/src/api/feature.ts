import request from './request'

/**
 * 「我的可用功能」接口（/api/my-features，阶段68）。
 *
 * 返回当前用户可用的前端功能集合（合并其所在班级的开关），如 { shop: true }。
 * 教师/管理员恒为全部可用；学生按所在班级并集；无班级 → 默认全部可用。
 */
export function getMyFeatures() {
  return request.get<unknown, Record<string, boolean>>('/my-features')
}
