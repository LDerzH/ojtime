-- NULL means an earlier untracked judgment, or a submission with no versioned test package.
-- Never infer old versions from the latest upload.
ALTER TABLE public.record ADD COLUMN data_version integer;
ALTER TABLE public.record_judge_history ADD COLUMN data_version integer;
