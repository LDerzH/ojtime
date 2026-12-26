# Studio 调试试用

试用范围为一个 OJTime 账号和一道公开编程题。开放前使用独立的 Studio 执行机和受限网络，验证目标机的容器隔离、资源上限、审计与清理。为该账号在 Studio API 配置专用客户端身份。使用独立于工作台的令牌和会话归属。

在 OJTime 后端服务的环境中配置以下各项。

| 环境变量 | 用途 |
| --- | --- |
| `OJTIME_STUDIO_PILOT_ENABLED` | 默认关闭，验收通过后设为 `true` |
| `OJTIME_STUDIO_PILOT_USER_ID` | OJTime 试用用户的数值 ID |
| `OJTIME_STUDIO_PILOT_PROBLEM_PID` | 公开练习题的展示编号 |
| `OJTIME_STUDIO_API_ORIGIN` | Studio API 的 HTTPS 源地址。本机回环测试支持 `http://127.0.0.1:<端口>` |
| `OJTIME_STUDIO_SERVICE_TOKEN` | 专门分配给试用账号的 Studio 客户端令牌，仅存于后端服务环境 |

用户在普通题目页打开 IDE，选择 C++14、C++17 或 C++20，再点击「Studio 调试」。编辑器左侧设断点，「启动调试」后可步进、查看局部变量和调用栈，并拖动「停点回看」。调试沿用自测输入。修改源码后，旧快照仍可查看，当前行高亮仅在源码与标准匹配时显示。

OJTime 按登录用户、试用题和比赛策略进行校验。Studio 请求还需要仅存于页面内存的两分钟凭据。比赛或作业入口、备赛账号以及当前被进行中比赛使用的题目均无调试入口。现有自测及提交接口继续调用 OJTime Judge。

紧急关停时将 `OJTIME_STUDIO_PILOT_ENABLED` 设为 `false` 并重启 OJTime 后端。需要回退应用文件时，使用 OJTime 发布脚本输出的原 JAR 和前端首页备份。此功能无数据库迁移。

## FNOS 部署

试用执行环境为独立的 Debian KVM 虚拟机。Studio Worker 使用来宾机的 Docker Engine，编译和调试容器在来宾机内创建。虚拟机有独立磁盘和内核，使用受限网络和单任务并发上限。部署机通过固定主机密钥的 SSH 隧道访问来宾机 API。

| 部署项 | 位置 |
| --- | --- |
| 虚拟机与隧道 | `ojtime-studio-vm.service`、`ojtime-studio-tunnel.service` |
| OJTime 访问的 API | `http://127.0.0.1:18046` |
| 来宾机磁盘 | `/vol1/@appdata/ojtime-studio-pilot/guest.qcow2` |
| FNOS 后端环境文件 | `/etc/ojtime/studio-pilot/web.env` |
| 独立测试工作台 | 既有 FNOS Studio 测试服务，使用独立的会话和凭据 |

发布前检查回环 API 的 `/api/v1/health`，再用受控试用账号跑真实 C++ 和 GDB 流程。运维时可用 `journalctl -u ojtime-studio-vm -u ojtime-studio-tunnel` 检查虚拟机及隧道。执行容器关闭持久化日志，试用代码、标准输入和调试快照仅随 Studio 会话保留。
