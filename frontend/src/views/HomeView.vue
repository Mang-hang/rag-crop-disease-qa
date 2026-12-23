<template>
  <div class="home">
    <!-- ============ ① 顶栏：两个视图共用 ============ -->
    <header class="topbar">
      <div class="brand">
        <div class="brand-mark">🌾</div>
        <div class="brand-text">
          <span class="brand-name">农作物病虫害诊断系统</span>
          <span class="brand-sub">CROP PEST DIAGNOSIS</span>
        </div>
      </div>

      <div class="topbar-actions">
        <span class="kb-pill"><i class="dot" />RAG 知识库</span>
        <!-- 只有管理员能看到这个入口；普通用户就算手敲 /admin/qa 也会被路由守卫弹回 -->
        <el-button v-if="isAdmin" size="small" round plain @click="router.push('/admin/qa')">问答管理</el-button>
        <el-button v-if="isAdmin" size="small" round plain @click="router.push('/eval')">对比实验</el-button>
        <el-button size="small" round plain @click="openHistory">历史记录</el-button>
        <el-button size="small" round plain @click="handleLogout">退出</el-button>
      </div>
    </header>

    <!-- ============ ② 主体：一个变量切换两个视图 ============ -->
    <main class="main">
      <!-- 视图一：选场景（currentModule 为空时） -->
      <div v-if="!currentModule" class="welcome">
        <section class="hero">
          <div class="hero-copy">
            <span class="hero-badge">大语言模型 + RAG 知识增强</span>
            <h1 class="hero-title">你好，我是农博士</h1>
            <p class="hero-desc">
              拍一张病叶照片，或直接描述症状 —— 我会结合山西主要作物病虫害知识库，给出诊断结论、防治方案与资料出处。
            </p>
            <div class="hero-tags">
              <span>玉米</span>
              <span>小麦</span>
              <span>苹果</span>
              <span>梨</span>
              <span>马铃薯</span>
              <span>番茄</span>
            </div>
          </div>
          <div class="hero-art" aria-hidden="true">
            <div class="hero-ring">
              <span>🍃</span>
            </div>
          </div>
        </section>

        <div class="section-head">
          <h2>选择诊断场景</h2>
          <span>四种能力 · 任选一个开始问诊</span>
        </div>

        <div class="module-grid">
          <button
            v-for="m in MODULES"
            :key="m.key"
            type="button"
            class="module-card"
            @click="pickModule(m.key)"
          >
            <span class="module-icon" :style="{ color: m.color, background: m.color + '1f' }">{{ m.icon }}</span>
            <span class="module-body">
              <span class="module-name">{{ m.name }}</span>
              <span class="module-desc">{{ m.desc }}</span>
            </span>
            <span class="module-arrow">→</span>
          </button>
        </div>

        <p class="disclaimer">
          <span class="disclaimer-icon">!</span>
          AI 建议仅供参考，重大病虫害或用药请咨询当地农技站或农艺师。
        </p>
      </div>

      <!-- 视图二：对话（选了场景之后） -->
      <section v-else class="chat">
        <div class="scene-bar">
          <div class="scene-info">
            <span
              class="scene-icon"
              :style="{ color: currentModuleInfo.color, background: currentModuleInfo.color + '1f' }"
            >
              {{ currentModuleInfo.icon }}
            </span>
            <span class="scene-name">{{ currentModuleInfo.name }}</span>
            <span class="scene-dot">场景进行中</span>
          </div>
          <div class="scene-actions">
            <!-- 新对话：只清 AI 记忆，不动历史记录 -->
            <el-button size="small" round plain @click="newChat">新对话</el-button>
            <el-button size="small" round text @click="backToModules">重新选择</el-button>
          </div>
        </div>

        <div ref="msgBox" class="messages">
          <div class="msg-inner">
            <!-- 一条消息都没有时，告诉用户接下来能做什么 -->
            <div v-if="messages.length === 0 && !loading" class="empty-state">
              <div class="empty-icon">{{ currentModuleInfo.icon }}</div>
              <p class="empty-title">{{ currentModuleInfo.name }}已就绪</p>
              <p class="empty-desc">描述症状，或上传一张清晰的照片开始诊断</p>
              <el-button type="primary" round @click="fileInput?.click()">上传照片</el-button>
            </div>

            <div v-for="(msg, i) in messages" :key="i" class="row" :class="msg.role">
              <el-avatar v-if="msg.role === 'ai'" :size="34" class="ai-avatar">🌾</el-avatar>

              <!-- 图片消息：el-image 自带点击放大 -->
              <el-image
                v-if="msg.imageUrl"
                :src="msg.imageUrl"
                :preview-src-list="[msg.imageUrl]"
                preview-teleported
                fit="cover"
                class="shot"
              />

              <!-- 文字消息：用户绿色气泡，AI 白色卡片。
                   三个条件互相独立，不能用 v-else：
                   图片消息没有 content，若 AI 卡片写 v-else，图片下面会多出一个空气泡 -->
              <div v-if="msg.role === 'user' && msg.content" class="bubble user">
                {{ msg.content }}
              </div>
              <div v-if="msg.role === 'ai'" class="bubble ai">
                <!-- AI 回答是 Markdown，渲染成 HTML（经 DOMPurify 消毒防注入） -->
                <div class="answer" v-html="renderMarkdown(msg.content)"></div>

                <!-- 资料出处：后端检索命中的知识库片段，悬停可看原文摘要 -->
                <div v-if="msg.sources && msg.sources.length" class="sources">
                  <span class="sources-label">资料出处</span>
                  <span
                    v-for="(s, si) in msg.sources"
                    :key="si"
                    class="source-chip"
                    :title="s.file + '｜' + s.snippet"
                  >
                    <b>[{{ si + 1 }}]</b>{{ s.disease || s.file }}
                    <em v-if="s.section">· {{ s.section }}</em>
                    <em v-if="s.score !== null">· {{ s.score }}</em>
                  </span>
                </div>
              </div>
            </div>

            <!-- 等回答时的提示：单独一行，不进 messages 数组 -->
            <div v-if="loading && !streaming" class="row ai">
              <el-avatar :size="34" class="ai-avatar">🌾</el-avatar>
              <div class="bubble ai typing"><i /><i /><i /></div>
            </div>
          </div>
        </div>
      </section>
    </main>

    <!-- ============ ③ 底部输入区：两个视图共用 ============ -->
    <footer class="input-area">
      <div class="composer">
        <div class="chips">
          <button v-for="q in quickQuestions" :key="q" type="button" class="chip" @click="ask(q)">{{ q }}</button>
        </div>

        <div class="input-row">
          <!-- 真正干活的 file input，藏起来，由 "+" 按钮触发 -->
          <input
            ref="fileInput"
            type="file"
            accept="image/png,image/jpeg,image/gif,image/webp"
            hidden
            @change="sendImage"
          />
          <button type="button" class="icon-btn ghost" title="上传照片" @click="fileInput?.click()">＋</button>

          <el-input
            v-model="input"
            class="composer-input"
            placeholder="描述一下症状，或直接提问…"
            @keyup.enter="ask()"
          />

          <!-- "停止" 只在流式聊天时出现：图片上传走 axios signal，同样可中断 -->
          <button v-if="loading && streaming" type="button" class="icon-btn stop" title="停止生成" @click="stopGenerate">
            ■
          </button>
          <button v-else-if="!loading" type="button" class="icon-btn send" title="发送" @click="ask()">➤</button>
        </div>

        <div class="composer-hint">Enter 发送 · 支持 jpg / png / webp，单张不超过 10MB</div>
      </div>
    </footer>

    <!-- ============ ④ 历史记录抽屉 ============ -->
    <el-drawer v-model="historyVisible" title="我的提问历史" size="480px" class="history-drawer">
      <div class="history-filter">
        <el-select v-model="historyModule" placeholder="全部场景" clearable size="small" style="width: 140px" @change="loadHistory(1)">
          <el-option v-for="m in MODULES" :key="m.key" :label="m.name" :value="m.key" />
          <el-option label="自由咨询" value="free" />
        </el-select>
        <el-button size="small" round @click="loadHistory(1)">刷新</el-button>
      </div>

      <div v-if="historyLoading" class="history-loading" v-loading="historyLoading" element-loading-text="加载中…" />

      <el-empty v-else-if="historyRecords.length === 0" description="还没有提问记录" />

      <div v-else class="history-list">
        <div v-for="item in historyRecords" :key="item.id" class="history-item">
          <div class="history-head">
            <el-tag size="small" effect="plain" round>{{ moduleName(item.module) }}</el-tag>
            <el-tag size="small" :type="typeTagType(item.type)" effect="light">{{ typeLabel(item.type) }}</el-tag>
            <span class="history-time">{{ item.createTime }}</span>
          </div>

          <!-- 图片类记录：显示服务器上的原图（/files/ 静态映射） -->
          <el-image
            v-if="item.imageUrl"
            :src="'/files/' + item.imageUrl"
            :preview-src-list="['/files/' + item.imageUrl]"
            preview-teleported
            fit="cover"
            class="history-shot"
          />

          <div class="history-question">{{ item.question }}</div>
          <div class="history-answer" v-html="renderMarkdown(item.answer || '')"></div>
        </div>

        <el-pagination
          layout="prev, pager, next"
          small
          background
          :total="historyTotal"
          :page-size="historySize"
          :current-page="historyPage"
          @current-change="(p: number) => loadHistory(p)"
          class="history-page"
        />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import request from '../utils/request'
