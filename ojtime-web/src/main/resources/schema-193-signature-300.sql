-- 个性签名字段扩容：VARCHAR(140) → VARCHAR(300)（幂等）
-- 原因：后端与前端校验均为 ≤300 字，DB 字段原为 140，导致 140~300 字签名保存时报
--   "value too long for type character varying(140)"。统一为 300。
-- 幂等：先查当前长度，非 300 才改。

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'users'
          AND column_name = 'signature'
          AND character_maximum_length IS NOT NULL
          AND character_maximum_length <> 300
    ) THEN
        ALTER TABLE users ALTER COLUMN signature TYPE VARCHAR(300);
    END IF;
END $$;
