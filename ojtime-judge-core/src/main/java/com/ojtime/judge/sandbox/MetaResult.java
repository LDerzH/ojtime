package com.ojtime.judge.sandbox;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * isolate --meta 文件的解析结果。
 *
 * <p>meta 文件为 key:value 文本（每行一条），isolate 2.7 实际字段如下（实测）：
 * <pre>
 * time:0.148           # CPU 时间，单位秒（浮点，非毫秒！）
 * time-wall:0.154      # 墙钟时间，单位秒（注意字段名是 time-wall，不是 wall-time）
 * max-rss:131712       # 最大常驻内存，单位 KB
 * cg-mem:131072        # cgroup 内存峰值，单位 KB
 * exitcode:0           # 退出码（被信号/超时杀死时该字段缺失）
 * exitsig:9            # 终止信号（仅被信号杀死时存在）
 * status:SG            # 状态：缺省=正常，RE/SG/TO/XX
 * message:...          # 附加说明
 * cg-oom-killed:1      # cgroup OOM 强杀标记（仅 OOM 时存在）
 * </pre></p>
 */
public class MetaResult {

    /** 所有原始字段，key 为 meta 字段名（如 "time-wall"、"cg-oom-killed"） */
    private final Map<String, String> fields = new LinkedHashMap<>();

    /** CPU 时间（毫秒），来自字段 time（秒，浮点） */
    private int timeMs;

    /** 墙钟时间（毫秒），来自字段 time-wall（秒，浮点） */
    private int wallMs;

    /** cgroup 内存峰值（KB），来自字段 cg-mem */
    private int cgMemKb;

    /** 进程退出码，来自字段 exitcode（缺失时为 0） */
    private int exitCode;

    /** 终止信号，来自字段 exitsig（缺失时为 0） */
    private int exitSig;

    /** isolate 状态码：RE / SG / TO / XX，空串表示正常结束 */
    private String status = "";

    /** 附加消息，来自字段 message */
    private String message = "";

    /** 是否被 cgroup OOM 强杀，字段 cg-oom-killed == 1 */
    private boolean cgOomKilled;

    /**
     * 从 meta 文件文本解析。
     *
     * @param content meta 文件完整内容
     * @return 解析结果
     */
    public static MetaResult parse(String content) {
        MetaResult meta = new MetaResult();
        if (content == null) {
            return meta;
        }
        for (String line : content.split("\n")) {
            int idx = line.indexOf(':');
            if (idx <= 0) {
                continue;
            }
            String key = line.substring(0, idx).trim();
            String value = line.substring(idx + 1).trim();
            meta.fields.put(key, value);
        }
        meta.timeMs = meta.parseTimeMs("time");
        meta.wallMs = meta.parseTimeMs("time-wall");
        meta.cgMemKb = meta.parseInt("cg-mem");
        meta.exitCode = meta.parseInt("exitcode");
        meta.exitSig = meta.parseInt("exitsig");
        meta.status = meta.fields.getOrDefault("status", "");
        meta.message = meta.fields.getOrDefault("message", "");
        meta.cgOomKilled = "1".equals(meta.fields.get("cg-oom-killed"));
        return meta;
    }

    private int parseInt(String key) {
        String v = fields.get(key);
        if (v == null || v.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 解析秒（浮点）字段并转换为毫秒（四舍五入）。 */
    private int parseTimeMs(String key) {
        String v = fields.get(key);
        if (v == null || v.isEmpty()) {
            return 0;
        }
        try {
            return (int) Math.round(Double.parseDouble(v) * 1000.0);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public Map<String, String> getFields() {
        return fields;
    }

    public int getTimeMs() {
        return timeMs;
    }

    public int getWallMs() {
        return wallMs;
    }

    public int getCgMemKb() {
        return cgMemKb;
    }

    public int getExitCode() {
        return exitCode;
    }

    public int getExitSig() {
        return exitSig;
    }

    public String getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public boolean isCgOomKilled() {
        return cgOomKilled;
    }
}
