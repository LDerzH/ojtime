-- 题目附件（每题可挂多个任意类型附件，供下载）
-- 幂等迁移：可重复执行。
--
-- 说明：附件物理文件独立存于 <storage.root>/attachments/ 下（按 sha256 分片命名），
-- 不依赖 file_object（135 图床会强制重编码且仅收图片，无法承载 zip/pdf/doc 等任意类型），
-- 故本表直接保存 storage_path / mime / size。

CREATE TABLE IF NOT EXISTS problem_attachment (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    problem_id   BIGINT       NOT NULL REFERENCES problem(id),
    filename     VARCHAR(255) NOT NULL,
    ext          VARCHAR(32)  NOT NULL DEFAULT '',
    mime         VARCHAR(128) NOT NULL DEFAULT 'application/octet-stream',
    size_bytes   BIGINT       NOT NULL DEFAULT 0,
    hash         VARCHAR(64),
    storage_path VARCHAR(512) NOT NULL,
    sort         INTEGER      NOT NULL DEFAULT 0,
    uploader_id  BIGINT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_problem_attachment_problem
    ON problem_attachment (problem_id);

-- 若由超级用户（postgres）建表，需转交属主并授权给 ojtime（历史踩坑）。
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ojtime') THEN
        EXECUTE 'ALTER TABLE problem_attachment OWNER TO ojtime';
        EXECUTE 'GRANT ALL PRIVILEGES ON TABLE problem_attachment TO ojtime';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE problem_attachment_id_seq TO ojtime';
    END IF;
EXCEPTION WHEN OTHERS THEN
    -- 已是 ojtime 属主 / 序列名不同等场景：忽略，不阻断迁移
    NULL;
END$$;
