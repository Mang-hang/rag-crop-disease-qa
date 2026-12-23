# 作业二 · 数据库设计说明

**项目**：基于 RAG 与大模型的农作物病虫害智能问答系统
**迭代一功能**：用户注册登录、AI 问答（文字 + 图片识别）、多场景人设、问答台账、管理员后台
**数据库**：MySQL 8.0（业务数据）+ Milvus 2.x（向量检索）

---

## 一、主要的表 / 集合

| 存储层 | 名称 | 职责 |
| --- | --- | --- |
| MySQL | `user` | 用户账号、角色 |
| MySQL | `t_qa_record` | 每次 AI 交互的业务台账 |
| MySQL | `module_prompt` | 5 个场景的 AI 人设提示词 |
| MySQL | `SPRING_AI_CHAT_MEMORY` | 会话记忆，Spring AI starter 自动建 |
| Milvus | `pest_kb` | 病虫害知识片段向量索引，256 条 |

---

## 二、核心字段（长度 + 类型）

### 表 1 · `user` 用户表

| 字段 | 类型 | 长度 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| id | BIGINT | 8 字节 | PK, AUTO_INCREMENT | 主键 |
| username | VARCHAR | 50 | NOT NULL, UNIQUE | 登录名 |
| password | VARCHAR | 100 | NOT NULL | BCrypt 哈希，固定 60 字符 |
| role | VARCHAR | 20 | DEFAULT 'user' | user / admin |
| create_time | DATETIME | - | DEFAULT CURRENT_TIMESTAMP | 注册时间 |

### 表 2 · `t_qa_record` 问答台账

| 字段 | 类型 | 长度 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| id | BIGINT | 8 字节 | PK, AUTO_INCREMENT | 主键 |
| user_id | BIGINT | 8 字节 | NULL | 外键指向 user.id，未登录为 NULL |
| module | VARCHAR | 20 | NULL | free / crop / pest / farm / soil |
| type | VARCHAR | 20 | NULL | chat / identify |
| question | TEXT | 65 KB | NULL | 用户提问原文 |
| answer | MEDIUMTEXT | 16 MB | NULL | AI Markdown 回答 |
| image_url | VARCHAR | 255 | NULL | 上传图片相对路径 |
| success | TINYINT | 1 字节 | NOT NULL DEFAULT 1 | 1 成功 / 0 失败 |
| error_msg | VARCHAR | 500 | NULL | 失败原因 |
| create_time | DATETIME | - | DEFAULT CURRENT_TIMESTAMP | 提问时间 |

### 表 3 · `module_prompt` 场景提示词

| 字段 | 类型 | 长度 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| id | BIGINT | 8 字节 | PK, AUTO_INCREMENT | 主键 |
| module_key | VARCHAR | 20 | NOT NULL, UNIQUE | 场景 key |
| name | VARCHAR | 50 | NOT NULL | 展示名 |
| system_prompt | TEXT | 65 KB | NOT NULL | 系统提示词 |
| update_time | DATETIME | - | ON UPDATE CURRENT_TIMESTAMP | 自动刷新 |

### 集合 · Milvus `pest_kb` 向量库

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT | 主键 |
| crop | VARCHAR(30) | 作物名 |
| disease | VARCHAR(50) | 病虫害名 |
| section | VARCHAR(30) | 基本信息 / 症状识别 / 发生规律 / 防治措施 |
| source | VARCHAR(100) | 源 Markdown 文件名 |
| chunk_index | INT | 文档内切分序号 |
| content | TEXT | 片段文本 |
| embedding | FLOAT_VECTOR(1024) | DashScope text-embedding-v3 向量 |

---

## 三、表关系

```
┌──────────┐      ┌───────────────────┐
│   user   │ 1──N │   t_qa_record     │
└──────────┘      └───────────────────┘
                            │
                            │ module_key (逻辑匹配，无外键)
                            ▼
                   ┌───────────────────┐
                   │  module_prompt    │
                   └───────────────────┘

         ┌──────────────────────┐
         │  Milvus pest_kb      │  ← 独立向量库，crop/disease 元数据语义对齐
         │  256 条知识片段       │
         └──────────────────────┘
```

- **user → t_qa_record 是多对一**：一个用户可提交多条问答；user_id 允许 NULL（未登录场景）
- **module_prompt 无外键**：前端按 module_key 匹配，启动时 ON DUPLICATE KEY UPDATE 保证版本一致
- **Milvus 与关系库无外键**：靠 crop / disease 等元数据字段做语义层对齐

---

## 四、索引

### `user` 表

| 索引名 | 字段 | 类型 | 用途 |
| --- | --- | --- | --- |
| PRIMARY | id | 主键 | 主键查找 |
| uk_username | username | UNIQUE | 登录查询，防止重复注册 |

### `t_qa_record` 表

| 索引名 | 字段 | 类型 | 用途 |
| --- | --- | --- | --- |
| PRIMARY | id | 主键 | 主键查找 |
| idx_user_time | (user_id, create_time) | 普通 | 用户查自己的历史记录（WHERE user_id=? ORDER BY create_time DESC） |
| idx_create_time | create_time | 普通 | 后台按时间范围筛选 |
| idx_module | module | 普通 | 按场景统计调用量 |
| idx_success | success | 普通 | 查失败记录排查问题 |

> 说明：t_qa_record 是"写多读少"的台账表，加太多写入时索引维护开销大，这里只保留 4 个覆盖核心查询场景的普通索引。

### `module_prompt` 表

| 索引名 | 字段 | 类型 | 用途 |
| --- | --- | --- | --- |
| PRIMARY | id | 主键 | 主键查找 |
| uk_module_key | module_key | UNIQUE | 按场景 key 精准匹配，启动时 upsert |

### Milvus `pest_kb`

| 索引名 | 字段 | 类型 | 用途 |
| --- | --- | --- | --- |
| AUTOINDEX | embedding | HNSW | 向量 ANN 检索（top-k=6、相似度阈值 0.3） |
| 分区 | crop | 逻辑分区 | 检索时可按作物限定范围，减少召回 |

---

## 五、设计决策说明（老师可能会问）

**Q1：为什么 t_qa_record 的 answer 用 MEDIUMTEXT 而不是 TEXT？**
A：RAG 返回的 Markdown 回答带大量资料引用和分点说明，实测最长一条接近 30 KB；TEXT 上限 65 KB 够但留些余量，MEDIUMTEXT 上限 16 MB 完全够用，写入开销与 TEXT 相当。

**Q2：为什么 user_id 允许 NULL？**
A：未登录时也可以提问（后端拦截器放行未登录用户到 AI 接口），此时 user_id 为 NULL，台账仍会记一条，只是查不到提问人。

**Q3：为什么 Milvus 的 embedding 维度是 1024？**
A：DashScope `text-embedding-v3` 模型输出固定 1024 维；之前试过 768 维的 `bge-m3`，召回效果比 1024 维差一截。

**Q4：为什么 Spring AI 的会话记忆表不在 schema.sql 里建？**
A：`SPRING_AI_CHAT_MEMORY` 是框架（`spring-ai-starter`）自动创建的，字段结构由框架版本决定，手动建反而会和框架冲突。业务层只关心 `t_qa_record`。
