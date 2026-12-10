package com.ojtime.web.record.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 提交答案题（answer）多文件提交的存储与读取（阶段64）。
 *
 * <p><b>落地约定</b>：单文件提交沿用旧格式（{@code code.txt} 即答案全文）；
 * 多文件提交在提交目录下额外写一个 sidecar 文件 {@link #SIDECAR_NAME}，
 * 内容为 JSON 数组 {@code [{"name": "...", "content": "..."}]}。
 * 判题时：存在 sidecar → 按多文件读取；否则把 {@code code.txt} 当作单个文件
 * （与旧单文本提交完全兼容）。</p>
 *
 * <p>纯逻辑 + 文件 IO，便于单测。</p>
 */
public final class AnswerFiles {

    /** 多文件 sidecar 文件名（与 code.txt 同目录）。 */
    public static final String SIDECAR_NAME = "answer-files.json";

    /** 最多答案文件数。 */
    public static final int MAX_FILES = 20;
    /** 单个文件内容最大字符数。 */
    public static final int MAX_FILE_CHARS = 100_000;
    /** 全部文件内容合计最大字符数。 */
    public static final int MAX_TOTAL_CHARS = 500_000;
    /** 文件名最大长度。 */
    public static final int MAX_NAME_LENGTH = 128;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AnswerFiles() {
    }

    /** 单个答案文件（文件名 + 内容）。 */
    public record Entry(String name, String content) {
    }

    /** sidecar 文件路径（与给定的答案文件同目录）。 */
    public static Path sidecarPath(Path codeFile) {
        return codeFile.resolveSibling(SIDECAR_NAME);
    }

    /** 序列化答案文件列表为 JSON。 */
    public static String toJson(List<Entry> entries) {
        try {
            return MAPPER.writeValueAsString(entries);
        } catch (Exception e) {
            throw new IllegalStateException("序列化答案文件失败: " + e.getMessage(), e);
        }
    }

    /** 反序列化 sidecar JSON 为答案文件列表。 */
    public static List<Entry> fromJson(String json) throws IOException {
        return MAPPER.readValue(json, new TypeReference<List<Entry>>() {
        });
    }

    /**
     * 渲染为人类可读文本（供提交详情页展示 {@code code.txt} 内容）。
     * 单文件时直接返回内容本身，保持旧观感。
     */
    public static String render(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        if (entries.size() == 1) {
            String c = entries.get(0).content();
            return c == null ? "" : c;
        }
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (Entry e : entries) {
            String name = (e.name() == null || e.name().isBlank())
                    ? ("答案文件 " + i)
                    : e.name().trim();
            sb.append("===== ").append(name).append(" =====\n");
            sb.append(e.content() == null ? "" : e.content());
            if (i < entries.size()) {
                sb.append('\n');
            }
            i++;
        }
        return sb.toString();
    }

    /**
     * 读取某次提交的「答案内容列表」：存在 sidecar → 多文件；否则读 {@code codeFile} 单文件。
     *
     * @param codeFile 提交答案文件（{@code code.txt}）的绝对路径
     * @return 每个元素的文本（判题时对每个 case 取「命中任一即 AC」）
     * @throws IOException 读取失败
     */
    public static List<String> readContents(Path codeFile) throws IOException {
        Path side = sidecarPath(codeFile);
        if (Files.isRegularFile(side)) {
            List<Entry> entries = fromJson(Files.readString(side, StandardCharsets.UTF_8));
            List<String> out = new ArrayList<>();
            for (Entry e : entries) {
                out.add(e.content() == null ? "" : e.content());
            }
            if (!out.isEmpty()) {
                return out;
            }
        }
        return List.of(Files.readString(codeFile, StandardCharsets.UTF_8));
    }
}