import { useUserStore } from '../stores/user'
import { useRouter } from 'vue-router'

// gfm：认表格、删除线；breaks：单个换行也换行（模型喜欢一句一行，不开会挤成一坨）
marked.use({ gfm: true, breaks: true })

interface ModuleItem {
  key: ModuleKey
  name: string
  icon: string
  color: string
  desc: string
}

/** 前端场景 key，必须和后端 module_prompt 表的 module_key 一致；free 是没选场景时的兜底 */
type ModuleKey = 'crop' | 'pest' | 'farm' | 'soil' | 'free'

interface ChatMessage {
  role: 'user' | 'ai'
  content?: string
  imageUrl?: string
  /** RAG 命中的资料出处，由后端第一帧 event=sources 下发 */
  sources?: SourceItem[]
}

/** 一条资料出处：来自哪个知识库文件、哪种病害、哪一小节 */
interface SourceItem {
  file: string
  disease: string
  section: string
  score: number | null
  snippet: string
}

/** /api/history 返回的一条留痕 */
interface HistoryRecord {
  id: number
  module: string
  type: string
  question: string
  answer: string
  imageUrl: string | null
  success: boolean
  createTime: string
}

const userStore = useUserStore()
const router = useRouter()

/** 管理员才显示 "问答管理" 入口；role 由登录接口返回并存在 Pinia 里 */
const isAdmin = computed(() => userStore.userInfo?.role === 'admin')

