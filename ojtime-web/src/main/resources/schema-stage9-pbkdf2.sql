-- ============================================================
-- OJTime · 阶段9 Hydro 密码哈希兼容 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 为支持从 HydroOJ 迁移来的老账号用原密码登录，
--       users 表新增两个字段：
--         password_salt  VARCHAR(64)  存 Hydro PBKDF2 的 salt（BCrypt 用户为 NULL）
--         hash_type      VARCHAR(16)  密码哈希类型：'bcrypt' | 'hydro'（默认 'bcrypt'）
--       Hydro 哈希算法（hashType='hydro'）为标准 PBKDF2：
--         PBKDF2WithHmacSHA256(password, salt, iterations=100000, keyLength=64字节)
--         取 hex 前 64 字符；salt 为 32 长度字母数字字符串，作为 UTF-8 字符串传入。
-- 幂等: 全部 ADD COLUMN IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage9-pbkdf2.sql
-- ============================================================

-- Hydro 密码盐（仅 hash_type='hydro' 的老账号使用；BCrypt 用户保持 NULL）
ALTER TABLE users ADD COLUMN IF NOT EXISTS password_salt VARCHAR(64);

-- 密码哈希类型：'bcrypt'（自研 OJ 默认，Spring Security BCrypt）| 'hydro'（HydroOJ PBKDF2）
-- 已存在的行统一回填 'bcrypt'（原有数据均为 BCrypt 存储）
ALTER TABLE users ADD COLUMN IF NOT EXISTS hash_type VARCHAR(16) NOT NULL DEFAULT 'bcrypt';
