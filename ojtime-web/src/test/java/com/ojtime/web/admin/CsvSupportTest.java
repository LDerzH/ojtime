package com.ojtime.web.admin;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link CsvSupport} 单元测试（阶段37）：覆盖 BOM、引号转义、字段内换行、空行、行号。
 */
class CsvSupportTest {

    @Test
    void stripsBomAndParsesBasic() {
        String text = "\uFEFFusername,realname,grade\nzhangsan,张三,高一\nlisi,李四,高一\n";
        List<CsvSupport.Record> rs = CsvSupport.parse(text);
        assertEquals(3, rs.size());
        assertEquals(List.of("username", "realname", "grade"), rs.get(0).cells());
        assertEquals(List.of("zhangsan", "张三", "高一"), rs.get(1).cells());
        assertEquals(2, rs.get(1).line());
        assertEquals(3, rs.get(2).line());
    }

    @Test
    void parsesQuotedCommaAndEscapedQuote() {
        String text = "a,b\n\"x,y\",\"say \"\"hi\"\"\"\n";
        List<CsvSupport.Record> rs = CsvSupport.parse(text);
        assertEquals(2, rs.size());
        assertEquals("x,y", rs.get(1).cells().get(0));
        assertEquals("say \"hi\"", rs.get(1).cells().get(1));
    }

    @Test
    void parsesEmbeddedNewlineInQuotes() {
        String text = "a,b\n\"line1\nline2\",z\n";
        List<CsvSupport.Record> rs = CsvSupport.parse(text);
        assertEquals(2, rs.size());
        assertEquals("line1\nline2", rs.get(1).cells().get(0));
        // 第二条记录起始行号按物理行计（首字段在物理第 2 行）
        assertEquals(2, rs.get(1).line());
    }

    @Test
    void skipsBlankRecordsAndHandlesCrlf() {
        String text = "a,b\r\n1,2\r\n\r\n3,4\r\n";
        List<CsvSupport.Record> rs = CsvSupport.parse(text);
        assertEquals(3, rs.size());
        assertEquals(List.of("3", "4"), rs.get(2).cells());
        assertEquals(2, rs.get(1).line()); // 表头 1、数据 2
        assertEquals(4, rs.get(2).line()); // 空行 3、数据 4（空行已跳过）
    }

    @Test
    void keepsEmptyTrailingField() {
        String text = "a,b,c\n1,,\n";
        List<CsvSupport.Record> rs = CsvSupport.parse(text);
        assertEquals(List.of("1", "", ""), rs.get(1).cells());
    }
}
