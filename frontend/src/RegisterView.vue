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
            从一张病叶照片<br />
            到一份<em>可追溯</em>的防治方案
          </h2>
          <div class="auth-points">
            <div class="auth-point"><i>✓</i>大模型问答，支持连续追问与上下文记忆</div>
            <div class="auth-point"><i>✓</i>RAG 检索增强，诊断结论有据可查</div>
            <div class="auth-point"><i>✓</i>提问历史自动留存，随时回看</div>
          </div>
        </div>

        <div class="auth-visual-foot">大语言模型 · RAG · 农业知识库</div>
      </aside>

      <!-- 右侧表单 -->
      <div class="auth-form">
        <h1 class="auth-title">创建账户</h1>
        <p class="auth-subtitle">注册后即可使用全部诊断能力</p>

        <div class="auth-field">
          <label>用户名</label>
          <el-input v-model="username" placeholder="请输入用户名" size="large" clearable />
        </div>

        <div class="auth-field">
          <label>密码</label>
          <el-input v-model="password" type="password" show-password placeholder="6~20 位" size="large" />
        </div>

        <!-- 确认密码：只用来比对，不入库 -->
        <div class="auth-field">
          <label>确认密码</label>
          <el-input
            v-model="confirmPassword"
            type="password"
            show-password
            placeholder="再输入一遍密码"
            size="large"
            @keyup.enter="handleRegister"
          />
        </div>

        <el-button type="primary" class="auth-submit" size="large" :loading="loading" @click="handleRegister">
          注 册
        </el-button>

        <div class="auth-switch">
          已有账户？
          <el-link type="primary" @click="router.push('/login')">去登录</el-link>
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

const router = useRouter()

// 注册页要三个值：用户名、密码、确认密码
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const loading = ref(false)

async function handleRegister() {
  // 前端先做四道最简单的检查，能少跑一趟网络就少跑一趟
  if (!username.value || !password.value || !confirmPassword.value) {
    ElMessage.warning('用户名、密码、确认密码都要填')
    return
  }
  if (username.value.length < 3 || username.value.length > 20) {
    ElMessage.warning('用户名长度要在 3~20 位之间')
    return
  }
  if (password.value.length < 6 || password.value.length > 20) {
    ElMessage.warning('密码长度要在 6~20 位之间')
    return
  }
  if (password.value !== confirmPassword.value) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }

  loading.value = true
  try {
    // 直接发三个字段，后端 body.get("xxx") 接收
    const res = await request.post('/auth/register', {
      username: username.value,
      password: password.value,
      confirmPassword: confirmPassword.value,
    })

    // 后端统一返回 { code, message, data }：code=200 才算成功
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message)     // 比如"用户名已被占用"
      return
    }

    ElMessage.success('注册成功，请登录')
    router.push('/login')                   // 注册完回登录页
  } catch (e) {
    ElMessage.error('请求失败，检查后端是否启动')
  } finally {
    loading.value = false
  }
}
</script>
