-- OI 赛中盲测：比赛内首次 AC 的哇点改为「赛后统一发放」
-- 背景：比赛中靠哇点余额变化可推断是否 AC，等于泄露判题结果。
-- 方案：比赛内首 AC 只登记「待发放」，比赛结束后由定时任务/手动结算统一入账。
-- 幂等：可重复执行。

CREATE TABLE IF NOT EXISTS coin_pending_award (
    id            bigserial PRIMARY KEY,
    user_id       bigint      NOT NULL,
    problem_id    bigint      NOT NULL,
    contest_id    bigint      NOT NULL,
    record_id     bigint,
    amount        integer     NOT NULL DEFAULT 0,
    reason        varchar(255),
    status        varchar(16) NOT NULL DEFAULT 'PENDING', -- PENDING / SETTLED / SKIPPED
    settled_at    timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now()
);

-- 同一场比赛、同一用户、同一题只登记一次（重判不重复）
CREATE UNIQUE INDEX IF NOT EXISTS uq_coin_pending_award
    ON coin_pending_award (contest_id, user_id, problem_id);

-- 结算扫描：按比赛 + 状态
CREATE INDEX IF NOT EXISTS idx_coin_pending_award_status
    ON coin_pending_award (status, contest_id);

COMMENT ON TABLE coin_pending_award IS '比赛内首 AC 的待发放哇点（赛后统一结算）';
