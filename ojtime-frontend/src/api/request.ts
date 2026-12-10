import axios from 'axios'
import type { AxiosError, InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResult } from '@/types/api'

/**
 * axios 实例与统一拦截器。
 *
 * 约定：
 * - 所有请求以 /api 开头，dev 环境由 vite 代理到后端（127.0.0.1:8080）
 * - 请求拦截器自动附加 JWT：Authorization: Bearer <token>
 * - 响应拦截器统一解包 {code, message, data}：code===0 时直接返回 data，
 *   code!==0 时弹出错误；HTTP 401 清 token 并跳转登录页
 */

/** token 存储 key（与 stores/user.ts 共用） */
export const TOKEN_KEY = 'ojtime_token'

const request = axios.create({
  baseURL: '/api',
  timeout: 30000,
})

// 请求拦截器：附加 JWT
request.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 响应拦截器：统一解包
request.interceptors.response.use(
  (response) => {
    const res = response.data as ApiResult
    // 非标准响应（非 {code,message,data} 结构）原样返回
    if (res === null || typeof res !== 'object' || !('code' in res)) {
      return response.data
    }
    if (res.code !== 0) {
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message || '请求失败'))
    }
    // 解包：调用方拿到的即 data 载荷
    return res.data
  },
  (error: AxiosError<ApiResult>) => {
    const status = error.response?.status
    const message = error.response?.data?.message || error.message || '网络错误'
    const url = error.config?.url || ''
    const method = (error.config?.method || 'get').toLowerCase()
    // 登录/注册接口的 401（账号密码错误等）必须提示，不能被下面的「游客静默」逻辑吞掉
    const isAuthEntry = url.includes('/auth/login') || url.includes('/auth/register')
    if (status === 401) {
      if (isAuthEntry) {
        ElMessage.error(message || '账号或密码错误')
      } else {
        const hadToken = !!localStorage.getItem(TOKEN_KEY)
        if (hadToken) {
          // 已登录态：token 失效 → 清 token 并跳登录
          localStorage.removeItem(TOKEN_KEY)
          ElMessage.error(message || '登录已过期，请重新登录')
          if (window.location.pathname !== '/login') {
            window.location.href = '/login'
          }
        } else {
          // 游客（未登录）：
          // - 写操作（POST/PUT/DELETE/PATCH）= 用户主动操作 → 跳登录页
          // - GET = 多为页面自动加载 → 静默，不打扰浏览
          const isWrite = ['post', 'put', 'delete', 'patch'].includes(method)
          if (isWrite && window.location.pathname !== '/login') {
            ElMessage.warning('请先登录后再操作')
            window.location.href = '/login?redirect=' + encodeURIComponent(window.location.pathname)
          }
        }
      }
    } else if (status === 403) {
      // 154：403 多为「页面自动加载 / 后端权限点门禁」被拒 —— 静默处理，不打扰浏览
      // （调用方仍会拿到 rejected Promise，可自行处理）；仅当是用户主动写操作时才提示。
      const isWrite = ['post', 'put', 'delete', 'patch'].includes(method)
      if (isWrite) {
        ElMessage.error(message || '无权限访问该资源')
      }
    } else {
      ElMessage.error(message)
    }
    return Promise.reject(error)
  },
)

export default request
