CREATE TABLE IF NOT EXISTS shop_clazz_catalog (
    clazz_id bigint PRIMARY KEY REFERENCES clazz(id) ON DELETE CASCADE,
    goods_ids bigint[] NOT NULL DEFAULT '{}',
    updated_at timestamptz NOT NULL DEFAULT now()
);
