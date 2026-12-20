# OJTime

OJTime 是面向信息学教学和算法训练的在线评测平台。学生可以练习题目、参加作业和比赛、查看测试点结果和榜单，也可以参加双人对战。教师可以管理教学班和固定小组、布置作业、组织比赛并查看学习进度。平台还提供题解审核、站内消息、内容举报和 AI 答疑。进行中的比赛题目受 AI 答疑限制。

## 源码结构

| 目录 | 用途 |
| --- | --- |
| [ojtime-frontend](ojtime-frontend) | Vue 3、TypeScript、Vite 和 Element Plus 前端。页面在 `src/views`，路由在 `src/router`，接口封装在 `src/api` |
| [ojtime-web](ojtime-web) | Spring Boot API、账号与权限、教学班、比赛、作业、对战、AI 和判题调度。数据库 SQL 位于 `src/main/resources` |
| [ojtime-judge-core](ojtime-judge-core) | 判题请求、测试点执行和 Isolate 沙箱 |
| [scripts](scripts) | 构建、临时 PostgreSQL 回归、生产打包和发布 |
| [tests](tests) | PostgreSQL 集成检查、Chromium 页面回归及对应测试数据 |

## 本地开发

准备 Java 21、Maven、Node.js 24、npm 和 PostgreSQL。实际运行用户提交的程序还需要 Isolate 沙箱及对应语言的编译器或解释器。数据库和存储目录建议使用独立的开发实例。

后端默认监听 `127.0.0.1:8080`。以仓库根目录为起点，按本地环境配置数据库和存储后启动：

```bash
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/ojtime_dev
export SPRING_DATASOURCE_USERNAME=ojtime
export OJTIME_STORAGE_ROOT="$PWD/.local-data"
# 在本机环境中另外设置 OJTIME_DB_PASSWORD 和 OJTIME_JWT_SECRET
mkdir -p "$OJTIME_STORAGE_ROOT"
mvn -DskipTests package
java -jar ojtime-web/target/ojtime-web-0.1.0.jar
```

数据库迁移由 Spring Boot 启动时的 Flyway 执行，应用账号需能在目标数据库的 public 模式中建表和更改表结构。首次启动空库时会应用 [V1 基线](ojtime-web/src/main/resources/db/migration/V1__initial_schema.sql) 并顺序执行后续版本。空库初始化表结构、基础角色、实名分组、内置徽章与训练积分配置，账号由部署方单独配置，默认关闭公开注册。已有 v1.1.0 数据库通过基线检查后从第 1 版登记，已有角色与设置沿用原值。`tests/schema.sql` 用于集成测试。配置项可查阅 [application.yml](ojtime-web/src/main/resources/application.yml)。开发数据和密钥请留在本机。

另开一个终端启动前端：

```bash
cd ojtime-frontend
npm ci
npm run dev
```

打开 `http://localhost:5173`。Vite 会把 `/api` 请求代理到 `http://127.0.0.1:8080`。

## 构建与验证

| 命令 | 覆盖范围 |
| --- | --- |
| `mvn test` | 全量 Java 测试，含需要本机 isolate 与对应语言工具链的判题集成测试 |
| `scripts/build.sh` | 运行除真实 isolate 集成以外的 Java 测试，打包后端并检查 Vue 类型、构建前端 |
| `scripts/test-postgres.sh` | 使用已构建的后端 JAR，在临时 PostgreSQL 中检查数据库迁移、师生首页的数据范围、分组权限、判题事务与对战 |
| `cd ojtime-frontend && npm run build` | 运行 `vue-tsc` 全量类型检查并构建前端 |
| `scripts/package.sh` | 导出当前 Git 提交、构建前后端，并运行数据库与 Chromium 页面回归 |

完整打包需要 Python 3、Playwright、Chromium、PostgreSQL 客户端和服务端工具以及 `unzip`。本机有多套工具时，可用 `PG_BIN` 指定 PostgreSQL 服务端工具目录，用 `CHROMIUM_PATH` 指定浏览器。数据库回归默认使用端口 `19436`，可以通过 `TEST_PG_PORT` 覆盖。

离线构建可通过 `MAVEN_REPO`、`NODE_BIN` 和 `OJTIME_NODE_MODULES` 指定现有缓存、Node.js 和依赖目录，并对构建或打包脚本传入 `-o`。复用的前端依赖会按 `package-lock.json` 核对版本。

## 判题数据与重测

普通 diff 题根据题目登记的测试点数校验输入输出配对。上传前还需用参照程序验证答案，文件检查无法判断答案本身是否正确。老师可在「管理 → 题库 → 题目」勾选「仅显示测试数据异常」排查。

