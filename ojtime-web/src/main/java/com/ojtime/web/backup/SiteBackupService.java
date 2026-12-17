package com.ojtime.web.backup;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.role.RolePermissionResolver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class SiteBackupService {
    private static final Path INDEX = Path.of("/var/lib/ojtime-backup-index/points.json");
    private static final Path SCHEDULE = Path.of("/var/lib/ojtime-backup-schedule/schedule.json");
    private static final Path LAST_SCHEDULED = INDEX.resolveSibling("last-scheduled.json");
    private static final String SCHEDULED_UNIT = "ojtime-site-backup-scheduled.service";
    private static final Pattern DAILY_TIME = Pattern.compile("(?:[01][0-9]|2[0-3]):[0-5][0-9]");
    private static final String BACKUP_UNIT = "ojtime-site-backup.service";
    private static final String REHEARSAL_TEMPLATE = "ojtime-site-rehearsal@.service";
    private static final Pattern POINT = Pattern.compile("site-[0-9]{8}T[0-9]{6}Z-[A-Za-z0-9_]+");

    private final ObjectMapper mapper;
    private final RolePermissionResolver roles;

    public SiteBackupService(ObjectMapper mapper, RolePermissionResolver roles) {
        this.mapper = mapper;
        this.roles = roles;
    }

    public record RecoveryPoint(String name, String capturedAt, String verifiedAt) {}
    public record Schedule(boolean enabled, String time, int retentionDays, String updatedAt) {}
    public record ScheduledResult(String startedAt, String result) {}
    public record Status(boolean available, String backup, String rehearsal, List<RecoveryPoint> points,
                         Schedule schedule, ScheduledResult lastScheduled, boolean automaticRunning) {}

    public Status status(String name) {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限查看全站备份");
        if (!Files.isRegularFile(INDEX)) {
            return new Status(false, "unavailable", null, List.of(), defaultSchedule(), null, false);
        }
        List<RecoveryPoint> points = readIndex();
        String rehearsal = null;
        if (name != null && POINT.matcher(name).matches()
                && points.stream().anyMatch(point -> point.name().equals(name))) {
            rehearsal = unitState(rehearsalUnit(name));
        }
        String backup = unitState(BACKUP_UNIT);
        Schedule schedule = readOptional(SCHEDULE, Schedule.class, defaultSchedule());
        var lastScheduled = readOptional(LAST_SCHEDULED, ScheduledResult.class, null);
        boolean automaticRunning = schedule.enabled() && unitState(SCHEDULED_UNIT).equals("running");
        return new Status(!backup.equals("unavailable"), backup, rehearsal, points,
                schedule, lastScheduled, automaticRunning);
    }

    @Audit(action = "system.backup.site.schedule", targetType = "backup")
    public Schedule updateSchedule(Schedule request) {
        requireOwner();
        if (request == null || request.time() == null || !DAILY_TIME.matcher(request.time()).matches()
                || request.retentionDays() < 1 || request.retentionDays() > 365) {
            throw new IllegalArgumentException("执行时间应为 24 小时制，保留天数应为 1 至 365");
        }
        Schedule previous = readOptional(SCHEDULE, Schedule.class, defaultSchedule());
        String updated = previous.enabled() && previous.time().equals(request.time())
                ? previous.updatedAt() : Instant.now().toString();
        Schedule schedule = new Schedule(request.enabled(), request.time(), request.retentionDays(), updated);
        try {
            Path temporary = Files.createTempFile(SCHEDULE.getParent(), ".schedule-", ".json");
            try {
                mapper.writeValue(temporary.toFile(), schedule);
                Files.move(temporary, SCHEDULE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
            return schedule;
        } catch (IOException e) {
            throw new IllegalStateException("无法保存自动备份设置", e);
        }
    }

    private Schedule defaultSchedule() {
        return new Schedule(false, "03:30", 3, null);
    }

    private <T> T readOptional(Path path, Class<T> type, T fallback) {
        if (!Files.isRegularFile(path)) {
            return fallback;
        }
        try (var source = Files.newInputStream(path)) {
            return mapper.readValue(source, type);
        } catch (IOException e) {
            throw new IllegalStateException("无法读取自动备份设置", e);
        }
    }

    @Audit(action = "system.backup.site.create", targetType = "backup")
    public void create() {
        requireOwner();
        if (!Files.isRegularFile(INDEX)) {
            throw new IllegalStateException("全站备份服务尚未安装");
        }
        enqueue(BACKUP_UNIT);
    }

    @Audit(action = "system.backup.site.rehearse", targetType = "backup", idArg = 0)
    public void rehearse(String name) {
        requireOwner();
        if (!POINT.matcher(name).matches() || !Files.isRegularFile(INDEX)
                || readIndex().stream().noneMatch(point -> point.name().equals(name))) {
            throw new ResourceNotFoundException("找不到该全站恢复点");
        }
        enqueue(rehearsalUnit(name));
    }

    private void requireOwner() {
        var user = PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权运行全站备份任务");
        if (!roles.isOwner(user.id())) {
            throw new AccessDeniedException("仅站点所有者可运行全站备份任务");
        }
    }

    private List<RecoveryPoint> readIndex() {
        try (var source = Files.newInputStream(INDEX)) {
            return mapper.readValue(source, new TypeReference<>() {});
        } catch (IOException e) {
            throw new IllegalStateException("无法读取全站备份列表", e);
        }
    }

    private String rehearsalUnit(String name) {
        return REHEARSAL_TEMPLATE.replace("@.", "@" + name + ".");
    }

    private String unitState(String unit) {
        String properties = execute("/usr/bin/systemctl", "show", "--no-pager",
                "--property=LoadState,ActiveState,Result", unit);
        if (!properties.contains("LoadState=loaded\n")) {
            return "unavailable";
        }
        if (properties.contains("ActiveState=activating\n")
                || properties.contains("ActiveState=active\n")) {
            return "running";
        }
        return properties.contains("Result=success\n") ? "ready" : "failed";
    }

    private void enqueue(String unit) {
        execute("/usr/bin/sudo", "-n", "-u", "root", "/usr/bin/systemctl",
                "start", "--no-block", unit);
    }

    private String execute(String... command) {
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("全站备份服务响应超时");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("无法连接全站备份服务");
            }
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            Thread.currentThread().interrupt();
            throw new IllegalStateException("全站备份请求已中断", e);
        } catch (IOException e) {
            throw new IllegalStateException("无法连接全站备份服务", e);
        }
    }
}
