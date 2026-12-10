# OJTime 生产源码

主分支包含 Vue 前端、Spring Boot 服务和本地判题内核。发布包以 Git 提交命名。从仓库根目录运行下列命令。

```sh
scripts/package.sh
python3 scripts/release.py release/提交号
```

打包会从 HEAD 导出到空目录，用 Java 21 和 Maven 编译两个 Java 模块，用 npm ci 和 Vite 构建前端。发布回归覆盖判题调度单元测试、临时 PostgreSQL 中的班级权限和判题事务，以及 Chromium 桌面和手机尺寸下的导航与榜单。前端全量类型检查可在 ojtime-frontend 运行 npm run build，目前仍有历史类型报错。

依赖包括 Node.js 24、npm、Python Playwright、Chromium、PostgreSQL 客户端和服务端工具、unzip。可用 PG_BIN 指定 PostgreSQL 服务端工具目录，CHROMIUM_PATH 指定浏览器。离线构建可指定 MAVEN_REPO、NODE_BIN、OJTIME_NODE_MODULES 并传入 -o。复用的 node_modules 逐包核对锁文件版本。测试端口默认 19436，可用 TEST_PG_PORT 修改。

发布脚本在 OJTime 主机校验文件摘要，保存原 JAR 和首页，更新后端并检查 HTTP 健康状态，然后切换前端入口。旧静态资源保留，发布时若同名资源内容冲突会中止。回退时将发布输出中的备份目录作为同一脚本的参数。组内权限和判题轮次的历史数据库迁移位于 ojtime-web/src/main/resources 下的 schema-clazz-group.sql、schema-judge-attempt.sql。本次发布沿用已有生产数据库，不执行数据库迁移。后续含数据库变更的版本需单独安排迁移和回退。
