# 题目页 Studio 调试

已登录、具备题目自测资格的用户可从公开编程题的 IDE 调试 C++14、C++17 或 C++20。隐藏题、客观题、答案题、备赛账号、比赛或作业页面均排除。正在进行的比赛和关联作业也由服务端检查，通过普通题目链接访问时仍受限制。作业结束后的普通练习入口按题目的公开状态判断。

调试面板沿用 CodeMirror 编辑器和自测输入，使用 Vue 3 + Element Plus 实现。启动时在程序入口停下，支持 `F8`/`F10`/`F11`/`Shift+F11` 快捷键、动态增删断点、监视表达式（最多 8 条）以及停点时的 `stdout`/`stderr` 程序输出。单步、变量与调用栈来自真实 GDB 停点，回看读取已记录的快照。自测和正式提交继续走 OJTime Judge。

## FNOS 配置

| 环境变量 | 用途 |
| --- | --- |
| `OJTIME_STUDIO_PRACTICE_ENABLED` | 默认关闭，部署通过后设为 `true` |
| `OJTIME_STUDIO_WORKER_ORIGIN` | Studio Worker 的 HTTPS 源地址，FNOS 使用受限 SSH 隧道 `http://127.0.0.1:18048` |
| `OJTIME_STUDIO_WORKER_TOKEN` | Worker 服务凭据，仅存于后端服务环境 |
| `OJTIME_STUDIO_WORKER_NAMESPACE` | 默认 `ojtime-practice`，验收实例使用独立命名空间 |

Studio API 由 OJTime 后端代理，按登录用户、题目及比赛策略授权。浏览器使用两分钟访问凭据，会话引用绑定签发用户和题目。后端重启时签发的新凭据使用新的签名密钥。执行主机仅接收后端认证的调试操作。

FNOS 的 `ojtime-studio-vm.service` 承载独立 Debian 来宾机，`ojtime-studio-practice-tunnel.service` 提供本机回环访问。来宾机当前配置 `maxActive: 20`、`maxSessions: 128`，并配有 3 槽位编译排队（`queuedCompileSandbox`）；每个账户最多同时运行一个调试任务。容量满时返回 429，前端提供重试入口。调试期限和停点保留由 Worker 限制。普通 Judge 的进程、队列和槽位保持独立。

部署前用两个账号验证并行调试和跨账号访问拒绝，再用多账号请求验证容量上限、任务退出后的槽位回收和普通 Judge 回归。紧急关停时将 `OJTIME_STUDIO_PRACTICE_ENABLED` 设为 `false` 并重启 OJTime 后端。应用文件可用发布脚本备份回退，此变更无数据库迁移。
