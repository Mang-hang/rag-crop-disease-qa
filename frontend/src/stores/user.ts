import { defineStore } from 'pinia'
import request from '../utils/request'
import router from '../router'

/**
 * 用户状态：token / userInfo 的唯一存放处。
 * localStorage 只做持久化备份（刷新不丢），读写都走 store，
 * 组件里不要直接碰 localStorage，避免多处读写不同步。
 */
export const useUserStore = defineStore('user', {
  state: () => ({
    // 启动时从 localStorage 恢复，保证 F5 后登录态还在
    token: localStorage.getItem('token') || '',
    userInfo: JSON.parse(localStorage.getItem('userInfo') || 'null') as {
      id: number
      username: string
      role?: string
    } | null,
  }),
  actions: {
    /** 登录成功后调用：写 store + 持久化 */
    setLogin(token: string, userInfo: { id: number; username: string; role?: string }) {
      this.token = token
      this.userInfo = userInfo
      localStorage.setItem('token', token)
      localStorage.setItem('userInfo', JSON.stringify(userInfo))
    },

    /** 登出：清 store + 清持久化（不调后端，后端登出走 handleLogout） */
    clear() {
      this.token = ''
      this.userInfo = null
      localStorage.removeItem('token')
      localStorage.removeItem('userInfo')
    },

    /** 完整退出流程：通知后端删 token → 清本地 → 回登录页 */
    async logout() {
      try {
        await request.post('/auth/logout')
      } catch {
        /* 网断了也照样退出本地 */
      }
      this.clear()
      router.push('/login')
    },
  },
})
