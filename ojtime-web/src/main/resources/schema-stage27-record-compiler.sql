-- ============================================================
-- OJTime · 阶段27 提交记录编译参数（record.std / record.optimize）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 说明: C++ 提交支持「编译标准」与「-O2 开关」两个可调项，异步判题时需从
--       record 行读出，故落库：
--         std      C++ 编译标准（如 c++17），VARCHAR(8)，可空；非 C++ 提交为 NULL
--         optimize 是否开启 -O2，BOOLEAN，可空；非 C++ 提交为 NULL
--
--       取值由提交接口写入：标准经后台允许集合（judge.cpp.allowedStds）校验，
--       optimize 缺省取后台默认（judge.cpp.defaultOptimize）。判题内核据此组装 g++ 命令。
--
-- 幂等: ALTER TABLE ... ADD COLUMN IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage27-record-compiler.sql
-- ============================================================

ALTER TABLE record ADD COLUMN IF NOT EXISTS std      VARCHAR(8);
ALTER TABLE record ADD COLUMN IF NOT EXISTS optimize BOOLEAN;
