import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'
import { useUserStore } from '../stores/user'

// 统一的 axios 实例：所有请求走这里，自动带 token
// 超时给到 60s：AI 生成长回答经常超过 10s（流式接口不走这里，用原生 fetch）
const request = axios.create({
  baseURL: '/api',
  timeout: 60000,
})

// 请求拦截器：把 Pinia store 里的 token 放到 Authorization 头
request.interceptors.request.use((config) => {
  const store = useUserStore()
  if (store.token) {
    config.headers.Authorization = store.token
  }
  return config
})

// 响应拦截器：只在 "连接层" 和 "认证层" 说话，业务层留给组件自己的 catch
request.interceptors.response.use(
  (res) => res,
  (error) => {
    if (error.response?.status === 401) {
      // 登录态失效（后端重启过 / token 过期）：清本地信息，送回登录页
      useUserStore().clear()
      ElMessage.warning('登录已过期，请重新登录')
      if (window.location.pathname !== '/login') {
        router.push('/login')
      }
    } else if (!error.response) {
      // 压根没拿到响应：后端没启动、端口不对、断网
      ElMessage.error('连不上后端服务，请确认后端已在 8080 端口启动')
    }
    // 必须把异常继续抛给组件，否则 catch 收不到、finally 不会复位 loading
    return Promise.reject(error)
  },
)

export default request
