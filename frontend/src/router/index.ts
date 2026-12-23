import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '../stores/user'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('../Login.vue'),
    },
    {
      path: '/register',
      name: 'register',
      component: () => import('../RegisterView.vue'),
    },
    {
      path: '/',
      name: 'home',
      component: () => import('../views/HomeView.vue'),
    },
    {
      path: '/admin/qa',
      name: 'adminQa',
      component: () => import('../views/AdminQaView.vue'),
      meta: { title: '问答管理', admin: true }, // admin: true → 守卫里要校验角色
    },
    {
      path: '/eval',
      name: 'eval',
      component: () => import('../views/EvalView.vue'),
      meta: { title: '对比实验', admin: true },
    },
    // 兜底路由：/index.html 等未匹配路径回到首页，避免 history 模式下白屏
    {
      path: '/:pathMatch(.*)*',
      redirect: '/',
    },
  ],
})

// 路由守卫：没 token 不让进首页（token 统一从 Pinia store 读）
router.beforeEach((to) => {
  const store = useUserStore()
  if (to.path !== '/login' && to.path !== '/register' && !store.token) {
    return '/login'
  }
  // 已登录再访问登录/注册页，直接回首页
  if ((to.path === '/login' || to.path === '/register') && store.token) {
    return '/'
  }
  // 后台页面：前端先看一眼角色（只是体验层，真正的权限在后端 AdminInterceptor）
  if (to.meta.admin && store.userInfo?.role !== 'admin') {
    return '/'
  }
})

export default router
