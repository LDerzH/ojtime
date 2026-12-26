package com.ojtime.web.admin;

import com.ojtime.web.admin.dto.UserImportResultVO;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link UserImportImporter} 阶段50 改造测试（Mockito，不连库）。
 *
 * <p>覆盖：年级 / 班级名匹配 → 委托 {@link RealnameService#assignInitialRealname}；
 * 匹配不上 → 忽略字段 + warning，不整行失败。</p>
 */
class UserImportImporterTest {

    private UserMapper userMapper;
    private PasswordEncoder passwordEncoder;
    private GradeService gradeService;
    private ClazzService clazzService;
    private RealnameService realnameService;
    private UserImportImporter importer;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        passwordEncoder = mock(PasswordEncoder.class);
        gradeService = mock(GradeService.class);
        clazzService = mock(ClazzService.class);
        realnameService = mock(RealnameService.class);
        importer = new UserImportImporter(userMapper, passwordEncoder, gradeService, clazzService, realnameService, mock(com.ojtime.web.campus.CampusService.class), mock(com.ojtime.web.clazz.CampusScope.class));

        when(passwordEncoder.encode(anyString())).thenReturn("H");
        when(userMapper.insertIgnore(anyString(), anyString(), any(), any(), any(), anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(1);

        // selectList 调用顺序：① 预取用户名 ② 预取邮箱 → 空；之后为 findUser → 返回新建用户
        AtomicInteger n = new AtomicInteger();
        when(userMapper.selectList(any())).thenAnswer(inv -> {
            int i = n.getAndIncrement();
            if (i < 2) {
                return List.of();
            }
            User u = new User();
            u.setId(100L + i);
            return List.of(u);
        });
    }

    private static UserImportParser.RawRow row(String username, String realname, String grade, String clazz) {
        UserImportParser.RawRow r = new UserImportParser.RawRow();
        r.row = 2;
        r.username = username;
        r.email = username + "@example.com";
        r.password = "";
        r.realname = realname;
        r.grade = grade;
        r.clazz = clazz;
        return r;
    }

    @Test
    void 实名加年级匹配_委托统一方法并传已匹配id() {
        when(gradeService.findEnabledIdByName("高一")).thenReturn(5L);
        when(clazzService.findIdByName("高一A班")).thenReturn(9L);
        when(realnameService.assignInitialRealname(anyLong(), any(), any(), any())).thenReturn(true);

        List<UserImportParser.RawRow> rows = new ArrayList<>();
        rows.add(row("stu1", "张三", "高一", "高一A班"));

        UserImportResultVO res = importer.doImport(rows);

        assertEquals(1, res.getInserted());
        verify(realnameService).assignInitialRealname(anyLong(), eq("张三"), eq(5L), eq(9L));
        assertTrue(res.getWarnings().isEmpty(), "匹配成功不应有 warning");
    }

    @Test
    void 年级匹配不上_忽略字段并记warning但不失败() {
        when(gradeService.findEnabledIdByName("不存在")).thenReturn(null);
        when(clazzService.findIdByName("高一A班")).thenReturn(9L);
        when(realnameService.assignInitialRealname(anyLong(), any(), any(), any())).thenReturn(false);

        List<UserImportParser.RawRow> rows = new ArrayList<>();
        rows.add(row("stu2", "李四", "不存在", "高一A班"));

        UserImportResultVO res = importer.doImport(rows);

        assertEquals(1, res.getInserted());
        assertTrue(res.getFailed().isEmpty(), "匹配不上不应整行失败");
        // 年级作为 null 传入（忽略），班级仍传入
        verify(realnameService).assignInitialRealname(anyLong(), eq("李四"), isNull(), eq(9L));
        assertTrue(res.getWarnings().stream().anyMatch(w -> w.contains("年级")),
                "应给出年级未匹配 warning");
    }

    @Test
    void 班级匹配不上_忽略并给warning() {
        when(gradeService.findEnabledIdByName("高一")).thenReturn(5L);
        when(clazzService.findIdByName("不存在班")).thenReturn(null);
        when(realnameService.assignInitialRealname(anyLong(), any(), any(), any())).thenReturn(true);

        List<UserImportParser.RawRow> rows = new ArrayList<>();
        rows.add(row("stu3", "王五", "高一", "不存在班"));

        UserImportResultVO res = importer.doImport(rows);

        assertTrue(res.getWarnings().stream().anyMatch(w -> w.contains("班级")),
                "应给出班级未匹配 warning");
        assertFalse(res.getWarnings().stream().anyMatch(w -> w.contains("年级")),
                "年级匹配成功不应有年级 warning");
    }
}
