-- 192 · 用户界面偏好（管理控制台卡片自定义顺序，按用户保存，跨设备一致）
--
-- 幂等：可重复执行。
-- ⚠️ 必须含 OWNER TO + GRANT（此前 contest_excluded_user 因缺属主/授权导致 500）。
-- 库角色名取自 /home/ubuntu/ojtime/db.env（当前为 ojtime）。

CREATE TABLE IF NOT EXISTS user_ui_pref (
    user_id          BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    admin_card_order TEXT NOT NULL DEFAULT '[]',   -- JSON 数组：卡片 path 顺序
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE user_ui_pref OWNER TO ojtime;
GRANT ALL ON user_ui_pref TO ojtime;
