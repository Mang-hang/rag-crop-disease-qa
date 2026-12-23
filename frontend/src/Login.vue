<template>
  <div class="auth-page">
    <div class="auth-card">
      <!-- 左侧品牌面板 -->
      <aside class="auth-visual">
        <div class="auth-brand">
          <div class="auth-brand-mark">🌾</div>
          <div class="auth-brand-text">
            <b>农作物病虫害诊断系统</b>
            <span>CROP PEST DIAGNOSIS</span>
          </div>
        </div>

        <div>
          <h2 class="auth-headline">
            每一次<em>问诊</em><br />
            都有知识库作为依据
          </h2>
          <div class="auth-points">
            <div class="auth-point"><i>✓</i>覆盖玉米、小麦、苹果等 6 大山西主栽作物</div>
            <div class="auth-point"><i>✓</i>RAG 检索增强，回答附带知识库出处</div>
            <div class="auth-point"><i>✓</i>支持拍照识别病害，多模态一键诊断</div>
          </div>
        </div>

        <div class="auth-visual-foot">大语言模型 · RAG · 农业知识库</div>
      </aside>

      <!-- 右侧表单 -->
      <div class="auth-form">
        <h1 class="auth-title">欢迎回来</h1>
        <p class="auth-subtitle">登录后即可开始病虫害诊断</p>

        <div class="auth-field">
          <label>用户名</label>
          <el-input v-model="username" placeholder="请输入用户名" size="large" />
        </div>

        <div class="auth-field">
          <label>密码</label>
          <el-input
            v-model="password"
            type="password"
            show-password
            placeholder="请输入密码"
            size="large"
            @keyup.enter="handleLogin"
          />
        </div>

        <el-button type="primary" class="auth-submit" size="large" :loading="loading" @click="handleLogin">
          登 录
        </el-button>

        <div class="auth-switch">
          还没有账户？
          <el-link type="primary" @click="router.push('/register')">立即注册</el-link>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import request from './utils/request'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from './stores/user'

const router = useRouter()
const userStore = useUserStore()

// 页面上的三个值：用户名、密码、按钮转圈
const username = ref('')
const password = ref('')
const loading = ref(false)

// 点登录：把用户名密码发给后端，换回一个 token 存进 Pinia store
async function handleLogin() {
  if (!username.value || !password.value) {
    ElMessage.warning('用户名和密码都要填')
    return
  }

  loading.value = true
  try {
    // 字段名要和 Controller 里 body.get("xxx") 对上
    const res = await request.post('/auth/login', {
      username: username.value,
      password: password.value,
    })

    // 后端统一返回 { code, message, data }：code=200 才算成功
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message)
      return
    }

    // token 存进 Pinia store（它自己会同步到 localStorage）：
    // 之后每次请求由 axios 拦截器从 store 里取，放在 Authorization 头里
    userStore.setLogin(res.data.data.token, res.data.data.userInfo)

    ElMessage.success('登录成功')
    router.push('/')
  } catch (e) {
    ElMessage.error('请求失败，检查后端是否启动')
  } finally {
    loading.value = false
  }
}
</script>
