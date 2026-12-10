package com.ojtime.web.train;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.clazz.entity.ClassSchedule;
import com.ojtime.web.clazz.mapper.ClassScheduleMapper;
import com.ojtime.web.train.entity.TrainNode;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 训练节点日期编排：按班级上课时间（class_schedule）自动计算每个课次的日期，
 * 写入 {@link TrainNode#getDeadline()}。
 *
 * <p>规则：从「今天」开始向后找，按班级所有上课时间段（周一~周日）依次排课；
 * 第 seq 次课 = 从今天起第 seq 个上课日，截止时间 = 该上课日的结束时间。</p>
 */
@Service
public class TrainScheduleService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final ClassScheduleMapper classScheduleMapper;

    public TrainScheduleService(ClassScheduleMapper classScheduleMapper) {
        this.classScheduleMapper = classScheduleMapper;
    }

    /** 班级的上课时间段（按星期+开始时间排序）。 */
    public List<ClassSchedule> schedulesOf(Long clazzId) {
        if (clazzId == null) {
            return new ArrayList<>();
        }
        return classScheduleMapper.selectList(new LambdaQueryWrapper<ClassSchedule>()
                .eq(ClassSchedule::getClassId, clazzId)
                .orderByAsc(ClassSchedule::getDayOfWeek)
                .orderByAsc(ClassSchedule::getStartTime));
    }

    public boolean hasSchedules(Long clazzId) {
        return !schedulesOf(clazzId).isEmpty();
    }

    /**
     * 计算每个课次的截止时间：返回 seq → deadline（从 1 开始连续）。
     *
     * <p>排序规则：先按星期（1~7），同一天内按开始时间；轮转推进。</p>
     */
    public Map<Integer, OffsetDateTime> computeDeadlines(Long clazzId, int lessonCount) {
        Map<Integer, OffsetDateTime> out = new java.util.LinkedHashMap<>();
        List<ClassSchedule> schedules = schedulesOf(clazzId);
        if (schedules.isEmpty() || lessonCount <= 0) {
            return out;
        }
        schedules.sort(Comparator
                .comparing((ClassSchedule s) -> s.getDayOfWeek() == null ? 8 : s.getDayOfWeek())
                .thenComparing(s -> s.getStartTime() == null ? "99:99" : s.getStartTime()));
        LocalDate today = LocalDate.now(ZONE);
        int seq = 1;
        LocalDate cursor = today;
        int guard = 0;
        while (seq <= lessonCount && guard < 3650) {
            DayOfWeek dow = cursor.getDayOfWeek();
            int dowValue = dow.getValue(); // 1=周一 … 7=周日
            for (ClassSchedule s : schedules) {
                if (seq > lessonCount) {
                    break;
                }
                if (s.getDayOfWeek() != null && s.getDayOfWeek() == dowValue) {
                    LocalTime end = parseTime(s.getEndTime());
                    if (end == null) {
                        continue;
                    }
                    out.put(seq++, cursor.atTime(end).atZone(ZONE).toOffsetDateTime());
                }
            }
            cursor = cursor.plusDays(1);
            guard++;
        }
        return out;
    }

    /**
     * 把班级上课时间应用到计划的「已有节点」：仅覆盖 deadline 为空的节点（保留教师手动调整过的日期）。
     *
     * @return 被填充的节点数
     */
    public int fillDeadlines(Long clazzId, List<TrainNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return 0;
        }
        Map<Integer, OffsetDateTime> dl = computeDeadlines(clazzId, nodes.size() + 200);
        int count = 0;
        for (TrainNode n : nodes) {
            if (n.getDeadline() != null || n.getSeq() == null) {
                continue;
            }
            OffsetDateTime d = dl.get(n.getSeq());
            if (d != null) {
                n.setDeadline(d);
                count++;
            }
        }
        return count;
    }

    private static LocalTime parseTime(String t) {
        if (t == null || t.isBlank()) {
            return null;
        }
        try {
            String[] p = t.trim().split(":");
            int h = Integer.parseInt(p[0]);
            int m = p.length > 1 ? Integer.parseInt(p[1]) : 0;
            if (h < 0 || h > 23 || m < 0 || m > 59) {
                return null;
            }
            return LocalTime.of(h, m);
        } catch (Exception e) {
            return null;
        }
    }
}
