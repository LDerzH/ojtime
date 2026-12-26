package com.ojtime.web.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.admin.dto.BatchResultVO;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.message.PmAdminService;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.problem.ProblemService;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 批量操作统一入口（阶段100「便于网站管理」）。
 *
 * <p>语义：<b>逐条独立事务</b>（部分成功）。单条失败（非法参数 / 403 / 不存在）
 * 记入失败明细，不回滚其它条目。各条操作复用既有 Service，避免重复实现。</p>
 *
 * <p>权限：禁言 / 解封 / 删私信 / 删题 / 导出用户 / 导出记录，各自用对应既有权限点
 * （见各方法），接口内部 {@link PermissionService#require} 精确校验。</p>
 */
@Service
public class AdminBatchService {

    /** 导出上限（记录数 / 用户数），防一次拉爆内存。 */
    private static final int EXPORT_MAX = 100_000;

    /** 用户名批量回填分片大小。 */
    private static final int CHUNK = 1000;

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MuteService muteService;
    private final PmAdminService pmAdminService;
    private final ProblemService problemService;
    private final UserMapper userMapper;
    private final RecordMapper recordMapper;
    private final CampusScope campusScope;

    public AdminBatchService(MuteService muteService,
                             PmAdminService pmAdminService,
                             ProblemService problemService,
                             UserMapper userMapper,
                             RecordMapper recordMapper,
                             CampusScope campusScope) {
        this.muteService = muteService;
        this.pmAdminService = pmAdminService;
        this.problemService = problemService;
        this.userMapper = userMapper;
        this.recordMapper = recordMapper;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 批量禁言 / 解封（复用 MuteService）
    // ------------------------------------------------------------------

    /** 批量禁言。需 {@code mute.apply}。{@code durationSeconds=null} 表示永久。 */
    @Audit(action = "admin.batch.mute", targetType = "user")
    public BatchResultVO batchMute(List<Long> uids, List<String> scope, Integer durationSeconds, String reason) {
        PermissionService.require(PermKeys.MUTE_APPLY, "无权限批量禁言");
        Set<String> scopes = MuteScope.normalize(scope);
        if (scopes.isEmpty()) {
            throw new IllegalArgumentException("禁言范围不能为空");
        }
        Duration duration = durationSeconds == null ? null : Duration.ofSeconds(durationSeconds);
        List<Long> ids = dedup(uids);
        BatchResultVO result = new BatchResultVO();
        result.setRequested(ids.size());
        for (Long uid : ids) {
            try {
                muteService.apply(uid, scopes, duration, reason);
                result.addSuccess(uid);
            } catch (Exception e) {
                result.addFailure(uid, brief(e));
            }
        }
        return result;
    }

    /** 批量解除禁言。需 {@code mute.lift}。 */
    @Audit(action = "admin.batch.unmute", targetType = "user")
    public BatchResultVO batchUnmute(List<Long> uids) {
        PermissionService.require(PermKeys.MUTE_LIFT, "无权限批量解除禁言");
        List<Long> ids = dedup(uids);
        BatchResultVO result = new BatchResultVO();
        result.setRequested(ids.size());
        for (Long uid : ids) {
            try {
                muteService.lift(uid);
                result.addSuccess(uid);
            } catch (Exception e) {
                result.addFailure(uid, brief(e));
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 批量删私信 / 删题
    // ------------------------------------------------------------------

    /** 批量删除私信（软删）。需 {@code pm.delete}。 */
    @Audit(action = "admin.batch.pm.delete", targetType = "pm")
    public BatchResultVO batchPmDelete(List<Long> ids0) {
        PermissionService.require(PermKeys.PM_DELETE, "无权限批量删除私信");
        List<Long> ids = dedup(ids0);
        BatchResultVO result = new BatchResultVO();
        result.setRequested(ids.size());
        for (Long id : ids) {
            try {
                pmAdminService.softDelete(id);
                result.addSuccess(id);
            } catch (Exception e) {
                result.addFailure(id, brief(e));
            }
        }
        return result;
    }

    /**
     * 批量删除题目（软删）。需 {@code problem.delete} 或 {@code problem.edit.any}。
     *
     * <p>逐题委托 {@link ProblemService#delete(Long)}：由它按题目归属再次判定
     * （无 {@code problem.edit.any} 者仅能删自己的题），<b>只删有权删的</b>。</p>
     */
    @Audit(action = "admin.batch.problem.delete", targetType = "problem")
    public BatchResultVO batchProblemDelete(List<Long> ids0) {
        PermissionService.requireAny(PermKeys.PROBLEM_DELETE, PermKeys.PROBLEM_EDIT_ANY);
        List<Long> ids = dedup(ids0);
        BatchResultVO result = new BatchResultVO();
        result.setRequested(ids.size());
        for (Long id : ids) {
            try {
                problemService.delete(id);
                result.addSuccess(id);
            } catch (Exception e) {
                result.addFailure(id, brief(e));
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 导出（Excel）
    // ------------------------------------------------------------------

    /** 导出用户为 xlsx。需 {@code user.view}。 */
    @Audit(action = "admin.batch.export.users", targetType = "user")
    public void exportUsers(OutputStream out) throws IOException {
        CurrentUser actor = PermissionService.require(PermKeys.USER_VIEW, "无权限导出用户");
        Long campusId = campusScope.resolve(actor, null, PermKeys.USER_VIEW_SCHOOL);
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(campusId != null, User::getCampusId, campusId)
                .orderByAsc(User::getId)
                .last("LIMIT " + EXPORT_MAX));
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("用户");
            String[] headers = {"ID", "用户名", "真实姓名", "邮箱", "年级", "状态", "站点所有者", "最近登录", "注册时间"};
            writeHeader(wb, sheet, headers);
            int r = 1;
            for (User u : users) {
                Row row = sheet.createRow(r++);
                set(row, 0, u.getId());
                set(row, 1, u.getUsername());
                set(row, 2, u.getRealname());
                set(row, 3, u.getEmail());
                set(row, 4, u.getGrade());
                set(row, 5, statusText(u.getStatus()));
                set(row, 6, Boolean.TRUE.equals(u.getIsOwner()) ? "是" : "");
                set(row, 7, fmt(u.getLastLoginAt()));
                set(row, 8, fmt(u.getCreatedAt()));
            }
            wb.write(out);
        }
    }

    /** 导出提交记录为 xlsx。需 {@code record.view.staff}。 */
    @Audit(action = "admin.batch.export.records", targetType = "record")
    public void exportRecords(OutputStream out) throws IOException {
        CurrentUser actor = PermissionService.require(PermKeys.RECORD_VIEW_STAFF, "无权限导出提交记录");
        Long campusId = campusScope.resolve(actor, null, PermKeys.RECORD_VIEW_SCHOOL);
        List<Record> records = recordMapper.selectList(new LambdaQueryWrapper<Record>()
                .apply(campusId != null, "user_id IN (SELECT id FROM users WHERE campus_id = {0})", campusId)
                .orderByDesc(Record::getId)
                .last("LIMIT " + EXPORT_MAX));
        Map<Long, String> usernames = loadUsernames(records);
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("提交记录");
            String[] headers = {"ID", "用户ID", "用户名", "题目ID", "比赛ID",
                    "语言", "标准", "状态", "得分", "耗时(ms)", "内存(KB)", "提交时间"};
            writeHeader(wb, sheet, headers);
            int r = 1;
            for (Record rec : records) {
                Row row = sheet.createRow(r++);
                set(row, 0, rec.getId());
                set(row, 1, rec.getUserId());
                set(row, 2, rec.getUserId() == null ? null : usernames.get(rec.getUserId()));
                set(row, 3, rec.getProblemId());
                set(row, 4, rec.getContestId());
                set(row, 5, rec.getLanguage());
                set(row, 6, rec.getStd());
                set(row, 7, rec.getStatus());
                set(row, 8, rec.getScore());
                set(row, 9, rec.getTimeMs());
                set(row, 10, rec.getMemoryKb());
                set(row, 11, fmt(rec.getCreatedAt()));
            }
            wb.write(out);
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /** 去重（保序，忽略 null）。 */
    private static List<Long> dedup(List<Long> in) {
        Set<Long> set = new LinkedHashSet<>();
        if (in != null) {
            for (Long id : in) {
                if (id != null) {
                    set.add(id);
                }
            }
        }
        return new ArrayList<>(set);
    }

    /** 批量回填用户名（分片，避免 IN 过大）。 */
    private Map<Long, String> loadUsernames(List<Record> records) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Record rec : records) {
            if (rec.getUserId() != null) {
                ids.add(rec.getUserId());
            }
        }
        Map<Long, String> map = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        List<Long> all = new ArrayList<>(ids);
        for (int i = 0; i < all.size(); i += CHUNK) {
            List<Long> part = all.subList(i, Math.min(all.size(), i + CHUNK));
            try {
                for (User u : userMapper.selectBatchIds(part)) {
                    map.put(u.getId(), u.getUsername());
                }
            } catch (Exception ignored) {
                // 用户名回填失败不影响导出
            }
        }
        return map;
    }

    private static void writeHeader(XSSFWorkbook wb, Sheet sheet, String[] headers) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        Row row = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(style);
            sheet.setColumnWidth(i, Math.min(255 * 256, Math.max(12, headers[i].length() + 4) * 256));
        }
    }

    private static void set(Row row, int idx, Object value) {
        Cell cell = row.createCell(idx);
        if (value == null) {
            cell.setCellValue("");
        } else if (value instanceof Number n) {
            cell.setCellValue(n.doubleValue());
        } else {
            cell.setCellValue(String.valueOf(value));
        }
    }

    private static String statusText(Integer status) {
        if (status == null) {
            return "";
        }
        return status == 0 ? "正常" : "禁用";
    }

    private static String fmt(OffsetDateTime dt) {
        return dt == null ? "" : dt.format(TS);
    }

    /** 失败原因简述（取异常 message，回退类名）。 */
    private static String brief(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return msg.length() > 300 ? msg.substring(0, 300) : msg;
    }
}
