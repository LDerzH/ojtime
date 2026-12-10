import type { TrainingVisibility } from '@/types/api'

export interface TrainingVisibilityMeta {
  label: string
  type: 'success' | 'info' | 'warning'
}

/** 三档可见范围的展示文案 / 颜色 */
export const TRAINING_VISIBILITY_META: Record<TrainingVisibility, TrainingVisibilityMeta> = {
  public: { label: '全体', type: 'success' },
  clazz: { label: '班级', type: 'info' },
  private: { label: '私有', type: 'warning' },
}

/**
 * 解析题单可见范围；后端始终返回 visibility，此处兼容老数据/兜底。
 */
export function trainingVisibilityOf(v: {
  visibility?: TrainingVisibility
  isPublic?: boolean
  clazzId?: number | null
}): TrainingVisibility {
  if (v.visibility) return v.visibility
  if (v.isPublic) return 'public'
  if (v.clazzId != null) return 'clazz'
  return 'private'
}
