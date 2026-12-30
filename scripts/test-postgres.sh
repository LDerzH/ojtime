#!/usr/bin/env bash
set -euo pipefail
base=$(cd "$(dirname "$0")/.." && pwd)
scratch=$(mktemp -d)
pg=${PG_BIN:-$(pg_config --bindir)}
export PGPORT=${TEST_PG_PORT:-19436} PGHOST=127.0.0.1
repo=${MAVEN_REPO:-$HOME/.m2/repository}
cd "$scratch"
"$pg/initdb" -D db -A trust >/dev/null
"$pg/pg_ctl" -D db -o "-h 127.0.0.1 -p $PGPORT -k $scratch" -l pg.log -w start
trap '"$pg/pg_ctl" -D db -m fast -w stop; cd /; rm -rf "$scratch"' EXIT
unzip -qo "$base/ojtime-web/target/ojtime-web-0.1.0.jar" 'BOOT-INF/*'
createdb oj_empty
createdb oj_legacy
createdb oj_unrelated
java -cp 'BOOT-INF/classes:BOOT-INF/lib/*' "$base/tests/DatabaseMigrationCheck.java" BOOT-INF/classes/db/migration/V1__initial_schema.sql
createdb ojtime_ranking_groups
createdb oj_review_round
for sql in "$base/tests/schema.sql" BOOT-INF/classes/db/migration/V22__clazz_ai_teacher.sql \
  BOOT-INF/classes/schema-clazz-group.sql BOOT-INF/classes/schema-clazz-group.sql; do
  psql -X -v ON_ERROR_STOP=1 -d ojtime_ranking_groups -f "$sql" >/dev/null
done
agent="$repo/net/bytebuddy/byte-buddy-agent/1.14.19/byte-buddy-agent-1.14.19.jar"
deps="$repo/org/mockito/mockito-core/5.11.0/*:$repo/net/bytebuddy/byte-buddy/1.14.19/*:$agent:$repo/org/objenesis/objenesis/3.3/*"
createdb ojtime_discussion
javac -proc:none -cp "BOOT-INF/classes:BOOT-INF/lib/*:$deps" -d . "$base/tests/DiscussionPaginationCheck.java"
java -javaagent:"$agent" -cp ".:BOOT-INF/classes:BOOT-INF/lib/*:$deps" com.ojtime.web.discussion.DiscussionPaginationCheck
java -javaagent:"$agent" -cp "BOOT-INF/classes:BOOT-INF/lib/*:$deps" "$base/tests/AttendanceSeatLayoutCheck.java"
java -javaagent:"$agent" -cp "BOOT-INF/classes:BOOT-INF/lib/*:$deps" "$base/tests/GroupSmoke.java"
java -cp 'BOOT-INF/classes:BOOT-INF/lib/*' "$base/tests/JudgeRoundCheck.java" BOOT-INF/classes/schema-judge-attempt.sql
createdb oj_duel_round
java -javaagent:"$agent" -cp "BOOT-INF/classes:BOOT-INF/lib/*:$deps" "$base/tests/DuelMatchCheck.java" \
  BOOT-INF/classes/schema-ladder.sql BOOT-INF/classes/schema-duel-ladder.sql BOOT-INF/classes/schema-duel-match.sql
