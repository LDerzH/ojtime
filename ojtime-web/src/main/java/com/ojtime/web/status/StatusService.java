package com.ojtime.web.status;

import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.status.dto.CompilerVO;
import com.ojtime.web.status.dto.JoVO;
import com.ojtime.web.status.dto.QueueVO;
import com.ojtime.web.status.dto.StatusVO;
import com.ojtime.web.status.dto.TodayVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 站点实时状态服务（阶段28）。
 *
 * <p>数据来源均为本地、只读：</p>
 * <ul>
 *   <li>{@code jo}：调度器与 Web 同进程，服务能响应即视为在线；队列里有 JUDGING 则视为忙碌。
 *       故取值恒为 {@code online} / {@code busy}（{@code offline} 仅前端兜底展示）。</li>
 *   <li>{@code queue}：{@code record} 表中 WAITING / JUDGING 条数。</li>
 *   <li>{@code compilers}：探测本机 {@code g++ / python3 / java} 版本，失败给名称即可，不抛异常。</li>
 *   <li>{@code today}：今日（Asia/Shanghai 自然日）提交数 / AC 数。</li>
 * </ul>
 */
@Service
public class StatusService {

    private static final Logger log = LoggerFactory.getLogger(StatusService.class);

    /** 编译器版本探测结果缓存有效期（毫秒）：避免高频轮询反复起子进程。 */
    private static final long PROBE_TTL_MS = 5 * 60 * 1000L;

    /** 版本号提取：首个 x.y 或 x.y.z 形态。 */
    private static final Pattern VERSION = Pattern.compile("(\\d+(?:\\.\\d+)+)");

    private final RecordMapper recordMapper;

    private final SystemSettingService settingService;

    private volatile List<CompilerVO> compilerCache;
    private volatile long lastProbeAt = 0L;

    public StatusService(RecordMapper recordMapper, SystemSettingService settingService) {
        this.recordMapper = recordMapper;
        this.settingService = settingService;
    }

    /** 组装一次状态快照。 */
    public StatusVO snapshot() {
        long waiting = recordMapper.countByStatus("WAITING");
        long judging = recordMapper.countByStatus("JUDGING");

        StatusVO vo = new StatusVO();
        vo.setJo(new JoVO(judging > 0 ? "busy" : "online"));
        vo.setQueue(new QueueVO(waiting, judging));
        vo.setCompilers(compilers());
        vo.setToday(new TodayVO(recordMapper.countTodaySubmit(), recordMapper.countTodayAc()));
        vo.setConcurrency(concurrency());
        vo.setGeneratedAt(OffsetDateTime.now().toString());
        return vo;
    }

    /** 当前判题并发数（读配置 judge.scheduler.concurrency，默认 1）。 */
    private int concurrency() {
        try {
            String v = settingService.getRaw("judge.scheduler.concurrency");
            if (v != null && !v.isBlank()) {
                return Math.max(1, Integer.parseInt(v.trim()));
            }
        } catch (Exception ignored) {
            // 配置缺失/异常时兜底 1
        }
        return 1;
    }

    // ------------------------------------------------------------------
    // 编译器版本探测（带缓存，失败不崩）
    // ------------------------------------------------------------------

    private List<CompilerVO> compilers() {
        long now = System.currentTimeMillis();
        List<CompilerVO> cached = compilerCache;
        if (cached != null && now - lastProbeAt < PROBE_TTL_MS) {
            return cached;
        }
        List<CompilerVO> probed = probe();
        compilerCache = probed;
        lastProbeAt = now;
        return probed;
    }

    private List<CompilerVO> probe() {
        List<CompilerVO> list = new ArrayList<>(3);
        list.add(probeOne("g++", List.of("g++", "--version")));
        list.add(probeOne("python", List.of("python3", "--version")));
        list.add(probeOne("java", List.of("java", "-version")));
        return list;
    }

    private CompilerVO probeOne(String name, List<String> cmd) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String out;
            try (var in = p.getInputStream()) {
                out = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return new CompilerVO(name, null);
            }
            return new CompilerVO(name, extractVersion(out));
        } catch (Exception e) {
            log.debug("探测 {} 版本失败: {}", name, e.getMessage());
            return new CompilerVO(name, null);
        }
    }

    private static String extractVersion(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher m = VERSION.matcher(text);
        return m.find() ? m.group(1) : null;
    }
}
