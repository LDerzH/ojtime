-- 首页轮播专用横幅（可选）：为空时首页沿用 banner_url（与比赛页共用一张）
ALTER TABLE public.contest ADD COLUMN IF NOT EXISTS home_banner_url varchar(512);
