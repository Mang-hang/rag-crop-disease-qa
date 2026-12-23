<template>
  <div class="eval-page">
    <!-- 顶栏 -->
    <div class="eval-header">
      <div class="header-left">
        <div class="brand-mark">🌾</div>
        <div class="brand-text">
          <span class="title">检索增强对比实验</span>
          <span class="subtitle">纯大模型 vs 大模型 + RAG · 论文实验数据</span>
        </div>
      </div>
      <div class="header-actions">
        <el-button size="small" round plain @click="router.push('/admin/qa')">问答管理</el-button>
        <el-button size="small" round plain @click="router.push('/')">返回问答</el-button>
      </div>
    </div>

    <div class="eval-body">
      <!-- 实验说明与参数 -->
      <el-card shadow="never" class="intro-card">
        <div class="intro">
          <div class="intro-text">
            <p class="intro-title">同一批测试题，两组分别作答</p>
            <p class="intro-desc">
              对照组只用大模型参数化知识作答；实验组挂载病虫害知识库检索。两组模型与温度一致，
              唯一变量是「有没有检索」。回答中出现标准病害名即记为命中。
            </p>
            <p class="intro-tip">
              跑一次要用真实大模型接口，题量越大耗时越长，建议先跑 3 题确认环境正常。
            </p>
          </div>
          <div class="intro-form">
            <span class="form-label">测试题数量</span>
            <el-select v-model="limit" size="small" style="width: 110px" :disabled="running">
              <el-option v-for="n in LIMIT_OPTIONS" :key="n" :label="n + ' 题'" :value="n" />
            </el-select>
            <el-button type="success" size="small" :loading="running" @click="runBatch">
              {{ running ? '实验中…' : '开始实验' }}
            </el-button>
          </div>
        </div>
      </el-card>

      <!-- 汇总指标 -->
      <template v-if="summary">
        <el-row :gutter="14" class="cards">
          <el-col :span="6">
            <el-card shadow="never" class="stat-card">
              <div class="stat-num gray">{{ summary.pureKeywordHitRate }}%</div>
              <div class="stat-label">纯大模型命中率</div>
            </el-card>
          </el-col>
          <el-col :span="6">
            <el-card shadow="never" class="stat-card">
              <div class="stat-num">{{ summary.ragKeywordHitRate }}%</div>
              <div class="stat-label">RAG 命中率</div>
            </el-card>
          </el-col>
          <el-col :span="6">
            <el-card shadow="never" class="stat-card">
              <div class="stat-num blue">{{ summary.retrievalHitRate }}%</div>
              <div class="stat-label">检索命中率</div>
            </el-card>
          </el-col>
          <el-col :span="6">
            <el-card shadow="never" class="stat-card">
              <div class="stat-num orange">{{ summary.avgRagMs }}<em>ms</em></div>
              <div class="stat-label">RAG 平均耗时（纯 LLM {{ summary.avgPureMs }}ms）</div>
            </el-card>
          </el-col>
        </el-row>

        <div class="summary-note">
          共 {{ summary.total }} 题 · 平均每题检索命中片段 {{ summary.avgHitCount }} 条 · 上下文精确率 {{ summary.avgContextPrecision ?? '-' }}%
        </div>
      </template>

      <!-- 逐题明细 -->
      <el-card v-if="rows.length" shadow="never" class="table-card">
        <template #header>
          <div class="table-head">
            <span>逐题对比</span>
            <span class="muted">点击行首箭头可展开两版回答</span>
          </div>
        </template>

        <el-table :data="rows" stripe row-key="index">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="answer-pair">
                <div class="answer-box">
                  <div class="answer-head">
                    <span class="answer-tag gray">纯大模型</span>
                    <span class="muted">{{ row.pureLlm.ms }}ms</span>
                  </div>
                  <div class="answer-body markdown" v-html="renderMarkdown(row.pureLlm.answer)" />
                </div>
                <div class="answer-box">
                  <div class="answer-head">
                    <span class="answer-tag">RAG</span>
                    <span class="muted">{{ row.rag.ms }}ms</span>
                  </div>
                  <div class="answer-body markdown" v-html="renderMarkdown(row.rag.answer)" />

                  <div v-if="row.rag.hits && row.rag.hits.length" class="hit-list">
                    <div class="hit-title">检索到的片段</div>
                    <div v-for="(h, hi) in row.rag.hits" :key="hi" class="hit-item">
                      <b>[{{ Number(hi) + 1 }}]</b>
                      <span class="hit-meta">{{ h.disease || h.source }} · {{ h.section }} · {{ h.score }}</span>
                      <span class="hit-text">{{ h.content }}</span>
                    </div>
                  </div>
                </div>
              </div>
            </template>
          </el-table-column>

          <el-table-column prop="index" label="#" width="50" />
          <el-table-column prop="crop" label="作物" width="80" />
          <el-table-column prop="disease" label="标准答案" width="120" />
          <el-table-column prop="question" label="问题" min-width="260" show-overflow-tooltip />
          <el-table-column label="纯 LLM" width="110" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.pureLlm.keywordHit ? 'success' : 'info'" effect="plain">
                {{ row.pureLlm.keywordHit ? '命中' : '未命中' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="RAG" width="110" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.rag.keywordHit ? 'success' : 'info'" effect="plain">
                {{ row.rag.keywordHit ? '命中' : '未命中' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="检索" width="110" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.rag.retrievalHit ? 'success' : 'danger'" effect="plain">
                {{ row.rag.retrievalHit ? '命中' : '未命中' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="片段数" width="80" align="center">
            <template #default="{ row }">{{ row.rag.hitCount }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <!-- 还没跑过实验时的空态 -->
      <el-empty v-else-if="!running" description="还没有实验数据，选择题量后点「开始实验」" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import request from '../utils/request'

marked.use({ gfm: true, breaks: true })

interface OneSide {
  answer: string
  ms: number
  keywordHit: boolean
}
interface HitItem {
  content?: string
  score?: number
  disease?: string
  source?: string
  section?: string
}
interface RagSide extends OneSide {
  hitCount: number
  retrievalHit: boolean
  hits: HitItem[]
}
interface EvalRow {
  index: number
  question: string
  crop: string
  disease: string
  pureLlm: OneSide
  rag: RagSide
}
interface Summary {
  total: number
  pureKeywordHitRate: number
  ragKeywordHitRate: number
  retrievalHitRate: number
  avgPureMs: number
  avgRagMs: number
  avgHitCount: number
  avgContextPrecision?: number
}

const router = useRouter()

const LIMIT_OPTIONS = [3, 5, 8, 12]
const limit = ref(5)
const running = ref(false)
const summary = ref<Summary | null>(null)
const rows = ref<EvalRow[]>([])

async function runBatch() {
  running.value = true
  summary.value = null
  rows.value = []
  try {
    // 批量实验要连调多次大模型，几十秒到几分钟都正常，这里关掉 60s 的全局超时
    const res = await request.post('/eval/batch', { limit: limit.value }, { timeout: 0 })
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message || '实验失败')
      return
    }
    summary.value = res.data.data.summary
    rows.value = res.data.data.rows
    ElMessage.success('实验完成')
  } catch (e: any) {
    if (e?.response?.status === 403) {
      ElMessage.error('没有管理员权限')
      router.push('/')
    } else if (e?.response?.status !== 401) {
      // 向量库没启用时后端返回 500，统一提示排查方向
      ElMessage.error(e?.response?.data?.message || '实验请求失败，请确认后端已用 milvus profile 启动')
    }
  } finally {
    running.value = false
  }
}

function renderMarkdown(text?: string): string {
  const html = marked.parse(text || '', { async: false }) as string
  return DOMPurify.sanitize(html)
}
</script>

<style scoped>
.eval-page {
  min-height: 100vh;
  background: var(--bg);
}

.eval-header {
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
.header-actions {
  display: flex;
  gap: 8px;
}
.eval-header :deep(.el-button) {
  background: #fff;
  color: var(--ink-2);
  border-color: var(--line);
}
.eval-header :deep(.el-button:hover) {
  color: var(--brand-700);
  border-color: var(--brand-100);
  background: var(--brand-50);
}

.eval-body {
  max-width: 1180px;
  margin: 0 auto;
  padding: 22px 18px 34px;
}

.intro-card {
  border-radius: var(--radius-md);
}
.intro {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
}
.intro-title {
  margin: 0 0 6px;
  font-size: 14.5px;
  font-weight: 700;
  color: var(--ink);
}
.intro-desc {
  margin: 0;
  font-size: 13px;
  color: var(--ink-2);
  line-height: 1.75;
  max-width: 720px;
}
.intro-tip {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--ink-3);
}
.intro-form {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.form-label {
  font-size: 12.5px;
  color: var(--ink-2);
}

.cards {
  margin-top: 14px;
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
.stat-num em {
  font-size: 13px;
  font-style: normal;
  font-weight: 500;
  margin-left: 2px;
}
.stat-num.gray {
  color: #8a939c;
}
.stat-num.blue {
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
.summary-note {
  margin: 10px 2px 0;
  font-size: 12px;
  color: var(--ink-3);
}

.table-card {
  margin-top: 14px;
}
.table-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.muted {
  color: var(--ink-3);
  font-size: 12px;
}

.answer-pair {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
  padding: 6px 12px 12px;
}
.answer-box {
  background: #f7fbf8;
  border: 1px solid var(--line-soft);
  border-radius: 10px;
  padding: 12px 14px;
  min-width: 0;
}
.answer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
.answer-tag {
  font-size: 12px;
  font-weight: 600;
  color: var(--brand-700);
  background: var(--brand-50);
  border-radius: 6px;
  padding: 1px 8px;
}
.answer-tag.gray {
  color: #5c646c;
  background: #eef1f3;
}
.answer-body {
  font-size: 13px;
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

.hit-list {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed var(--line);
}
.hit-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink);
  margin-bottom: 6px;
}
.hit-item {
  font-size: 12px;
  color: var(--ink-3);
  line-height: 1.6;
  margin-bottom: 6px;
  word-break: break-word;
}
.hit-item b {
  color: var(--brand-600);
  margin-right: 4px;
}
.hit-meta {
  color: var(--ink-2);
  margin-right: 6px;
}
.hit-text {
  display: block;
  margin-top: 2px;
}
</style>
