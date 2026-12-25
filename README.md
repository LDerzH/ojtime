# OJTime

面向信息学教学与算法训练的在线评测平台。学生可练习题目、参加作业和比赛、查看测试点与榜单、进行双人对战；教师可管理教学班与固定小组、布置作业、组织比赛、查看学情。另有题解审核、站内消息、举报与 AI 答疑（进行中的比赛受 AI 限制）。

## 源码结构

| 目录 | 用途 |
| --- | --- |
| [ojtime-frontend](ojtime-frontend) | Vue 3 + TypeScript + Vite + Element Plus；页面在 `src/views`，路由在 `src/router`，接口在 `src/api` |
| [ojtime-web](ojtime-web) | Spring Boot API：账号权限、教学班、比赛、作业、对战、AI、判题调度；SQL 在 `src/main/resources` |
| [ojtime-judge-core](ojtime-judge-core) | 判题请求、测试点执行与 Isolate 沙箱 |
| [scripts](scripts) | 构建、临时 PostgreSQL 回归、打包与发布 |
| [tests](tests) | PostgreSQL 集成检查与 Chromium 页面回归 |

## 本地开发

需要 Java 21、Maven、Node.js 24、PostgreSQL；判题另需 Isolate 与对应语言工具链。数据库与存储目录请用独立开发实例。

```bash
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/ojtime_dev
export SPRING_DATASOURCE_USERNAME=ojtime
export OJTIME_STORAGE_ROOT="$PWD/.local-data"   # 另需 OJTIME_DB_PASSWORD、OJTIME_JWT_SECRET
mkdir -p "$OJTIME_STORAGE_ROOT"
mvn -DskipTests package
java -jar ojtime-web/target/ojtime-web-0.1.0.jar   # 127.0.0.1:8080

cd ojtime-frontend && npm ci && npm run dev         # http://localhost:5173，/api 代理到 8080
```

启动时由 Flyway 迁移：空库应用 [V1 基线](ojtime-web/src/main/resources/db/migration/V1__initial_schema.sql) 并顺序升级，内置角色、实名分组、徽章与训练积分；账号由部署方单独配置，默认关闭公开注册，v1.1.0 旧库通过基线检查后接管。配置见 [application.yml](ojtime-web/src/main/resources/application.yml)，开发数据与密钥不要入库。

## 构建与验证

| 命令 | 覆盖范围 |
| --- | --- |
| `mvn test` | 全量 Java 测试，含依赖本机 isolate 与工具链的判题集成测试 |
| `scripts/build.sh` | 除真实 isolate 外的 Java 测试、后端打包、前端类型检查与构建 |
| `scripts/test-postgres.sh` | 用已构建 JAR 在临时 PostgreSQL 验证迁移、首页数据范围、分组权限、判题事务与对战 |
| `cd ojtime-frontend && npm run build` | `vue-tsc` 全量类型检查并构建前端 |
| `scripts/package.sh` | 导出当前提交、构建前后端并运行数据库与 Chromium 页面回归 |

整包需 Python 3、Playwright、Chromium、PostgreSQL 客户端与服务端工具、`unzip`。可用 `PG_BIN`、`CHROMIUM_PATH`、`TEST_PG_PORT`（默认 19436）覆盖环境；离线构建用 `MAVEN_REPO`、`NODE_BIN`、`OJTIME_NODE_MODULES` 并给脚本传 `-o`。

## 判题数据与重测

diff 题按登记的测试点数校验输入输出配对，上传前还需参照程序验答案；「管理 → 题库 → 题目」可勾选「仅显示测试数据异常」。编辑测试文件、分值和子任务会保存新版本：重测用 worker 实际开始判题时读取的最新数据，历史成绩保留当时的版本（无版本信息显示「未记录版本」，版本不含外部检查器源码）。有重测权限的管理员在题目列表点「重测」，按数据版本或提交时间缩小范围（含开始、不含结束），先核对受影响的提交数、已通过数与跳过数；预览后范围或数据变化需重新确认，作废及排队、评测中的提交会跳过。

## 发布与回退

先提交改动，再 `scripts/package.sh`，产物在 `release/<提交哈希>/`（`backend.jar`、`frontend/`、`REVISION`、`SHA256SUMS`）。部署主机执行：

```bash
python3 scripts/release.py "release/<提交哈希>"
```

脚本校验摘要、备份原后端 JAR 与前端首页、更新后端并检查 HTTP 健康，然后切换前端入口并保留旧资源；同名资源内容冲突会中止。回退时把脚本输出的备份目录作为参数重跑。批量发布加 `--notes release-notes.json`（字段：`revision`、`breaking`、`features`、`fixes`、`maintenance`）：版本三段式，按本批最高影响从线上 `site.version` 升一次，公网验证通过后在同一事务写入 System 公告、更新日志与站点版本（同提交重试复用已有公告，公告失败可重试）。

部署主机 `ojtime-weekly-release.timer` 周一 10:00（北京时间）检查候选：先在集成分支合并并跑整包回归，把摘要存为发布包下的 `release-notes.json`，再用 `/etc/ojtime/release-runner/weekly-release.py --prepare release/YYYY-MM-DD`、`--check` 登记与检查。生产版本变化、主工作区有改动，或发布时段有课程、比赛、签到、排队评测时，任务保留候选并跳过；结果见 `ojtime-weekly-release.service` 日志，归档为 `/etc/ojtime/weekly-release-<提交前12位>.done.json`。

GitHub `main` 同步与生产发布互不相干，发布脚本只处理应用文件。迁移放 `ojtime-web/src/main/resources/db/migration/V序号__描述.sql`，已应用的迁移保持校验和稳定；发布前在空库与旧库副本回归并确认备份可用，优先兼容旧应用的增量迁移，不可逆变更需单独安排停写与恢复演练。近期示例：[班级分组](ojtime-web/src/main/resources/schema-clazz-group.sql)、[判题轮次](ojtime-web/src/main/resources/schema-judge-attempt.sql)、[对战](ojtime-web/src/main/resources/schema-duel-match.sql)。

班级考勤首次发布前需执行 [考勤迁移](ojtime-web/src/main/resources/schema-clazz-attendance.sql)。签到 IP 取后端连接的对端地址；单个反向代理直连时设 `OJTIME_ATTENDANCE_TRUSTED_PROXY` 为该代理地址，并用 `X-Real-IP` 覆盖真实客户端地址（如 Nginx：`proxy_set_header X-Real-IP $remote_addr;`）；机房与代理间有 NAT 时代理看到的是 NAT 出口地址。
