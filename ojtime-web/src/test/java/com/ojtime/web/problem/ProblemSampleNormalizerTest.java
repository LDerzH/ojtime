package com.ojtime.web.problem;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProblemSampleNormalizerTest {

    @Test
    void normalizesBareFencesUnderChineseHeadings() {
        String in = """
                ### 样例输入
                ```
                1 2
                ```
                ### 样例输出
                ```
                3
                ```
                ### 样例输入 #2
                ```
                10 20
                ```
                ### 样例输出 #2
                ```
                30
                ```
                """;
        String expected = """
                ### 样例输入
                ```input1
                1 2
                ```
                ### 样例输出
                ```output1
                3
                ```
                ### 样例输入 #2
                ```input2
                10 20
                ```
                ### 样例输出 #2
                ```output2
                30
                ```
                """;
        assertEquals(expected, ProblemSampleNormalizer.normalize(in));
    }

    @Test
    void normalizesBareFencesUnderMarkdownInputOutputHeadings() {
        String in = """
                ##### input
                ```
                5
                ```
                ##### output
                ```
                120
                ```
                """;
        String expected = """
                ##### input
                ```input1
                5
                ```
                ##### output
                ```output1
                120
                ```
                """;
        assertEquals(expected, ProblemSampleNormalizer.normalize(in));

        String colonIn = "输入：\n```\na\n```\n输出：\n```\nb\n```\n";
        String colonExpected = "输入：\n```input1\na\n```\n输出：\n```output1\nb\n```\n";
        assertEquals(colonExpected, ProblemSampleNormalizer.normalize(colonIn));
    }

    @Test
    void onlyNormalizesSampleBareFencesWhenMixedWithNonSampleFences() {
        String in = """
                你需要实现的函数：
                ```
                int solve(int x);
                ```
                ### 样例输入
                ```
                1
                ```
                ### 样例输出
                ```
                2
                ```
                """;
        String expected = """
                你需要实现的函数：
                ```
                int solve(int x);
                ```
                ### 样例输入
                ```input1
                1
                ```
                ### 样例输出
                ```output1
                2
                ```
                """;
        assertEquals(expected, ProblemSampleNormalizer.normalize(in));
    }

    @Test
    void normalizesUnnumberedInputOutputBlocks() {
        String in = "```input\n1\n```\n```output\n2\n```\n```input\n3\n```\n```output\n4\n```\n";
        String expected = "```input1\n1\n```\n```output1\n2\n```\n```input2\n3\n```\n```output2\n4\n```\n";
        assertEquals(expected, ProblemSampleNormalizer.normalize(in));
    }

    @Test
    void renumbersDuplicateNumberedSampleBlocks() {
        String in = """
                ```input1
                a
                ```
                ```output1
                b
                ```
                ```input1
                c
                ```
                ```output1
                d
                ```
                ```input1
                e
                ```
                ```output1
                f
                ```
                """;
        String expected = """
                ```input1
                a
                ```
                ```output1
                b
                ```
                ```input2
                c
                ```
                ```output2
                d
                ```
                ```input3
                e
                ```
                ```output3
                f
                ```
                """;
        assertEquals(expected, ProblemSampleNormalizer.normalize(in));
    }

    @Test
    void preservesCanonicalAndAmbiguousContent() {
        String valid = "```input1\n1\n```\n```output1\n2\n```\n";
        assertEquals(valid, ProblemSampleNormalizer.normalize(valid));

        String mismatched = "### 样例输入\n```\n1\n```\n### 样例输入 #2\n```\n2\n```\n### 样例输出\n```\n3\n```\n";
        assertEquals(mismatched, ProblemSampleNormalizer.normalize(mismatched));

        String nonSample = "示例代码：\n```\nint x = 1;\n```\n";
        assertEquals(nonSample, ProblemSampleNormalizer.normalize(nonSample));
    }
}
