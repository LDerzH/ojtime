-- ============================================================
-- OJTime · 私信支持发送文件 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: pm_message 表新增三个字段，支持发送附件（复用用户文件系统 my_file）：
--         file_id    BIGINT       关联的用户文件 ID（user_file.id）
--         file_name  VARCHAR(255) 文件名快照（展示用，不用联表）
--         file_size  BIGINT       文件大小快照（字节）
-- 幂等: 全部 ADD COLUMN IF NOT EXISTS，可重复执行。
-- ============================================================

-- 关联的用户文件 ID
ALTER TABLE pm_message ADD COLUMN IF NOT EXISTS file_id bigint;

-- 文件名快照
ALTER TABLE pm_message ADD COLUMN IF NOT EXISTS file_name varchar(255);

-- 文件大小快照（字节）
ALTER TABLE pm_message ADD COLUMN IF NOT EXISTS file_size bigint;
