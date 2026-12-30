"""Run with python3 tests/problem_ask_scope.py DATABASE_NAME against a test PostgreSQL."""
from pathlib import Path
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
mapper = root / 'ojtime-web/src/main/java/com/ojtime/web/message/mapper/MessageMapper.java'
query = mapper.read_text().split('List<UserSearchVO> selectStaff(')[0].split('"""')[-2]
query = query.replace('#{senderId}', '1')
sql = """
BEGIN;
CREATE TEMP TABLE users(id int, campus_id int, status int DEFAULT 0,
    is_system boolean DEFAULT false, username text, realname text);
CREATE TEMP TABLE clazz(id int, deleted boolean);
CREATE TEMP TABLE clazz_member(clazz_id int, user_id int);
CREATE TEMP TABLE role(id int, name text, permissions text);
CREATE TEMP TABLE user_role(user_id int, role_id int);
INSERT INTO users(id,campus_id) SELECT i, 10 FROM generate_series(1,9) i;
UPDATE users SET campus_id = 20 WHERE id = 6;
UPDATE users SET status = 1 WHERE id = 7;
UPDATE users SET is_system = true WHERE id = 8;
INSERT INTO role VALUES (1,'教师','["identity.teacher"]'), (2,'管理员','["identity.admin"]'),
    (3,'校区负责人包','[]');
INSERT INTO user_role VALUES (2,1),(3,2),(5,3),(6,3),(7,1),(8,1),(9,1);
INSERT INTO clazz VALUES (11,false),(12,false),(13,true),(14,false);
INSERT INTO clazz_member VALUES (11,1),(11,2),(11,4),(11,7),(11,8),
    (12,3),(13,1),(13,9),(14,4);
CREATE TEMP VIEW recipients AS """ + query + ";\n"


def check(expected):
    return f"""DO $$ BEGIN
    IF ARRAY(SELECT id FROM recipients ORDER BY id) <> ARRAY{expected}::int[] THEN
        RAISE EXCEPTION 'expected {expected}, got %', ARRAY(SELECT id FROM recipients);
    END IF;
    END $$;
    """


sql += check([2])
sql += "INSERT INTO clazz_member VALUES (12,1);" + check([2, 3])
sql += "DELETE FROM clazz_member WHERE user_id=1 AND clazz_id=11;" + check([3])
sql += "UPDATE clazz_member SET clazz_id=14 WHERE user_id=1 AND clazz_id=12;" + check([])
sql += "UPDATE clazz SET deleted=true WHERE id=14;" + check([5])
sql += "UPDATE users SET campus_id=20 WHERE id=1;" + check([6])
sql += "UPDATE users SET campus_id=NULL WHERE id=1;" + check([])
sql += "UPDATE users SET campus_id=30 WHERE id=1;" + check([])
sql += "ROLLBACK;"
subprocess.run(['psql', '-X', '-v', 'ON_ERROR_STOP=1', *sys.argv[1:]],
               input=sql, text=True, check=True)