// ============ 一、四个功能的 "名片" ============
// key 要和后端 module_prompt 表的 module_key 一模一样，后端靠它取提示词
const MODULES: ModuleItem[] = [
  { key: 'pest', name: '病虫害诊断', icon: '🐛', color: '#e8890c', desc: '叶斑、锈病、虫害拍图问诊，答案带知识库出处' },
  { key: 'crop', name: '作物识别', icon: '🌱', color: '#2f9e44', desc: '拍张照片，识别作物品种' },
  { key: 'farm', name: '农事建议', icon: '🌾', color: '#1971c2', desc: '种植、施肥、修剪怎么操作' },
  { key: 'soil', name: '土壤检测', icon: '⛰', color: '#7048a8', desc: '土质、酸碱与改良方案' },
]

// 每个场景配三个快捷问题；free 是 "没选场景直接提问" 时用的兜底
const QUICK_QUESTIONS: Record<ModuleKey, string[]> = {
  pest: ['玉米叶片长梭形灰褐色病斑是什么病？', '苹果树叶背有橙黄色孢子堆怎么治？', '马铃薯晚疫病什么时候开始防？'],
  crop: ['这是什么植物？', '这棵苗是什么品种？', '适合什么环境种植？'],
  farm: ['西红柿怎么施肥？', '什么时候浇水？', '怎么修剪枝条？'],
  soil: ['土壤偏碱怎么改良？', '盆栽土怎么配？', '多久换一次土？'],
  free: ['西红柿怎么施肥？', '叶子发黄怎么办？'],
}

// ============ 二、页面状态 ============
const currentModule = ref<ModuleKey | null>(null) // 当前场景：null = 还没选，决定显示哪个视图
const messages = ref<ChatMessage[]>([]) // 聊天记录：{ role, content, imageUrl }
const input = ref('') // 输入框里的文字
const loading = ref(false) // 是否正在等 AI 回答
const streaming = ref(false) // 是否正在流式接收（流式时不显示 "思考中" 那一行）
const fileInput = ref<HTMLInputElement | null>(null) // 隐藏的 <input type="file">
const msgBox = ref<HTMLDivElement | null>(null) // 消息容器，用来做 "自动滚到底"

/** 流式请求的中断控制器：点 "停止" 时 abort */
let abortController: AbortController | null = null

// ============ 三、派生状态：从 currentModule 算出来的，不单独存 ============
const currentModuleInfo = computed<ModuleItem>(
  () =>
    MODULES.find((m) => m.key === currentModule.value) || {
      key: 'free',
      name: '自由咨询',
      icon: '💬',
      color: '#4c6ef5',
      desc: '直接提问，什么都能聊',
    },
)

const quickQuestions = computed(() => QUICK_QUESTIONS[currentModule.value || 'free'])

