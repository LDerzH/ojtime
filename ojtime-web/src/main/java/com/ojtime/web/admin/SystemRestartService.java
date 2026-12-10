package com.ojtime.web.admin;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.audit.AuditService;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 171 一键重启评测服务（仅站点所有者）。
 *
 * <p><b>权限</b>：只允许站点所有者 {@link RoleService#isOwner(Long)}；其余一律 403。</p>
 *
 * <p><b>命令可配置</b>：重启命令来自系统设置 {@code system.restartCommand}（私有键，默认
 * {@code sudo -n systemctl restart ojtime-web}）。<b>换机器只改这一项即可</b>（填新环境的等价命令，
 * 如不同的 systemd 单元名 / docker 重启命令），无需改代码。为空则直接报「未配置重启命令」。</p>
 *
 * <p><b>执行方式</b>：重启会终止当前 JVM，因此<b>先下发后台线程、后返回响应</b>——后台线程
 * 先 {@code sleep} 2 秒（留出响应返回时间），再用 {@code sh -c "<命令>"} 执行。
 * 由于是异步，响应返回时命令可能尚未执行完；因此<b>执行结果（退出码 / 输出）落日志 + 审计</b>
 * （{@code system.restart.result}），成功/失败均可事后追溯。前端提示
 * 「重启指令已下发，若服务未恢复请检查服务器」，不谎报成功。</p>
 *
 * <p><b>审计</b>：方法标 {@link Audit} 记录 {@code system.restart}（含操作者、命令摘要）。</p>
 */
@Service
public class SystemRestartService {

    private static final Logger log = LoggerFactory.getLogger(SystemRestartService.class);

    /** 重启命令所在系统设置键。 */
    public static final String RESTART_COMMAND_KEY = "system.restartCommand";

    /** 延迟秒数：确保本次 HTTP 响应先返回，再执行重启命令。 */
    private static final int DELAY_SECONDS = 2;

    /** 子进程输出保留的最大字符数（防极端情况撑爆内存）。 */
    private static final int MAX_PROC_OUTPUT = 4000;

    /** 等待子进程退出的最长时间（秒）。 */
    private static final long PROC_TIMEOUT_SECONDS = 60L;

    private final RoleService roleService;
    private final SystemSettingService settingService;
    private final AuditService auditService;

    public SystemRestartService(RoleService roleService,
                                SystemSettingService settingService,
                                AuditService auditService) {
        this.roleService = roleService;
        this.settingService = settingService;
        this.auditService = auditService;
    }

    /**
     * 下发重启指令（异步；本方法只负责校验 + 拉起后台线程，立即返回）。
     *
     * @return {@code {ok:true, message, delaySeconds}}
     */
    @Audit(action = "system.restart", targetType = "system")
    public Map<String, Object> restart() {
        CurrentUser cu = AuthUtils.requireUser();
        if (!roleService.isProtected(cu.id())) {
            throw new AccessDeniedException("仅站点所有者/系统账号可重启评测服务");
        }
        String cmd = settingService.getRaw(RESTART_COMMAND_KEY);
        if (cmd == null || cmd.isBlank()) {
            throw new IllegalStateException("未配置重启命令（" + RESTART_COMMAND_KEY + "）");
        }
        cmd = cmd.trim();
        final String command = cmd;
        final String actor = cu.username();
        final Long actorId = cu.id();

        // 审计补明细：命令摘要 + 目标名
        AuditContext.put("command", command);
        AuditContext.put("delaySeconds", DELAY_SECONDS);
        AuditContext.targetName("评测服务重启");

        // 异步：先让本请求正常返回，2 秒后再执行（重启会终止本 JVM）。
        Thread worker = new Thread(() -> executeRestart(command, actor, actorId), "ojtime-restart");
        worker.setDaemon(true);
        worker.start();

        log.warn("评测服务重启指令已下发 operator={}({}) cmd={}", actor, actorId, command);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("message", "重启指令已下发");
        res.put("delaySeconds", DELAY_SECONDS);
        return res;
    }

    /** 后台执行重启命令：捕获退出码与输出，落日志 + 审计（成功/失败都留痕）。 */
    private void executeRestart(String command, String actor, Long actorId) {
        try {
            Thread.sleep(DELAY_SECONDS * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        int exit;
        String output;
        try {
            ProcessBuilder pb = new ProcessBuilder("sh", "-c", command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            output = readOutput(process);
            if (!process.waitFor(PROC_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                exit = -2;
                output = (output + "\n(超时未退出)").trim();
            } else {
                exit = process.exitValue();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (Exception e) {
            log.error("重启命令执行异常 cmd={} err={}", command, e.toString());
            recordResult(actor, actorId, command, -1, "异常: " + e.getMessage(), false, "");
            return;
        }
        if (exit == 0) {
            log.warn("重启命令执行成功(exit=0) cmd={} output={}", command, output);
            recordResult(actor, actorId, command, exit, output, true, "");
        } else if (exit == 143 || exit == 137) {
            // 143 = 128+SIGTERM / 137 = 128+SIGKILL：真实重启时 systemd 停服务会杀掉本 cgroup
            // 内的子进程，属预期（重启已触发），不算失败。
            log.warn("重启命令进程被终止(exit={}，随服务重启，属预期) cmd={} output={}", exit, command, output);
            recordResult(actor, actorId, command, exit, output, true, "（进程随服务重启被终止，属预期）");
        } else {
            log.error("重启命令执行失败(exit={}) cmd={} output={}", exit, command, output);
            recordResult(actor, actorId, command, exit, output, false, "");
        }
    }

    /** 读子进程合并输出（上限 {@link #MAX_PROC_OUTPUT} 字符）。 */
    private String readOutput(Process process) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() < MAX_PROC_OUTPUT) {
                    sb.append(line).append('\n');
                }
            }
        }
        return sb.toString().trim();
    }

    /** 把重启命令的执行结果落审计（{@code system.restart.result}）；失败仅记 warn，不影响主流程。 */
    private void recordResult(String actor, Long actorId, String command, int exit, String output,
                              boolean success, String note) {
        try {
            AuditLog entry = new AuditLog();
            entry.setActorId(actorId);
            entry.setActorName(actor);
            entry.setAction("system.restart.result");
            entry.setTargetType("system");
            entry.setTargetName("评测服务重启结果");
            entry.setSuccess(success);
            String detail = "exit=" + exit + " cmd=" + command
                    + (note == null || note.isBlank() ? "" : " " + note)
                    + (output == null || output.isBlank() ? "" : "\n" + output);
            entry.setDetail(detail);
            auditService.record(entry);
        } catch (Exception e) {
            log.warn("重启结果审计写入失败: {}", e.toString());
        }
    }
}
