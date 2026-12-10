-- 比赛横幅轮播
--
-- 需求：比赛列表页 + 首页轮播区展示未开始/进行中的比赛横幅。
-- 支持上传自定义图片，无图时前端自动生成默认样式横幅。
--
-- 幂等：可重复执行。

ALTER TABLE contest ADD COLUMN IF NOT EXISTS banner_url varchar(512);
