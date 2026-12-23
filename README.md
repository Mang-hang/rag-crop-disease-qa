# 农作物病虫害诊断系统

基于大语言模型与 RAG（检索增强生成）的农作物病虫害诊断问答系统，面向山西主要作物（玉米、小麦、苹果、梨、马铃薯、番茄）。用户可以用文字描述症状，也可以拍照上传，系统结合本地病虫害知识库给出诊断结论、防治方案和资料出处。

## 一、功能概览

| 模块 | 说明 |
| --- | --- |
| 病虫害诊断 | 挂载 RAG 检索的知识库问答，回答末尾附「资料出处」，可溯源到知识库片段 |
| 作物识别 | 上传图片判断作物种类与基本养护要点 |
| 农事建议 | 种植、施肥、灌溉、修剪等管理问题 |
| 土壤检测 | 按描述或照片分析土质并给出改良方案 |
| 自由咨询 | 不限定场景的通用农业问答 |
| 多轮记忆 | 同一场景内保留上下文，刷新/重启不丢；「新对话」可清空当前场景记忆 |
| 图片诊断 | 支持 jpg / png / gif / webp，单张 ≤ 10MB，短边尺寸上限 4096 |
| 问答留痕 | 每次问答/识别都写入 `t_qa_record`，支持历史记录查询 |
| 管理后台 | 问答列表、场景筛选、关键词搜索、趋势与场景分布统计 |
| 对比实验 | 同一批测试题分别跑「纯大模型」与「大模型 + RAG」，输出命中率与耗时，用于论文实验 |

## 二、技术栈

- 后端：Spring Boot 4.1.0 / Java 21 / Spring AI 2.0.1
- 大模型：阿里云百炼 DashScope（OpenAI 兼容接口，`qwen3-vl-plus` 支持图文）
- 向量库：Milvus 2.x + DashScope `text-embedding-v3`（1024 维）
- 数据库：MySQL 8（MyBatis-Plus 3.5.18）
- 认证：内存 Token + BCrypt 密码加密，登录拦截器 + 管理员拦截器
- 前端：Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router
- 文档：springdoc-openapi（`/swagger-ui.html`）

## 三、目录结构

```
xingxicaiji/
├── src/main/java/com/nongda/
│   ├── controller/      # 登录、AI 问答、历史、后台管理、RAG 演示、对比实验
│   ├── service/         # 提示词、问答台账、文件存储、知识库灌库与检索
│   ├── config/          # AI 模型、RAG Advisor、拦截器注册、MyBatis-Plus、Skills
│   ├── interceptor/     # LoginInterceptor / AdminInterceptor
│   ├── tool/            # 挂给模型的工具：查库、高德天气、行情、Skills
│   ├── entity/ mapper/  # 用户、问答台账、场景提示词
│   ├── util/            # Token、图片校验、MIME、Markdown
│   └── common/          # Result、全局异常、业务异常
├── src/main/resources/
│   ├── application.yml          # 主配置（数据库、DashScope、RAG 参数）
│   ├── application-milvus.yml   # Milvus profile（向量库 + pest_kb 集合）
│   ├── schema.sql               # 表结构 + 内置提示词（每次启动幂等执行）
│   ├── kb/                      # 病虫害知识库 Markdown（灌入 Milvus）
│   ├── skills/                  # Skills 技能文件（SKILL.md）
│   └── static/                  # 前端构建产物（由 frontend/dist 同步而来）
├── src/test/java/com/nongda/util/  # 纯工具类单元测试（不依赖外部服务）
├── frontend/                    # Vue 3 前端工程
├── docker-compose.milvus.yml    # 本机起 Milvus 的编排文件（可选）
└── pom.xml
```

## 四、环境准备

1. **JDK 21**、**Maven 3.9+**、**Node.js 22.18+**（前端 `engines` 要求）
2. **MySQL 8**：建库即可，表结构由 `schema.sql` 自动创建

   ```sql
   CREATE DATABASE nongshitong DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_general_ci;
   ```

   数据库账号密码在 `src/main/resources/application-local.yml` 的 `spring.datasource` 中修改（该文件不进版本库）。
3. **Milvus（可选）**：不启动也能运行，只是病虫害场景会降级为普通问答、无资料出处。
   本机可用 `docker compose -f docker-compose.milvus.yml up -d` 启动；远程可用环境变量覆盖地址：

   ```powershell
   $env:MILVUS_HOST="192.168.128.128"; $env:MILVUS_PORT="19530"
   ```
4. **DashScope API Key / 高德 Key**：写在 `src/main/resources/application-local.yml`。
   该文件由 `application.yml` 的 `spring.config.import` 引入，已在 `.gitignore` 中忽略；
   仓库里只有 `application.yml` 的非敏感配置，缺这个文件时启动会提示占位符无法解析。

## 五、启动方式

### 1. 后端

IDEA 中直接运行 `XingxicaijiApplication`，Program arguments 加：

```
--spring.profiles.active=milvus
```

或命令行：

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=milvus"
```

- 端口：`8080`
- 不加 `milvus` profile 时为默认模式：不连接 Milvus，启动更快，但病虫害场景没有检索增强。
- 启动日志出现 `pest_kb` 灌库信息即表示知识库就绪。

### 2. 前端（开发模式）

```powershell
cd frontend
npm install
npm run dev
```

访问 `http://localhost:5173`，`/api` 与 `/files` 已代理到 `http://localhost:8080`。

### 3. 前端（打包进后端）

