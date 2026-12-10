import request from './request'
import type { BannerUpsertRequest, BannerVO } from '@/types/api'

/**
 * 横幅模块接口（/api/banners、/api/admin/banners）。
 */

/** 公开列表（仅启用，sort asc、id asc） */
export function listBanners() {
  return request.get<unknown, BannerVO[]>('/banners')
}

/** 后台全量列表（含未启用） */
export function adminListBanners() {
  return request.get<unknown, BannerVO[]>('/admin/banners')
}

/** 创建横幅（banner.manage） */
export function createBanner(data: BannerUpsertRequest) {
  return request.post<unknown, BannerVO>('/admin/banners', data)
}

/** 更新横幅（banner.manage） */
export function updateBanner(id: number, data: BannerUpsertRequest) {
  return request.put<unknown, BannerVO>(`/admin/banners/${id}`, data)
}

/** 删除横幅（banner.manage） */
export function deleteBanner(id: number) {
  return request.delete<unknown, null>(`/admin/banners/${id}`)
}