// ============ 四、动作 ============
/** 提问统一入口：走流式 SSE，逐字上屏，可随时点 "■ 停止" */
async function ask(text?: string) {
  const q = (text ?? input.value).trim() // 点快捷问题传 text，敲回车不传 → 用输入框
  if (!q || loading.value) return // 空问题不发；正在飞的时候不重发

  if (!currentModule.value) currentModule.value = 'free'
  const module = currentModule.value

  messages.value.push({ role: 'user', content: q }) // 先上屏（乐观更新）
  input.value = ''
  loading.value = true
  streaming.value = true
  scrollBottom()

  // 先塞一条空的 AI 消息，流式内容往里追加
  const aiMsg = reactive<ChatMessage>({ role: 'ai', content: '' })
  let pushed = false

  abortController = new AbortController()

  try {
    // EventSource 不支持 POST，所以用 fetch + ReadableStream 手工解析 SSE
    const res = await fetch('/api/ai/chat/stream', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: userStore.token,
      },
      body: JSON.stringify({ module, message: q }),
      signal: abortController.signal,
    })

    if (res.status === 401) {
      // 登录态失效，和 axios 拦截器行为保持一致
      userStore.clear()
      ElMessage.warning('登录已过期，请重新登录')
      window.location.href = '/login'
      return
    }
    if (!res.ok || !res.body) {
      throw new Error('HTTP ' + res.status)
    }

    const reader = res.body.getReader()
    const decoder = new TextDecoder()
    let buf = ''

    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      buf += decoder.decode(value, { stream: true })

      // SSE 帧之间以空行分隔；一帧里可能有多行 data:（内容自带换行时）
      const frames = buf.split('\n\n')
      buf = frames.pop() || ''
      for (const frame of frames) {
        const lines = frame.split('\n')
        const dataLines = lines
          .filter((l) => l.startsWith('data:'))
          .map((l) => l.slice(5).replace(/^ /, ''))
        if (dataLines.length === 0) continue

        // 第一帧 event=sources：资料出处，不是正文，解析后挂在消息上就行
        const isSources = lines.some((l) => l.startsWith('event:') && l.slice(6).trim() === 'sources')
        if (isSources) {
          try {
            aiMsg.sources = JSON.parse(dataLines.join('\n')) as SourceItem[]
          } catch {
            // 出处格式异常不影响正文展示
          }
          continue
        }

        if (!pushed) {
          messages.value.push(aiMsg) // 收到第一个字才把空卡片上屏
          pushed = true
        }
        aiMsg.content += dataLines.join('\n')
        scrollBottom()
      }
    }

    // 一个字都没收到就结束了：把占位去掉，提示一句
    if (!pushed) {
      ElMessage.warning('AI 没有返回内容，请重试')
    }
  } catch (e: any) {
    if (e?.name === 'AbortError') {
      // 用户点了停止：不算错误，已生成的文字保留
      if (!pushed) ElMessage.info('已停止')
    } else {
      ElMessage.error('AI 服务繁忙，请稍后再试')
    }
  } finally {
    loading.value = false
    streaming.value = false
    abortController = null
    scrollBottom()
  }
}

/** 点 "■" 中断流式生成；后端会把已生成的半截留痕 */
function stopGenerate() {
  abortController?.abort()
}

/**
 * 新对话：只清后端的会话记忆，让 AI "失忆"，不动 t_qa_record 里的历史记录。
 * 用户问 "我叫什么" 能答上来是记忆生效；点完这个按钮再问，AI 就该答不上来了。
 */
async function newChat() {
  if (loading.value) {
    ElMessage.warning('正在回答中，请先点停止')
    return
  }
  try {
    await request.post('/ai/memory/clear', { module: currentModule.value || 'free' })
    messages.value = []
    ElMessage.success('已开启新对话，农博士不记得之前聊过什么了')
  } catch (e: any) {
    if (e?.response?.status !== 401) {
      ElMessage.error('清空记忆失败，请稍后再试')
    }
  }
}

const MAX_IMAGE_SIZE = 10 * 1024 * 1024 // 10MB，和后端 multipart 限制保持一致

async function sendImage(e: Event) {
  const target = e.target as HTMLInputElement
  const file = target.files?.[0]
  target.value = '' // 立刻清空，同一张图下次还能选中
  if (!file || loading.value) return

  // 上传前先量一下体积：超限的图没必要白跑一趟
  if (file.size > MAX_IMAGE_SIZE) {
    ElMessage.warning('图片太大了，请选择 10MB 以内的照片')
    return
  }

  if (!currentModule.value) currentModule.value = 'crop' // 发图默认按作物识别

  // ① 先把本地图片显示出来（blob 地址，不用上传就能预览）
  const imageUrl = URL.createObjectURL(file)
  messages.value.push({ role: 'user', imageUrl })
  loading.value = true
  streaming.value = false // 图片上传不是流式，不显示 "停止" —— 但仍然可以用 signal 中断
  abortController = new AbortController()
  scrollBottom()

  try {
    // 图片走 Spring AI 多模态：字段名 file，返回 answer 字符串
    const form = new FormData()
    form.append('file', file)
    form.append('module', currentModule.value)
    const res: any = await request.post('/ai/identify', form, { signal: abortController.signal })

    if (res.data.code !== 200) {
      ElMessage.error(res.data.message)
      return
    }

    messages.value.push({ role: 'ai', content: res.data.data.answer })
  } catch (e: any) {
    // 上传中被用户中断（axios + signal 抛 ERR_CANCELED）
    if (e?.code === 'ERR_CANCELED' || e?.name === 'CanceledError') {
      ElMessage.info('已取消')
      return
    }
    if (e?.response?.status === 401) return
    ElMessage.error(e?.response?.data?.message || 'AI 服务繁忙，请稍后再试')
  } finally {
    loading.value = false
    abortController = null
    scrollBottom()
  }
}

