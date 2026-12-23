<template>
  <div class="admin-page">
    <!-- 顶栏 -->
    <div class="admin-header">
      <div class="header-left">
        <div class="brand-mark">🌾</div>
        <div class="brand-text">
          <span class="title">问答管理后台</span>
          <span class="subtitle">农作物病虫害诊断系统 · 数据看板</span>
        </div>
      </div>
      <el-button size="small" round plain @click="router.push('/')">返回问答</el-button>
    </div>

    <div class="admin-body">
      <!-- ===== 统计卡片 ===== -->
      <el-row :gutter="14" class="cards">
        <el-col :span="8">
          <el-card shadow="never" class="stat-card">
            <div class="stat-num">{{ stats.total }}</div>
            <div class="stat-label">累计问答条数</div>
          </el-card>
        </el-col>
        <el-col :span="8">
          <el-card shadow="never" class="stat-card">
            <div class="stat-num green">{{ stats.today }}</div>
            <div class="stat-label">今天提问次数</div>
          </el-card>
        </el-col>
        <el-col :span="8">
          <el-card shadow="never" class="stat-card">
            <div class="stat-num orange">{{ stats.imageCount }}</div>
            <div class="stat-label">图片提问条数</div>
          </el-card>
        </el-col>
      </el-row>

      <!-- ===== 两张分布图（纯 CSS 柱状条，不额外引图表库） ===== -->
      <el-row :gutter="14" class="charts">
        <el-col :span="12">
          <el-card shadow="never">
            <template #header>最近 7 天提问趋势</template>
            <el-empty v-if="stats.byDay.length === 0" description="暂无数据" :image-size="60" />
            <div v-else class="bars">
              <div v-for="item in stats.byDay" :key="item.d" class="bar-row">
                <span class="bar-label">{{ item.d.slice(5) }}</span>
                <div class="bar-track">
                  <div class="bar-fill" :style="{ width: percent(item.cnt, dayMax) }" />
                </div>
                <span class="bar-value">{{ item.cnt }}</span>
              </div>
            </div>
          </el-card>
        </el-col>

        <el-col :span="12">
          <el-card shadow="never">
            <template #header>场景分布</template>
            <el-empty v-if="stats.byModule.length === 0" description="暂无数据" :image-size="60" />
            <div v-else class="bars">
              <div v-for="item in stats.byModule" :key="item.module" class="bar-row">
                <span class="bar-label">{{ moduleName(item.module) }}</span>
                <div class="bar-track">
                  <div class="bar-fill blue" :style="{ width: percent(item.cnt, moduleMax) }" />
                </div>
                <span class="bar-value">{{ item.cnt }}</span>
              </div>
            </div>
          </el-card>
        </el-col>
      </el-row>

      <!-- 活跃用户 Top10 -->
      <el-card shadow="never" class="top-users">
        <template #header>活跃用户 Top10</template>
        <el-empty v-if="stats.topUsers.length === 0" description="暂无数据" :image-size="60" />
        <div v-else class="user-chips">
          <el-tag v-for="u in stats.topUsers" :key="u.userId" effect="plain" round class="user-chip">
            {{ u.username }} · {{ u.count }} 次
          </el-tag>
        </div>
      </el-card>

      <!-- ===== 问答列表 ===== -->
      <el-card shadow="never" class="table-card">
        <template #header>
          <div class="table-head">
            <span>问答列表</span>
            <div class="filters">
              <el-select v-model="module" placeholder="全部场景" clearable size="small" style="width: 130px">
                <el-option v-for="m in MODULE_OPTIONS" :key="m.key" :label="m.name" :value="m.key" />
              </el-select>
              <el-input
                v-model="keyword"
                placeholder="搜问题关键词"
                clearable
                size="small"
                style="width: 180px"
                @keyup.enter="search"
              />
              <el-button type="success" size="small" @click="search">查询</el-button>
            </div>
          </div>
        </template>

        <el-table :data="records" v-loading="loading" stripe>
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="username" label="用户" width="110">
            <template #default="{ row }">{{ row.username || ('用户' + row.userId) }}</template>
          </el-table-column>
          <el-table-column label="场景" width="110">
            <template #default="{ row }">
              <el-tag size="small" effect="plain">{{ moduleName(row.module) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="typeTagType(row.type)">{{ typeLabel(row.type) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="question" label="问题" min-width="220" show-overflow-tooltip />
          <el-table-column label="图片" width="80">
            <template #default="{ row }">
              <el-image
                v-if="row.imageUrl"
                :src="'/files/' + row.imageUrl"
                :preview-src-list="['/files/' + row.imageUrl]"
                preview-teleported
                fit="cover"
                class="thumb"
              />
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="时间" width="165">
            <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button size="small" link type="primary" @click="openDetail(row.id)">详情</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          class="pager"
          layout="total, prev, pager, next"
          background
          :total="total"
          :page-size="size"
          :current-page="page"
          @current-change="loadPage"
        />
      </el-card>
    </div>

    <!-- ===== 详情抽屉 ===== -->
    <el-drawer v-model="detailVisible" title="问答详情" size="560px">
      <div v-if="detail" class="detail">
        <div class="detail-meta">
          <el-tag size="small" effect="plain">{{ moduleName(detail.module) }}</el-tag>
          <el-tag size="small" :type="typeTagType(detail.type)">{{ typeLabel(detail.type) }}</el-tag>
          <span class="muted">{{ detail.username || ('用户' + detail.userId) }}</span>
          <span class="muted">{{ formatTime(detail.createTime) }}</span>
        </div>

        <el-image
          v-if="detail.imageUrl"
          :src="'/files/' + detail.imageUrl"
          :preview-src-list="['/files/' + detail.imageUrl]"
          preview-teleported
          fit="cover"
          class="detail-image"
        />

        <div class="detail-block">
          <div class="block-title">提问</div>
          <div class="block-body">{{ detail.question }}</div>
        </div>

        <div class="detail-block">
          <div class="block-title">回答</div>
          <!-- 回答是 Markdown，经 DOMPurify 消毒后再渲染，防止模型输出里的脚本执行 -->
          <div class="block-body markdown" v-html="renderMarkdown(detail.answer)" />
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import request from '../utils/request'

marked.use({ gfm: true, breaks: true })

interface DayCount {
  d: string
  cnt: number
}
interface ModuleCount {
  module: string
  cnt: number
}
interface TopUser {
  userId: number
  username: string
  count: number
}
interface Stats {
  total: number
  today: number
  imageCount: number
  byDay: DayCount[]
  byModule: ModuleCount[]
  topUsers: TopUser[]
}
interface QaRecord {
  id: number
  userId: number
  username: string | null
  module: string
  type: string
  question: string
  answer: string
  imageUrl: string | null
  success: boolean
  createTime: string
}

const router = useRouter()

const MODULE_OPTIONS = [
  { key: 'pest', name: '病虫害诊断' },
  { key: 'crop', name: '作物识别' },
  { key: 'farm', name: '农事建议' },
  { key: 'soil', name: '土壤检测' },
  { key: 'free', name: '自由咨询' },
]

// ===== 统计 =====
const stats = ref<Stats>({
  total: 0,
  today: 0,
  imageCount: 0,
  byDay: [],
  byModule: [],
  topUsers: [],
})
const dayMax = computed(() => Math.max(1, ...stats.value.byDay.map((x) => Number(x.cnt))))
const moduleMax = computed(() => Math.max(1, ...stats.value.byModule.map((x) => Number(x.cnt))))

// ===== 列表 =====
const records = ref<QaRecord[]>([])
const total = ref(0)
const page = ref(1)
const size = 10
const module = ref('')
const keyword = ref('')
const loading = ref(false)

// ===== 详情 =====
const detailVisible = ref(false)
const detail = ref<QaRecord | null>(null)

onMounted(() => {
  loadStats()
  loadPage(1)
})

async function loadStats() {
  try {
    const res = await request.get('/admin/qa/stats')
    if (res.data.code === 200) {
      stats.value = res.data.data
    }
  } catch (e: any) {
    if (e?.response?.status === 403) {
      ElMessage.error('没有管理员权限')
      router.push('/')
    }
  }
}

async function loadPage(p: number) {
  loading.value = true
  page.value = p
  try {
    const res = await request.get('/admin/qa/page', {
      params: {
        page: p,
        size,
        module: module.value || undefined,
        keyword: keyword.value || undefined,
      },
    })
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message)
      return
    }
    records.value = res.data.data.records
    total.value = Number(res.data.data.total)
  } catch (e: any) {
    if (e?.response?.status === 403) {
      ElMessage.error('没有管理员权限')
      router.push('/')
    } else if (e?.response?.status !== 401) {
      ElMessage.error('列表加载失败')
    }
  } finally {
    loading.value = false
  }
}

function search() {
  loadPage(1)
}

async function openDetail(id: number) {
  try {
    const res = await request.get('/admin/qa/' + id)
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message)
      return
    }
    detail.value = res.data.data
    detailVisible.value = true
  } catch (e: any) {
    if (e?.response?.status !== 401 && e?.response?.status !== 403) {
      ElMessage.error('详情加载失败')
    }
  }
}