```powershell
cd frontend
npm run build
```

构建产物在 `frontend/dist`，需要同步到后端两处静态目录（后端在 IDEA 里启动时读的是 `target/classes/static`）：

```powershell
robocopy "frontend\dist" "src\main\resources\static" /MIR
robocopy "frontend\dist" "target\classes\static" /MIR
```

之后访问 `http://localhost:8080` 即为完整页面。

## 六、接口清单

| 方法 | 路径 | 说明 | 权限 |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | 注册 | 公开 |
| POST | `/api/auth/login` | 登录，返回 token | 公开 |
| POST | `/api/auth/logout` | 退出，作废 token | 登录 |
| POST | `/api/ai/chat` | 文字提问，返回 `{answer, sources}` | 登录 |
| POST | `/api/ai/chat/stream` | 流式提问（SSE，先 `sources` 后 `message` 帧） | 登录 |
| POST | `/api/ai/identify` | 图片识别/诊断（multipart） | 登录 |
| POST | `/api/ai/memory/clear` | 清空当前场景记忆 | 登录 |
| GET | `/api/ai/rag/info` | 向量库状态与集合信息 | 登录 |
| POST | `/api/ai/rag/search` | 只检索不生成，返回命中片段 | 登录 |
| GET | `/api/history` | 我的提问历史（分页 + 场景筛选） | 登录 |
| GET | `/api/knowledge/status` | 知识库状态 | 登录 |
| GET | `/api/knowledge/search` | 知识库检索 | 登录 |
| GET | `/api/admin/qa/page` | 问答列表（分页/场景/关键词） | 管理员 |
| GET | `/api/admin/qa/{id}` | 问答详情 | 管理员 |
| GET | `/api/admin/qa/stats` | 统计数据 | 管理员 |
| POST | `/api/admin/knowledge/ingest` | 历史问答灌入 `agri_knowledge` | 管理员 |
| POST | `/api/admin/knowledge/reload` | 删集合重灌病虫害知识库 `pest_kb` | 管理员 |
| GET | `/api/eval/questions` | 内置对比实验测试集 | 管理员 |
| POST | `/api/eval/compare` | 单题对比（纯 LLM / RAG） | 管理员 |
| POST | `/api/eval/batch` | 批量实验，返回逐题明细与汇总 | 管理员 |
| GET | `/api/health` | 健康检查 | 公开 |

接口文档：`http://localhost:8080/swagger-ui.html`

## 七、RAG 知识库与对比实验

### 知识库

- 文件位置：`src/main/resources/kb/*.md`
- 规模：6 种作物（玉米、小麦、苹果、梨、马铃薯、番茄）、62 种病虫害，共 300 条知识片段
- 解析规则：`# 病害名`、`## 小节（症状识别/发生规律/防治措施/监测与预警/与相近病害区分）`，按小节切块后写入 Milvus 集合 `pest_kb`；空小节自动跳过
- 修改知识库后调用 `POST /api/admin/knowledge/reload`（管理员）即可删库重灌，不用手动去 Attu 删集合
- 检索参数在 `app.rag`：`top-k`（默认 6）、`similarity-threshold`（默认 0.3）、`candidate-multiplier`（默认 3）、`multi-query`
- 重排策略：先取 `top-k × 3` 个候选，去重后按病害聚簇（第一名病害 3 段、第二名 2 段、其余 1 段），再按问题意图给「防治措施 / 症状识别 / 发生规律」加权

### 对比实验（论文第 5 章）

1. 用管理员账号登录，首页顶栏进入「对比实验」（路由 `/eval`）
2. 选择题量后点「开始实验」，等待返回
3. 页面展示四项指标：
   - **纯 LLM 命中率**：回答中出现标准病害名的比例
   - **RAG 命中率**：挂载检索后回答命中标准病害名的比例
   - **检索命中率**：检索片段本身是否包含标准病害名，反映向量库召回质量
   - **上下文精确率**：召回片段中属于标准病害的片段占比，反映重排后的上下文纯度
4. 展开任一题可对比两版回答，RAG 一侧还会列出命中的知识库片段

两组使用同一模型、同一 temperature，唯一变量是「是否挂 RAG」，避免实验结论被模型差异干扰。

## 八、测试

```powershell
mvn test
```

当前覆盖 `TokenUtil`、`MimeUtil`、`ImageValidator` 三个纯工具类，不启动 Spring 容器，因此不需要 MySQL / Milvus / 网络。

## 九、内置账号与权限

- 管理员：注册后在 `user` 表把该账号 `role` 改为 `admin`，重新登录即可看到「问答管理」「对比实验」入口
- 普通用户只能访问问答、历史记录
- 前端路由守卫只做体验层拦截，真正的权限校验在后端 `AdminInterceptor`

## 十、已知限制

- Token 存在内存中，后端重启后需要重新登录；多实例部署需换 Redis/JWT
- AI 接口限流是单机内存固定窗口（默认 `app.rate-limit.per-minute=20`），多实例部署需换成 Redis 计数
- 会话记忆存 MySQL 的 `SPRING_AI_CHAT_MEMORY` 表，未做定期清理
- 未启用 Milvus 时，病虫害场景自动降级为普通问答，不返回资料出处
- 对比实验串行调用大模型，题量越大耗时越长，接口默认只跑 5 题
- 上传图片落盘到本地 `uploads/`，未做云存储
- 高德 Key 未配置时，天气/区域类工具返回提示信息，不影响核心问答