function pickModule(key: ModuleKey) {
  currentModule.value = key // 一个赋值，v-if 翻转，欢迎页 → 对话页
  messages.value = [] // 进场景 = 开新会话，旧记录清掉
}

function backToModules() {
  currentModule.value = null
  messages.value = []
}

/** 每次列表变化后滚到底：先等 DOM 更新完，再量高度 */
async function scrollBottom() {
  await nextTick()
  if (msgBox.value) msgBox.value.scrollTop = msgBox.value.scrollHeight
}

/** Markdown → HTML，过一遍 DOMPurify 防止模型输出里的脚本注入 */
function renderMarkdown(text?: string): string {
  const html = marked.parse(text || '', { async: false }) as string
  return DOMPurify.sanitize(html)
}

// ============ 五、历史记录 ============
const historyVisible = ref(false)
const historyRecords = ref<HistoryRecord[]>([])
const historyTotal = ref(0)
const historyPage = ref(1)
const historySize = 10
const historyModule = ref<ModuleKey | ''>('')
const historyLoading = ref(false)

function openHistory() {
  historyVisible.value = true
  loadHistory(1)
}

async function loadHistory(page: number) {
  historyLoading.value = true
  historyPage.value = page
  try {
    const res = await request.get('/history', {
      params: { page, size: historySize, module: historyModule.value || undefined },
    })
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message)
      return
    }
    historyRecords.value = res.data.data.records
    historyTotal.value = Number(res.data.data.total)
  } catch (e: any) {
    if (e?.response?.status !== 401) {
      ElMessage.error('历史记录加载失败')
    }
  } finally {
    historyLoading.value = false
  }
}

function moduleName(key: string): string {
  if (key === 'free') return '自由咨询'
  // 老记录里 corn / ocr 场景已下线，统一归到病虫害诊断，避免历史抽屉里显示裸 key
  if (key === 'corn' || key === 'ocr') return '病虫害诊断'
  return MODULES.find((m) => m.key === key)?.name || key
}

function typeLabel(type: string): string {
  return type === 'chat' ? '提问' : '识别'
}

function typeTagType(type: string): 'primary' | 'success' {
  return type === 'chat' ? 'primary' : 'success'
}

async function handleLogout() {
  await userStore.logout()
}
</script>

<style scoped>
/* ==========================================================================
   布局骨架
   ========================================================================== */
.home {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--bg);
}

/* ---------- 顶栏 ---------- */
.topbar {
  flex-shrink: 0;
  height: 64px;
  padding: 0 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--line);
  position: relative;
  z-index: 10;
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.brand-mark {
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  font-size: 19px;
  border-radius: 12px;
  background: linear-gradient(150deg, var(--brand-700), var(--brand-500));
  box-shadow: 0 10px 20px -10px rgba(31, 111, 67, 0.85);
}
.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
  min-width: 0;
}
.brand-name {
  font-size: 15.5px;
  font-weight: 700;
  color: var(--ink);
  letter-spacing: 0.2px;
  white-space: nowrap;
}
.brand-sub {
  font-size: 9.5px;
  font-weight: 500;
  letter-spacing: 1.8px;
  color: var(--ink-3);
}

.topbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.topbar-actions :deep(.el-button) {
  background: #fff;
  color: var(--ink-2);
  border-color: var(--line);
}
.topbar-actions :deep(.el-button:hover) {
  color: var(--brand-700);
  border-color: var(--brand-100);
  background: var(--brand-50);
}
.kb-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 11px;
  border-radius: 999px;
  font-size: 12px;
  white-space: nowrap;
  color: var(--brand-700);
  background: var(--brand-50);
  border: 1px solid var(--brand-100);
}
.kb-pill .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand-500);
  box-shadow: 0 0 0 3px rgba(53, 160, 106, 0.18);
}

