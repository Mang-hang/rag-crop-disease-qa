-- ============================================================
-- 作业二：基于 RAG 与大模型的农作物病虫害智能问答系统 · 数据库设计
-- 迭代一功能：用户注册登录、AI 问答（文字 + 图片）、多场景人设、问答台账、管理员后台
-- 设计覆盖：关系型数据库 3 张表 + 向量库 1 个集合
-- ============================================================

-- ============================================================
-- 一、关系型数据库（MySQL 8.0，InnoDB，utf8mb4）
-- ============================================================

-- ---------- 表 1：user 用户表 ----------
-- 负责：登录注册、角色区分；是 t_qa_record 的外键目标
CREATE TABLE `user` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT  COMMENT '主键',
  `username`     VARCHAR(50)  NOT NULL                 COMMENT '登录用户名，唯一',
  `password`     VARCHAR(100) NOT NULL                 COMMENT 'BCrypt 加密后的密码，约 60 字符',
  `role`         VARCHAR(20)  NOT NULL DEFAULT 'user'   COMMENT '角色：user 普通用户 / admin 管理员',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '注册时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- ---------- 表 2：t_qa_record 问答记录台账 ----------
-- 负责：每次 AI 交互（文字提问 / 图片识别 / 失败）写一条；
--       后台列表展示、用户历史回顾、AI 查库工具的数据源
-- 与 user 为多对一（多条记录属于同一用户）
CREATE TABLE `t_qa_record` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT  COMMENT '主键',
  `user_id`     BIGINT       DEFAULT NULL             COMMENT '提问用户 id，外键指向 user.id；未登录时为 NULL',
  `module`      VARCHAR(20)  DEFAULT NULL             COMMENT '场景 key：free 自由咨询 / crop 作物识别 / pest 病虫害诊断 / farm 农事建议 / soil 土壤检测',
  `type`        VARCHAR(20)  DEFAULT NULL             COMMENT '查询类型：chat 文字提问 / identify 图片识别',
  `question`    TEXT                  NULL             COMMENT '用户提问原文（图片查询时存文件名）',
  `answer`      MEDIUMTEXT            NULL             COMMENT 'AI 返回的 Markdown 回答',
  `image_url`   VARCHAR(255) DEFAULT NULL             COMMENT '上传图片的相对路径，可通过 /files/** 访问',
  `success`     TINYINT(1)   NOT NULL DEFAULT 1       COMMENT '是否成功：1 成功 / 0 失败',
  `error_msg`   VARCHAR(500) DEFAULT NULL             COMMENT '失败原因，成功时为空',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提问时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_time` (`user_id`, `create_time`),           -- 用户查自己历史：WHERE user_id=? ORDER BY create_time DESC
  KEY `idx_create_time` (`create_time`),                    -- 后台按时间范围筛选
  KEY `idx_module` (`module`),                              -- 按场景统计调用量
  KEY `idx_success` (`success`)                             -- 查失败记录排查问题
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='问答记录台账';

-- ---------- 表 3：module_prompt 场景提示词表 ----------
-- 负责：AI 的"人设"系统提示词，改这里不用改 Java 代码；
--       启动时 ON DUPLICATE KEY UPDATE 保证版本一致
CREATE TABLE `module_prompt` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT  COMMENT '主键',
  `module_key`    VARCHAR(20)  NOT NULL                 COMMENT '场景 key，与前端 MODULES[].key 一一对应',
  `name`          VARCHAR(50)  NOT NULL                 COMMENT '场景中文展示名',
  `system_prompt` TEXT         NOT NULL                 COMMENT '系统提示词（人设 + 任务约束）',
  `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_module_key` (`module_key`)                  -- 每个场景唯一
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='场景提示词表';

-- ---------- 内置提示词 ----------
INSERT INTO `module_prompt` (`module_key`, `name`, `system_prompt`) VALUES
('free', '自由咨询',   '你是「农作物病虫害诊断系统」的农业专家助手「农博士」。回答用中文 Markdown。'),
('crop', '作物识别',   '你是作物识别专家，根据用户上传的照片判断作物种类并说明识别依据。'),
('pest', '病虫害诊断', '你是「农博士」，专精山西主要作物（玉米、小麦、苹果、梨、马铃薯、番茄）病虫害诊断。'),
('farm', '农事建议',   '你是经验丰富的农艺师，解答种植、施肥、灌溉、修剪等农事管理问题。'),
('soil', '土壤检测',   '你是土壤改良专家，根据描述或照片分析土质与酸碱度并给出改良方案。')
ON DUPLICATE KEY UPDATE
  `name`          = VALUES(`name`),
  `system_prompt` = VALUES(`system_prompt`);


-- ============================================================
-- 二、Spring AI 自动维护的表（框架自己建，这里仅说明结构）
-- ============================================================
-- SPRING_AI_CHAT_MEMORY：会话记忆表，结构由 Spring AI starter 决定
--   conversation_id VARCHAR(255)  会话唯一 id（userId + moduleKey 拼接）
--   message_type     VARCHAR(50)   user / assistant / system
--   message_content  TEXT          消息正文
--   create_time      DATETIME      写入时间
-- 与 t_qa_record 的分工：
--   本表存"喂给模型看的历史消息"，框架自动读写；
--   t_qa_record 存"业务台账"，给后台/统计/AI查库工具看。


-- ============================================================
-- 三、向量数据库（Milvus 2.x，集合 pest_kb）
-- 存病虫害领域知识片段，RAG 检索增强的召回源
-- ============================================================
-- collection: pest_kb
--   id              BIGINT       主键（自增或雪花 id）
--   crop            VARCHAR(30)  作物名：玉米 / 小麦 / 苹果 / 梨 / 马铃薯 / 番茄
--   disease         VARCHAR(50)  病虫害名：玉米大斑病 / 小麦条锈病 ...
--   section         VARCHAR(30)  段落类型：基本信息 / 症状识别 / 发生规律 / 防治措施 ...
--   source          VARCHAR(100) 原始 Markdown 文件名（可回溯源文档）
--   chunk_index     INT          切分序号（同一文档内）
--   content         TEXT         该片段的文本内容
--   embedding       FLOAT_VECTOR(1024)  DashScope text-embedding-v3 生成的向量
--
-- 索引：AUTOINDEX（Milvus 默认，基于 HNSW 变体）
-- 分区：按 crop 字段分区，检索时可指定作物范围减少召回


-- ============================================================
-- 四、ER 关系说明
-- ============================================================
--
--   user ──1:N──▶ t_qa_record
--   (1 个用户可提交多条问答记录)
--
--   module_prompt 与其它表无外键关联，前端靠 module_key 匹配
--
--   Milvus pest_kb 与关系库无直接外键，靠 crop / disease 等元数据字段对齐语义
