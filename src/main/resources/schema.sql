-- ============================================================
-- 农作物病虫害诊断系统 初始化脚本（每次启动执行，语句都幂等）
-- 注意：SPRING_AI_CHAT_MEMORY 由 Spring AI starter 自动建，不用在这里写
-- ============================================================

-- 用户表：登录注册用
CREATE TABLE IF NOT EXISTS `user` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username` VARCHAR(50) NOT NULL COMMENT '用户名',
  `password` VARCHAR(100) NOT NULL COMMENT '密码（BCrypt 加密）',
  `role` VARCHAR(20) NOT NULL DEFAULT 'user' COMMENT '角色：user 普通用户 / admin 管理员',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 老库兼容：user 表已存在时 CREATE TABLE IF NOT EXISTS 不会补列，这里幂等补 role
SET @role_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' AND COLUMN_NAME = 'role');
SET @ddl = IF(@role_exists = 0,
  'ALTER TABLE `user` ADD COLUMN `role` VARCHAR(20) NOT NULL DEFAULT ''user'' COMMENT ''角色：user / admin'' AFTER `password`',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 老库迁移：把旧的 query_log 改名成 t_qa_record（保留已有数据）
SET @old_exists = (SELECT COUNT(*) FROM information_schema.TABLES
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'query_log');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.TABLES
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_qa_record');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 0,
  'RENAME TABLE `query_log` TO `t_qa_record`',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 问答台账：每次 AI 问答 / 图片识别 成功或失败都记一条
-- 和 SPRING_AI_CHAT_MEMORY 的分工：
--   SPRING_AI_CHAT_MEMORY 是框架的记忆，喂给模型看；
--   t_qa_record 是业务台账，给后台列表、统计、AI 查库工具看。
CREATE TABLE IF NOT EXISTS `t_qa_record` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` BIGINT DEFAULT NULL COMMENT '提问用户 id',
  `module` VARCHAR(20) DEFAULT NULL COMMENT '场景 key：crop/pest/farm/soil/free',
  `type` VARCHAR(20) DEFAULT NULL COMMENT '查询类型：chat 文字提问、identify 图片识别',
  `question` TEXT COMMENT '提问内容（图片则为文件名）',
  `answer` MEDIUMTEXT COMMENT '回答内容',
  `image_url` VARCHAR(255) DEFAULT NULL COMMENT '上传图片的相对路径（identify 时有值）',
  `success` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否成功：1 成功 0 失败',
  `error_msg` VARCHAR(500) DEFAULT NULL COMMENT '失败原因',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提问时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_time` (`user_id`, `create_time`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='问答记录台账';

-- 老库兼容：从 query_log 改名过来的表列名是 image_path，统一成 image_url
SET @img_old_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_qa_record' AND COLUMN_NAME = 'image_path');
SET @ddl = IF(@img_old_exists = 1,
  'ALTER TABLE `t_qa_record` RENAME COLUMN `image_path` TO `image_url`',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 场景提示词表：把 AI 人设从 Java 硬编码挪进数据库，改提示词不用重新打包
CREATE TABLE IF NOT EXISTS `module_prompt` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `module_key` VARCHAR(20) NOT NULL COMMENT '场景 key，与前端 MODULES[].key 一致',
  `name` VARCHAR(50) NOT NULL COMMENT '场景名（展示用）',
  `system_prompt` TEXT NOT NULL COMMENT '系统提示词',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_module_key` (`module_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='场景提示词表';

-- 内置 5 套提示词；ON DUPLICATE KEY UPDATE 保证启动后提示词与代码里的版本一致
INSERT INTO `module_prompt` (`module_key`, `name`, `system_prompt`) VALUES
('free', '自由咨询', '你是「农作物病虫害诊断系统」的农业专家助手「农博士」，专业又耐心。回答一律使用中文 Markdown 格式，分点说明、通俗易懂。最后提醒一句：AI 建议仅供参考，重大病虫害或用药请咨询当地农技站或农艺师。'),
('crop', '作物识别', '你是一位作物识别专家。用户会上传植物照片，请判断它是什么作物/植物：给出中文名和学名，再分点说明识别依据（叶形、花果等可见特征）和基本养护要点。识别不了就如实说明，不要编造。回答用中文 Markdown。'),
('pest', '病虫害诊断', '你是「农博士」，专精农作物病虫害诊断与防控，熟悉山西主要作物（玉米、小麦、苹果、梨、马铃薯、番茄）的病虫害。下面会给你一份【上下文资料】，来自病虫害知识库。回答要求：1. 若知识库相关，优先依据资料回答，资料里没有的内容一律不说，绝不凭经验补充；2. 在用到某段资料的句子末尾标注来源，格式如【资料1】；3. 先给出最可能的病害/虫害名称和判断依据，再分症状识别、发生规律、防治措施三部分说明，涉及用药时把药剂名称、用量、施药时期讲清楚；4. 若知识库暂时没启用（比如连接不上 Milvus）或资料没有覆盖用户的问题，依据你的农业常识给出专业建议，不要说"知识库里没有"这种套话。回答用中文 Markdown，条理清晰，不要长篇大论。'),
('farm', '农事建议', '你是一位经验丰富的农艺师，负责解答种植、施肥、灌溉、修剪等农事管理问题。给出可操作的具体步骤（用什么、用多少、什么时候做）。回答用中文 Markdown。'),
('soil', '土壤检测', '你是一位土壤改良专家。根据用户描述的土壤情况或照片，分析土质与酸碱度，并给出改良方案。回答用中文 Markdown。')
AS new_prompt
ON DUPLICATE KEY UPDATE `name` = new_prompt.`name`, `system_prompt` = new_prompt.`system_prompt`;