编辑测试文件、测试点分值或子任务配置时会保存新版本。重测会使用 worker 实际开始判题时读取的最新数据，历史评测保留当时记录的数据版本。原先没有版本信息的成绩显示为「未记录版本」。版本不包含独立上传的外部检查器源码。

有重测权限的管理员在题目列表点「重测」，按上次使用的数据版本或提交时间缩小范围。开始时间包含在内，结束时间不包含在内。先核对将受影响的提交数、已通过数和跳过数。确认前如果范围、成绩或测试数据发生变化，需刷新预览后再次确认。已作废或正在排队、评测的提交会跳过。

## 发布与回退

打包脚本读取 Git `HEAD`，所以先提交准备发布的改动：

```bash
scripts/package.sh
git rev-parse HEAD
```

每个发布包位于 `release/<提交哈希>/`，包含 `backend.jar`、`frontend/`、`REVISION` 和 `SHA256SUMS`。在 OJTime 部署主机上运行：

```bash
python3 scripts/release.py "release/<提交哈希>"
```

发布脚本会校验文件摘要，备份原后端 JAR 和前端首页，更新后端并检查 HTTP 健康状态，然后切换前端入口。旧静态资源会保留。相同文件名的资源若内容冲突，发布会中止。需要回退时，将发布输出给出的备份目录作为同一脚本的参数。

常规批量发布准备一份对应提交的 JSON 摘要，并传给发布脚本。示例中的 `revision` 换成发布包的完整提交号。四类改动只填写这一批实际包含的内容。

```json
{
  "revision": "<发布包的完整提交号>",
  "breaking": [],
  "features": ["班级签到页新增座位表入口，教师可按座位查看名单。"],
  "fixes": ["修复第一次打开历史版本时列表显示空白的问题。"],
  "maintenance": []
}
```

```bash
python3 scripts/release.py --notes release-notes.json "release/<提交哈希>"
```

网站版本采用三段式。修复和维护升第三位，兼容的功能新增升第二位，不兼容变更升第一位。批量发布以本批最高影响为准，从线上 `site.version` 升级一次。公网验证通过后，发布脚本会在同一个数据库事务中写入 System 公告、更新日志和站点版本。同一提交重试会复用已有公告。如果应用已发布但公告写入失败，处理错误后可用同一个发布包和摘要重试。

部署主机的 `ojtime-weekly-release.timer` 在周一 10:00（北京时间）检查待发布候选。先在独立集成分支合并本期改动并完成整包回归，再把摘要保存为发布目录下的 `release-notes.json`，由部署主机登记该分支：

```bash
sudo python3 /etc/ojtime/release-runner/weekly-release.py --prepare release/YYYY-MM-DD
sudo python3 /etc/ojtime/release-runner/weekly-release.py --check
```

定时发布只使用已登记、校验和一致的候选包。准备后生产版本发生变化、主工作区混入改动或发布时段有课程、比赛、签到、排队评测或集中访问，任务会保留候选并跳过该次发布。完成部署、公告和 GitHub 同步后，计划会归档为 `/etc/ojtime/weekly-release-<提交前12位>.done.json`，执行结果可在 `ojtime-weekly-release.service` 日志查看。

GitHub `main` 同步和生产发布是两个操作。发布脚本只处理应用文件。新增迁移放在 `ojtime-web/src/main/resources/db/migration/V序号__描述.sql`，已应用的迁移保持校验和稳定。发布前先在空库和旧版数据库副本上运行回归，确认备份可用。优先采用能兼容旧应用的增量迁移，回退时恢复原应用并保留兼容字段。涉及不可逆变更时须单独安排停写和恢复演练。近期变更可参考 [班级分组](ojtime-web/src/main/resources/schema-clazz-group.sql)、[判题轮次](ojtime-web/src/main/resources/schema-judge-attempt.sql) 和 [对战](ojtime-web/src/main/resources/schema-duel-match.sql)。

班级考勤首次发布前，在目标数据库执行 [考勤迁移](ojtime-web/src/main/resources/schema-clazz-attendance.sql)。签到 IP 默认取后端连接的对端地址。若由单个反向代理直连后端，可将 `OJTIME_ATTENDANCE_TRUSTED_PROXY` 设为该代理的对端地址，并确保代理用它实际看到的客户端地址覆盖 `X-Real-IP`。例如 Nginx 可设置 `proxy_set_header X-Real-IP $remote_addr;`。当机房与代理之间存在 NAT 时，代理看到的是 NAT 出口地址。
