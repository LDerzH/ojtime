import request from './request'
import type {
  AdminOrderPageVO,
  AdminOrderVO,
  BatchAdjustResultVO,
  CustomBadgeStyle,
  ExchangeRequest,
  GoodsCreateRequest,
  GoodsUpdateRequest,
  GoodsVO,
  MyCouponVO,
  OrderPageVO,
  OrderVO,
} from '@/types/api'

/**
 * 商城模块接口（/api/shop、/api/admin/goods）。
 */

/** 已上架商品列表（公开） */
export function listGoods() {
  return request.get<unknown, GoodsVO[]>('/shop/goods')
}

/** 我的可用兑换券（登录）：持券兑换绑定商品不扣哇点 */
export function listMyCoupons() {
  return request.get<unknown, MyCouponVO[]>('/shop/coupons/mine')
}

/**
 * 批量发放商品兑换券（福利券，教师/管理员）。
 * 持券学生兑换该商品时不扣哇点，券随即标记已用；订单取消时券自动归还。
 * expiresAt 传 null/不传 = 永久有效。
 */
export function adminGrantCoupons(data: {
  goodsId: number
  userIds: number[]
  source: string
  note?: string
  expiresAt?: string | null
}) {
  return request.post<unknown, { granted: number }>('/admin/shop/coupons', data)
}

/** 兑换商品（登录） */
export function exchangeGoods(data: ExchangeRequest) {
  return request.post<unknown, OrderVO>('/shop/exchange', data)
}

/** 我的兑换记录（登录，分页） */
export function listOrders(params: { page?: number; size?: number } = {}) {
  return request.get<unknown, OrderPageVO>('/shop/orders', { params })
}

/** 取消订单（登录，仅本人待处理订单） */
export function cancelOrder(id: number) {
  return request.post<unknown, OrderVO>(`/shop/orders/${id}/cancel`)
}

/**
 * 提交 / 修改「专属定制徽章」的自定义内容（登录，仅本人、仅待审核的定制订单）。
 */
export function submitCustomStyle(id: number, data: CustomBadgeStyle) {
  return request.post<unknown, OrderVO>(`/shop/orders/${id}/custom`, data)
}

/** 管理员商品全量列表（含未上架） */
export function adminListGoods() {
  return request.get<unknown, GoodsVO[]>('/admin/goods')
}

/** 创建商品（教师/管理员） */
export function createGoods(data: GoodsCreateRequest) {
  return request.post<unknown, GoodsVO>('/admin/goods', data)
}

/** 更新商品（教师/管理员） */
export function updateGoods(id: number, data: GoodsUpdateRequest) {
  return request.put<unknown, GoodsVO>(`/admin/goods/${id}`, data)
}

/** 删除商品（教师/管理员） */
export function deleteGoods(id: number) {
  return request.delete<unknown, null>(`/admin/goods/${id}`)
}

/** 管理员调整用户哇点（正=发放，负=扣除，不能为 0） */
export function adminAdjustCoin(data: {
  userId: number
  amount: number
  reason?: string
  /** 是否计入「累计获得」；false = 补发/补偿/退款，余额照加但不抬高累计 */
  countTotal?: boolean
}) {
  return request.post<unknown, { balance: number }>('/admin/coin/adjust', data)
}

/**
 * 管理端订单列表（教师/管理员，权限点 coin.manage）。
 * 筛选：status（PENDING/DONE/CANCELLED）、keyword（用户名/商品名）、from/to（下单时间范围）。
 */
export function adminListOrders(params: {
  page?: number
  size?: number
  status?: string
  keyword?: string
  from?: string
  to?: string
} = {}) {
  return request.get<unknown, AdminOrderPageVO>('/admin/shop/orders', { params })
}

/** 发放订单（标记已发放，仅 PENDING；权限点 coin.manage） */
export function adminFulfillOrder(id: number) {
  return request.post<unknown, AdminOrderVO>(`/admin/shop/orders/${id}/fulfill`)
}

/**
 * 定制徽章「审核通过」（权限点 coin.manage）：
 * 按学生提交的定制内容生成专属徽章并授予，订单置 DONE。
 */
export function adminApproveBadgeOrder(id: number) {
  return request.post<unknown, AdminOrderVO>(`/admin/shop/orders/${id}/approve-badge`)
}

/**
 * 定制徽章「驳回」（权限点 coin.manage）：退币 + 订单取消。
 */
export function adminRejectBadgeOrder(id: number, reason: string) {
  return request.post<unknown, AdminOrderVO>(`/admin/shop/orders/${id}/reject-badge`, { reason })
}

/**
 * 批量发币（教师/管理员）。
 * coins 文本每行 `用户名,金额,说明`（逗号或 tab 分隔），金额可负，金额 0 跳过。
 * draft 传 false 表示直接落库执行。
 */
export function batchAdjustCoin(data: {
  coins: string
  draft?: boolean
  /** 是否计入「累计获得」；false = 补发/补偿/退款 */
  countTotal?: boolean
}) {
  return request.post<unknown, BatchAdjustResultVO>('/admin/coin/batch', data)
}

export interface ShopClassCatalogOption {
  id: number
  name: string
}

export interface ShopClassCatalogSelection {
  restricted: boolean
  goodsIds: number[]
}

export function listShopClassCatalogs() {
  return request.get<unknown, ShopClassCatalogOption[]>('/admin/goods/class-catalogs')
}

export function getShopClassCatalog(clazzId: number) {
  return request.get<unknown, ShopClassCatalogSelection>(`/admin/goods/class-catalogs/${clazzId}`)
}

export function saveShopClassCatalog(clazzId: number, selection: ShopClassCatalogSelection) {
  return request.put<unknown, ShopClassCatalogSelection>(`/admin/goods/class-catalogs/${clazzId}`, selection)
}