/* ---------- 主区域 ---------- */
.main {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* ==========================================================================
   视图一：欢迎页
   ========================================================================== */
.welcome {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  width: 100%;
  max-width: 900px;
  margin: 0 auto;
  padding: 26px 24px 18px;
}

.hero {
  position: relative;
  overflow: hidden;
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 34px 36px;
  border-radius: var(--radius-lg);
  color: #fff;
  background: linear-gradient(135deg, #12452a 0%, #1f6f43 58%, #2f8f5c 100%);
  box-shadow: var(--shadow-float);
}
.hero::before {
  content: '';
  position: absolute;
  width: 320px;
  height: 320px;
  right: -90px;
  top: -150px;
  border-radius: 50%;
  background: radial-gradient(circle at 30% 30%, rgba(232, 163, 61, 0.38), transparent 66%);
}
.hero::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image: radial-gradient(rgba(255, 255, 255, 0.14) 1px, transparent 1px);
  background-size: 18px 18px;
  opacity: 0.45;
  pointer-events: none;
}
.hero-copy {
  position: relative;
  z-index: 1;
  min-width: 0;
}
.hero-badge {
  display: inline-block;
  padding: 3px 11px;
  border-radius: 999px;
  font-size: 11.5px;
  letter-spacing: 0.4px;
  color: #f3c877;
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.18);
}
.hero-title {
  margin: 14px 0 10px;
  font-size: 27px;
  font-weight: 700;
  letter-spacing: 0.5px;
}
.hero-desc {
  max-width: 520px;
  font-size: 13.5px;
  line-height: 1.85;
  color: rgba(255, 255, 255, 0.82);
}
.hero-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 18px;
}
.hero-tags span {
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  color: rgba(255, 255, 255, 0.9);
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.16);
}

.hero-art {
  position: relative;
  z-index: 1;
  flex-shrink: 0;
}
.hero-ring {
  width: 132px;
  height: 132px;
  display: grid;
  place-items: center;
  font-size: 46px;
  border-radius: 50%;
  background: radial-gradient(circle at 35% 30%, rgba(255, 255, 255, 0.24), rgba(255, 255, 255, 0.06));
  border: 1px solid rgba(255, 255, 255, 0.22);
  box-shadow:
    inset 0 0 30px rgba(255, 255, 255, 0.12),
    0 18px 40px -22px rgba(0, 0, 0, 0.6);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin: 26px 2px 12px;
}
.section-head h2 {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
}
.section-head span {
  font-size: 12px;
  color: var(--ink-3);
}

.module-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.module-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px;
  text-align: left;
  font: inherit;
  color: inherit;
  cursor: pointer;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  transition:
    transform 0.18s ease,
    box-shadow 0.18s ease,
    border-color 0.18s ease;
}
.module-card:hover {
  transform: translateY(-2px);
  border-color: var(--brand-100);
  box-shadow: var(--shadow-card);
}
.module-icon {
  width: 46px;
  height: 46px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  font-size: 22px;
  border-radius: 14px;
}
.module-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.module-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
}
.module-desc {
  margin-top: 3px;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--ink-3);
}
.module-arrow {
  margin-left: auto;
  font-size: 15px;
  color: var(--ink-3);
  opacity: 0.5;
  transition:
    transform 0.18s ease,
    color 0.18s ease,
    opacity 0.18s ease;
}
.module-card:hover .module-arrow {
  transform: translateX(3px);
  color: var(--brand-700);
  opacity: 1;
}

.disclaimer {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 18px 2px 0;
  padding: 11px 14px;
  font-size: 12px;
  line-height: 1.6;
  color: #8a6a25;
  background: var(--wheat-soft);
  border: 1px solid #f6e3c4;
  border-radius: 12px;
}
.disclaimer-icon {
  width: 16px;
  height: 16px;
  flex-shrink: 0;
  margin-top: 2px;
  display: grid;
  place-items: center;
  font-size: 10px;
  font-weight: 700;
  color: #fff;
  background: var(--wheat);
  border-radius: 50%;
}

/* ==========================================================================
   视图二：对话页
   ========================================================================== */
.chat {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  width: 100%;
  max-width: 900px;
  margin: 0 auto;
  padding: 18px 24px 6px;
}

.scene-bar {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  margin-bottom: 14px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}
.scene-info {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.scene-icon {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  font-size: 16px;
  border-radius: 10px;
}
.scene-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
}
.scene-dot {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11.5px;
  white-space: nowrap;
  color: var(--brand-700);
  background: var(--brand-50);
}
.scene-dot::before {
  content: '';
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--brand-500);
}
.scene-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}
.scene-actions :deep(.el-button) {
  border-color: var(--line);
  color: var(--ink-2);
  background: #fff;
}
.scene-actions :deep(.el-button:hover) {
  color: var(--brand-700);
  border-color: var(--brand-100);
  background: var(--brand-50);
}

.messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 4px 4px 10px;
}
.msg-inner {
  max-width: 820px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.row.user {
  justify-content: flex-end;
}

.ai-avatar {
  flex-shrink: 0;
  font-size: 16px;
  background: linear-gradient(150deg, var(--brand-700), var(--brand-500));
}

.shot {
  width: 220px;
  height: 164px;
  border-radius: 14px;
  border: 1px solid var(--line);
}

.bubble {
  max-width: min(78%, 640px);
  font-size: 14.5px;
  line-height: 1.78;
}
.bubble.user {
  padding: 11px 16px;
  color: #fff;
  white-space: pre-wrap;
  border-radius: 16px 16px 4px 16px;
  background: linear-gradient(135deg, var(--brand-600), var(--brand-700));
  box-shadow: 0 12px 24px -16px rgba(31, 111, 67, 0.95);
}
/* 长代码块会把卡片顶破、页面出现横向滚动条 */
.bubble.ai {
  min-width: 0;
  padding: 16px 20px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 4px 16px 16px 16px;
  box-shadow: 0 12px 28px -24px rgba(20, 37, 26, 0.65);
}

/* 思考中的三个点 */
.typing {
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 16px 20px;
}
.typing i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand-500);
  animation: typing-blink 1.2s infinite ease-in-out;
}
.typing i:nth-child(2) {
  animation-delay: 0.18s;
}
.typing i:nth-child(3) {
  animation-delay: 0.36s;
}
@keyframes typing-blink {
  0%,
  80%,
  100% {
    opacity: 0.25;
    transform: translateY(0);
  }
  40% {
    opacity: 1;
    transform: translateY(-3px);
  }
}

/* 空状态 */
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 48px 0 24px;
  text-align: center;
}
.empty-icon {
  width: 64px;
  height: 64px;
  display: grid;
  place-items: center;
  margin-bottom: 8px;
  font-size: 30px;
  border-radius: 20px;
  background: var(--brand-50);
  border: 1px solid var(--brand-100);
}
.empty-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
}
.empty-desc {
  margin-bottom: 14px;
  font-size: 13px;
  color: var(--ink-3);
}

/* ---------- 资料出处 ---------- */
.sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
}
.sources-label {
  font-size: 11.5px;
  letter-spacing: 0.5px;
  color: var(--ink-3);
}
.source-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  padding: 3px 9px;
  overflow: hidden;
  font-size: 11.5px;
  white-space: nowrap;
  text-overflow: ellipsis;
  color: var(--brand-700);
  background: var(--brand-50);
  border: 1px solid var(--brand-100);
  border-radius: 999px;
  cursor: help;
}
.source-chip b {
  font-weight: 600;
  color: var(--brand-600);
}
.source-chip em {
  font-style: normal;
  color: var(--ink-3);
}

/* ---------- AI 回答的排版：必须用 :deep，因为内容是 v-html 塞进来的 ---------- */
.answer {
  font-size: 14.5px;
  line-height: 1.85;
  color: #24352a;
  word-break: break-word;
  white-space: normal;
}
.answer :deep(h1),
.answer :deep(h2),
.answer :deep(h3),
.answer :deep(h4) {
  margin: 20px 0 8px;
  padding-left: 10px;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--brand-900);
  line-height: 1.5;
  border-left: 3px solid var(--brand-500);
}
.answer :deep(h1) {
  font-size: 18px;
}
.answer :deep(h3),
.answer :deep(h4) {
  font-size: 15px;
}
.answer :deep(h1:first-child),
.answer :deep(h2:first-child),
.answer :deep(h3:first-child) {
  margin-top: 0;
}
.answer :deep(p) {
  margin: 8px 0;
}
.answer :deep(ul),
.answer :deep(ol) {
  margin: 8px 0;
  padding-left: 22px;
}
.answer :deep(li) {
  margin: 5px 0;
}
.answer :deep(ul > li)::marker,
.answer :deep(ol > li)::marker {
  color: var(--brand-500);
  font-weight: 600;
}
.answer :deep(strong) {
  color: var(--brand-900);
}
.answer :deep(code) {
  padding: 2px 6px;
  border-radius: 5px;
  background: #eef5f0;
  color: #2a6b41;
  font-size: 13px;
  font-family: Consolas, Monaco, monospace;
}
.answer :deep(pre) {
  margin: 10px 0;
  padding: 12px 14px;
  overflow-x: auto;
  border-radius: 10px;
  background: #17291e;
  color: #e4f0e6;
  font-size: 13px;
  line-height: 1.65;
}
.answer :deep(pre code) {
  padding: 0;
  background: none;
  color: inherit;
}
.answer :deep(blockquote) {
  margin: 10px 0;
  padding: 8px 14px;
  border-left: 3px solid var(--brand-100);
  border-radius: 0 8px 8px 0;
  background: #f5faf6;
  color: #4d6a54;
}
.answer :deep(table) {
  width: 100%;
  margin: 10px 0;
  border-collapse: collapse;
  font-size: 13.5px;
}
.answer :deep(th),
.answer :deep(td) {
  padding: 7px 10px;
  border: 1px solid var(--line);
  text-align: left;
}
.answer :deep(th) {
  background: #f5faf6;
  color: var(--brand-700);
}
.answer :deep(hr) {
  margin: 14px 0;
  border: none;
  border-top: 1px dashed var(--line);
}
.answer :deep(img) {
  max-width: 100%;
  border-radius: 8px;
}
.answer :deep(a) {
  color: var(--brand-600);
  border-bottom: 1px solid var(--brand-100);
}

