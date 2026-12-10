-- =============================================================================
-- OJTime · P3-B「AI 剩余功能」迁移（幂等；可重复执行）
--   方案：训练模块-方案v2-落地优先.md §11（AI 参与设计）、需求 §11 / §11.3
--   内容：
--     1) plan_node / plan_instance_node 增加 external_url（EXTERNAL 节点类型）
--     2) 新表 problem_variant（变体题流水线：生成 → 对拍 → 老师审核）
--   回滚：
--     ALTER TABLE plan_node DROP COLUMN IF EXISTS external_url;
--     ALTER TABLE plan_instance_node DROP COLUMN IF EXISTS external_url;
--     DROP TABLE IF EXISTS problem_variant;
-- =============================================================================

-- ---------------- 1) EXTERNAL 节点：外部题面链接 ----------------

ALTER TABLE plan_node ADD COLUMN IF NOT EXISTS external_url VARCHAR(1024);
COMMENT ON COLUMN plan_node.external_url IS 'EXTERNAL 节点的外部题面链接（方案 §11/需求 §4）';

ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS external_url VARCHAR(1024);
COMMENT ON COLUMN plan_instance_node.external_url IS 'EXTERNAL 节点的外部题面链接（下发快照）';

-- ---------------- 2) 变体题（problem_variant） ----------------

CREATE TABLE IF NOT EXISTS problem_variant (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_problem_id bigint,
    ai_task_id        bigint,
    title             varchar(255),
    statement         text,
    std_code          text,
    brute_code        text,
    gen_code          text,
    language          varchar(16) DEFAULT 'cpp',
    origin            varchar(16) NOT NULL DEFAULT 'MANUAL',   -- AI / MANUAL
    verify_status     varchar(16) NOT NULL DEFAULT 'PENDING',  -- PENDING/RUNNING/PASSED/FAILED
    verify_detail     text,
    verify_cases      integer,
    status            varchar(16) NOT NULL DEFAULT 'DRAFT',    -- DRAFT/APPROVED/REJECTED
    problem_id        bigint,
    created_by        bigint,
    reviewed_by       bigint,
    reviewed_at       timestamptz,
    deleted           boolean NOT NULL DEFAULT false,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_problem_variant_source ON problem_variant (source_problem_id, deleted);
CREATE INDEX IF NOT EXISTS idx_problem_variant_status ON problem_variant (status, verify_status);

COMMENT ON TABLE problem_variant IS '变体题（AI/手工生成 → 自动对拍 → 老师审核；方案 §11.3）';
