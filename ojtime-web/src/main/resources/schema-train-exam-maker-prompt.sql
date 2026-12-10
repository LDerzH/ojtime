-- 174：阶段考试题量不足时的建题 AI 提示词（幂等，PG16）
-- 在 train_exam 表增加 maker_prompt 字段，存题量不足时自动生成的、可直接复制给 AI 造题的提示词。

ALTER TABLE train_exam ADD COLUMN IF NOT EXISTS maker_prompt text;
