ALTER TABLE clazz ADD COLUMN ai_teacher_id bigint REFERENCES users(id) ON DELETE SET NULL;