/* ==========================================================================
   底部输入区
   ========================================================================== */
.input-area {
  flex-shrink: 0;
  padding: 4px 24px 18px;
  background: linear-gradient(180deg, rgba(244, 248, 244, 0), var(--bg) 45%);
}
.composer {
  max-width: 820px;
  margin: 0 auto;
  padding: 12px 14px 10px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 18px;
  box-shadow: var(--shadow-float);
}
.chips {
  display: flex;
  gap: 8px;
  padding-bottom: 10px;
  overflow-x: auto;
  scrollbar-width: none;
}
.chips::-webkit-scrollbar {
  display: none;
}
.chip {
  flex-shrink: 0;
  padding: 6px 12px;
  font-family: inherit;
  font-size: 12.5px;
  color: var(--ink-2);
  cursor: pointer;
  background: #fbfdfb;
  border: 1px solid var(--line);
  border-radius: 999px;
  transition:
    color 0.16s ease,
    border-color 0.16s ease,
    background 0.16s ease;
}
.chip:hover {
  color: var(--brand-700);
  background: var(--brand-50);
  border-color: var(--brand-100);
}

.input-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.composer-input {
  flex: 1;
}
.composer-input :deep(.el-input__wrapper) {
  padding: 0 4px;
  background: transparent;
  box-shadow: none;
}
.composer-input :deep(.el-input__inner) {
  font-size: 14.5px;
}

.icon-btn {
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  font-size: 15px;
  cursor: pointer;
  background: #fff;
  color: var(--ink-2);
  border: 1px solid var(--line);
  border-radius: 12px;
  transition:
    color 0.16s ease,
    border-color 0.16s ease,
    background 0.16s ease,
    filter 0.16s ease;
}
.icon-btn.ghost:hover {
  color: var(--brand-700);
  background: var(--brand-50);
  border-color: var(--brand-100);
}
.icon-btn.send {
  color: #fff;
  border-color: transparent;
  background: linear-gradient(135deg, var(--brand-600), var(--brand-700));
  box-shadow: 0 12px 22px -12px rgba(31, 111, 67, 0.9);
}
.icon-btn.send:hover {
  filter: brightness(1.07);
}
.icon-btn.stop {
  color: #c92a2a;
  background: #fdecec;
  border-color: #f7d4d4;
}

.composer-hint {
  margin-top: 6px;
  text-align: center;
  font-size: 11.5px;
  color: var(--ink-3);
}

/* ==========================================================================
   历史记录抽屉
   ========================================================================== */
.history-drawer :deep(.el-drawer) {
  max-width: 92vw;
}
.history-filter {
  display: flex;
  gap: 8px;
  margin-bottom: 14px;
}
.history-loading {
  min-height: 120px;
}
.history-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.history-item {
  padding: 14px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 12px;
  transition:
    border-color 0.16s ease,
    box-shadow 0.16s ease;
}
.history-item:hover {
  border-color: var(--brand-100);
  box-shadow: var(--shadow-card);
}
.history-head {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
}
.history-time {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--ink-3);
}
.history-shot {
  width: 100%;
  max-height: 180px;
  margin-bottom: 8px;
  border-radius: 10px;
}
.history-question {
  margin-bottom: 4px;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
  word-break: break-word;
}
.history-answer {
  max-height: 220px;
  overflow-y: auto;
  font-size: 13px;
  color: var(--ink-2);
  word-break: break-word;
}
.history-answer :deep(h1),
.history-answer :deep(h2),
.history-answer :deep(h3) {
  margin: 8px 0 4px;
  font-size: 13.5px;
}
.history-answer :deep(p) {
  margin: 4px 0;
}
.history-answer :deep(table) {
  border-collapse: collapse;
  font-size: 12px;
}
.history-answer :deep(th),
.history-answer :deep(td) {
  padding: 3px 6px;
  border: 1px solid var(--line);
}
.history-page {
  justify-content: center;
  margin-top: 6px;
}

/* ==========================================================================
   窄屏适配
   ========================================================================== */
@media (max-width: 760px) {
  .topbar {
    padding: 0 14px;
  }
  .brand-sub,
  .kb-pill {
    display: none;
  }
  .welcome {
    padding: 16px 14px 12px;
  }
  .hero {
    padding: 26px 22px;
  }
  .hero-art {
    display: none;
  }
  .hero-title {
    font-size: 23px;
  }
  .module-grid {
    grid-template-columns: 1fr;
  }
  .section-head {
    margin-top: 20px;
  }
  .chat {
    padding: 12px 14px 4px;
  }
  .scene-dot {
    display: none;
  }
  .bubble {
    max-width: 86%;
  }
  .input-area {
    padding: 4px 12px 12px;
  }
  .shot {
    width: 170px;
    height: 130px;
  }
}
</style>
