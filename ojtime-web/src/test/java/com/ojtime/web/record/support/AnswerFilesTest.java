package com.ojtime.web.record.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 提交答案题多文件存储/读取（阶段64）单元测试。
 */
class AnswerFilesTest {

    @Test
    void render_singleFileReturnsContentAsIs() {
        String text = "line1\nline2";
        assertEquals(text, AnswerFiles.render(List.of(new AnswerFiles.Entry("a.txt", text))));
    }

    @Test
    void render_multiFileIncludesNameAndContent() {
        String out = AnswerFiles.render(List.of(
                new AnswerFiles.Entry("a.txt", "AAA"),
                new AnswerFiles.Entry(null, "BBB")));
        assertTrue(out.contains("===== a.txt ====="));
        assertTrue(out.contains("AAA"));
        // 无名文件用默认名
        assertTrue(out.contains("答案文件 2"));
        assertTrue(out.contains("BBB"));
    }

    @Test
    void render_emptyOrNullIsEmpty() {
        assertEquals("", AnswerFiles.render(null));
        assertEquals("", AnswerFiles.render(List.of()));
    }

    @Test
    void jsonRoundTrip() throws Exception {
        List<AnswerFiles.Entry> entries = List.of(
                new AnswerFiles.Entry("one.txt", "1"),
                new AnswerFiles.Entry("two.txt", "2\n3"));
        String json = AnswerFiles.toJson(entries);
        List<AnswerFiles.Entry> back = AnswerFiles.fromJson(json);
        assertEquals(2, back.size());
        assertEquals("one.txt", back.get(0).name());
        assertEquals("1", back.get(0).content());
        assertEquals("two.txt", back.get(1).name());
        assertEquals("2\n3", back.get(1).content());
    }

    @Test
    void readContents_singleFileWhenNoSidecar(@TempDir Path dir) throws Exception {
        Path code = dir.resolve("code.txt");
        Files.writeString(code, "hello", StandardCharsets.UTF_8);
        assertFalse(Files.exists(AnswerFiles.sidecarPath(code)));
        List<String> contents = AnswerFiles.readContents(code);
        assertEquals(List.of("hello"), contents);
    }

    @Test
    void readContents_multiFileWhenSidecarPresent(@TempDir Path dir) throws Exception {
        Path code = dir.resolve("code.txt");
        Files.writeString(code, AnswerFiles.render(List.of(
                new AnswerFiles.Entry("a", "AAA"),
                new AnswerFiles.Entry("b", "BBB"))), StandardCharsets.UTF_8);
        Files.writeString(AnswerFiles.sidecarPath(code),
                AnswerFiles.toJson(List.of(
                        new AnswerFiles.Entry("a", "AAA"),
                        new AnswerFiles.Entry("b", "BBB"))),
                StandardCharsets.UTF_8);

        List<String> contents = AnswerFiles.readContents(code);
        assertEquals(2, contents.size());
        assertEquals("AAA", contents.get(0));
        assertEquals("BBB", contents.get(1));
    }

    @Test
    void readContents_emptySidecarFallsBackToCodeFile(@TempDir Path dir) throws Exception {
        Path code = dir.resolve("code.txt");
        Files.writeString(code, "fallback", StandardCharsets.UTF_8);
        Files.writeString(AnswerFiles.sidecarPath(code), "[]", StandardCharsets.UTF_8);
        assertEquals(List.of("fallback"), AnswerFiles.readContents(code));
    }

    @Test
    void sidecarPathLivesNextToCodeFile() {
        Path code = Path.of("/data/submissions/9/code.txt");
        assertEquals(Path.of("/data/submissions/9/" + AnswerFiles.SIDECAR_NAME),
                AnswerFiles.sidecarPath(code));
    }
}