// ===== 展示辅助 =====
function percent(value: number, max: number): string {
  // 至少留 4% 宽度，数量为 1 时也能看见
  return Math.max(4, (Number(value) / max) * 100) + '%'
}

function moduleName(key: string): string {
  // 老记录里的 corn / ocr 场景已下线，归到病虫害诊断
  if (key === 'corn' || key === 'ocr') return '病虫害诊断'
  return MODULE_OPTIONS.find((m) => m.key === key)?.name || key
}

function typeLabel(type: string): string {
  return type === 'chat' ? '提问' : '识别'
}

function typeTagType(type: string): 'primary' | 'success' {
  return type === 'chat' ? 'primary' : 'success'
}

/** 后端返回 2026-11-10T09:13:48，这里换成 2026-11-10 09:13:48 更好看 */
function formatTime(t: string): string {
  return t ? t.replace('T', ' ').slice(0, 19) : '—'
}

function renderMarkdown(text?: string): string {
  const html = marked.parse(text || '', { async: false }) as string
  return DOMPurify.sanitize(html)
}
</script>

<style scoped>
.admin-page {
  min-height: 100vh;
  background: var(--bg);
}

.admin-header {
  height: 64px;
  padding: 0 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--line);
  position: sticky;
  top: 0;
  z-index: 10;
}
.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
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
}
.title {
  font-size: 15.5px;
  font-weight: 700;
  color: var(--ink);
}
.subtitle {
  font-size: 10px;
  letter-spacing: 1.2px;
  color: var(--ink-3);
}
.admin-header :deep(.el-button) {
  background: #fff;
  color: var(--ink-2);
  border-color: var(--line);
}
.admin-header :deep(.el-button:hover) {
  color: var(--brand-700);
  border-color: var(--brand-100);
  background: var(--brand-50);
}

