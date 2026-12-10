-- 阶段183：比赛详情「创建人链接 + 参赛人管理（管理 Tab）」
-- 1) contest_participant 增加 ranked 列（是否计入榜单；默认 true）
-- 2) 新增 contest_excluded_user（被踢出比赛的排除名单）
-- 幂等：可重复执行。

ALTER TABLE contest_participant
    ADD COLUMN IF NOT EXISTS ranked BOOLEAN NOT NULL DEFAULT true;

CREATE TABLE IF NOT EXISTS contest_excluded_user (
    contest_id BIGINT      NOT NULL REFERENCES contest(id),
    user_id    BIGINT      NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (contest_id, user_id)
);

-- 归属应用连接角色（应用以 ojtime 身份连接；否则新表会因属主为 postgres 而 permission denied）
ALTER TABLE contest_excluded_user OWNER TO ojtime;
GRANT ALL ON contest_excluded_user TO ojtime;
