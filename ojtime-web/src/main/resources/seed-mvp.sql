-- ============================================================
-- OJTime · 阶段2 最小评测闭环 · A+B 种子数据（幂等）
-- 可重复执行：全部 ON CONFLICT 幂等，不会破坏已存在的提交记录。
-- ============================================================

-- 1) 种子用户（阶段3：账号体系）
--    开发种子账号，密码均为：Ojtime@Dev123 （生产上线前必须修改！）
--    permission: 0=学生 10=教师 100=管理员；status: 0=正常 1=禁用
--    密码已用 BCrypt 加密存储（同一明文密码，三次分别生成独立 salt）
INSERT INTO users(username, password_hash, realname, permission, status)
VALUES
  ('admin',   '$2b$10$RPRuK6UPubSc.43f2p2MuOrTEQLpMOMg35WbCpWHAg5d/0.KsKkRK', '管理员', 100, 0),
  ('teacher', '$2b$10$RAJLRoiUM0Gm.0XwzsgDBek8CAtaLboPhP15Lq3BfAhwCUCAXaz0S', '教师',    10, 0),
  ('student', '$2b$10$CBQMD39fDcf179DQ6HN.GuJLmqVfhdz0W2WtR1yQxktK/Tkc96QBu', '学生',     0, 0)
ON CONFLICT (username) DO UPDATE SET
    password_hash = EXCLUDED.password_hash,
    realname      = EXCLUDED.realname,
    permission    = EXCLUDED.permission,
    status        = EXCLUDED.status;

-- 3) 题目 1000 A+B
INSERT INTO problem(pid, title, difficulty, time_ms, memory_kb, type, content, is_public, deleted)
VALUES (
    '1000',
    'A+B',
    1,
    1000,
    262144,
    'normal',
    $content$
# A+B 问题

## 题目描述
输入两个整数 a 和 b，输出它们的和。

## 输入格式
一行两个整数 a 和 b，以空格分隔。

## 输出格式
一个整数，表示 a + b 的和。

## 样例
输入：`3 5`
输出：`8`

## 数据范围
|a|, |b| <= 10^9
$content$,
    true,
    false
)
ON CONFLICT (pid) DO UPDATE
    SET title      = EXCLUDED.title,
        difficulty = EXCLUDED.difficulty,
        time_ms    = EXCLUDED.time_ms,
        memory_kb  = EXCLUDED.memory_kb,
        type       = EXCLUDED.type,
        content    = EXCLUDED.content,
        updated_at = now();

-- 4) 测试数据包：3 组测试点，diff 比对，storage 相对路径 problems/1000/data
INSERT INTO problem_data(problem_id, version, case_count, checker_type, storage_path)
VALUES (
    (SELECT id FROM problem WHERE pid = '1000'),
    1,
    3,
    'diff',
    'problems/1000/data'
)
ON CONFLICT (problem_id, version) DO UPDATE
    SET case_count   = EXCLUDED.case_count,
        checker_type = EXCLUDED.checker_type,
        storage_path = EXCLUDED.storage_path;