.admin-body {
  max-width: 1180px;
  margin: 0 auto;
  padding: 22px 18px 34px;
}

.cards {
  margin-bottom: 4px;
}
.stat-card {
  text-align: center;
  border-radius: var(--radius-md);
}
.stat-card :deep(.el-card__body) {
  padding: 20px 16px;
}
.stat-num {
  font-size: 30px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: var(--brand-600);
}
.stat-num.green {
  color: #2f6b9e;
}
.stat-num.orange {
  color: var(--wheat);
}
.stat-label {
  margin-top: 4px;
  font-size: 12.5px;
  color: var(--ink-3);
}

.charts {
  margin-top: 14px;
}
.top-users {
  margin-top: 14px;
}
.user-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.user-chip {
  margin: 0;
}

.bars {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.bar-label {
  width: 72px;
  font-size: 12px;
  color: var(--ink-2);
  flex-shrink: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.bar-track {
  flex: 1;
  height: 12px;
  background: var(--line-soft);
  border-radius: 6px;
  overflow: hidden;
}
.bar-fill {
  height: 100%;
  border-radius: 6px;
  background: linear-gradient(90deg, var(--brand-500), var(--brand-700));
  transition: width 0.4s;
}
.bar-fill.blue {
  background: linear-gradient(90deg, #7aa7c9, #2f6b9e);
}
.bar-value {
  width: 36px;
  text-align: right;
  font-size: 12px;
  color: var(--ink-2);
}

.table-card {
  margin-top: 14px;
}
.table-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.filters {
  display: flex;
  gap: 8px;
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
.thumb {
  width: 38px;
  height: 38px;
  border-radius: 6px;
}
.muted {
  color: var(--ink-3);
  font-size: 12px;
}

.detail-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.detail-image {
  width: 100%;
  max-height: 260px;
  border-radius: 8px;
  margin-bottom: 14px;
}
.detail-block {
  margin-bottom: 18px;
}
.block-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
  margin-bottom: 6px;
}
.block-body {
  background: #f7fbf8;
  border: 1px solid var(--line-soft);
  border-radius: 10px;
  padding: 12px 14px;
  font-size: 13.5px;
  color: var(--ink-2);
  line-height: 1.75;
  word-break: break-word;
}
.markdown :deep(p) {
  margin: 0 0 8px;
}
.markdown :deep(ul),
.markdown :deep(ol) {
  padding-left: 20px;
  margin: 0 0 8px;
}
</style>
