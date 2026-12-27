package com.ojtime.web.admin;

import com.ojtime.web.admin.dto.UserImportPreviewVO;
import com.ojtime.web.campus.CampusService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.record.mapper.UserMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.record.entity.User;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserImportCultureClassTest {

    @Test
    void parserSupportsEnglishAndChineseHeaders() {
        UserImportParser parser = new UserImportParser();

        var p1 = parser.parseCsv("username,email,culture_class\nstu1,stu1@example.com,高一3班\n");
        assertEquals("高一3班", p1.rows.getFirst().cultureClass);

        var p2 = parser.parseCsv("username,email,文化课班级\nstu2,stu2@example.com,初二5班\n");
        assertEquals("初二5班", p2.rows.getFirst().cultureClass);

        var p3 = parser.parseCsv("username,email,行政班\nstu3,stu3@example.com,高二1班\n");
        assertEquals("高二1班", p3.rows.getFirst().cultureClass);
    }

    @Test
    void importerRejectsOverlongAndControlCharCultureClass() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
        UserMapper userMapper = mock(UserMapper.class);
        when(userMapper.selectList(any())).thenReturn(List.of());
        UserImportImporter importer = new UserImportImporter(
                userMapper, mock(PasswordEncoder.class), mock(GradeService.class),
                mock(ClazzService.class), mock(RealnameService.class),
                mock(CampusService.class), mock(CampusScope.class));

        UserImportParser.RawRow ok = new UserImportParser.RawRow();
        ok.row = 2;
        ok.username = "stu_ok";
        ok.email = "ok@example.com";
        ok.cultureClass = " 高一3班 ";

        UserImportParser.RawRow tooLong = new UserImportParser.RawRow();
        tooLong.row = 3;
        tooLong.username = "stu_long";
        tooLong.email = "long@example.com";
        tooLong.cultureClass = "班".repeat(33);

        UserImportParser.RawRow ctrl = new UserImportParser.RawRow();
        ctrl.row = 4;
        ctrl.username = "stu_ctrl";
        ctrl.email = "ctrl@example.com";
        ctrl.cultureClass = "高一\t3班";

        UserImportPreviewVO preview = new UserImportPreviewVO();
        importer.validateInto(List.of(ok, tooLong, ctrl), preview);
        assertEquals(1, preview.getValid().size());
        assertEquals("高一3班", preview.getValid().getFirst().getCultureClass());
        assertEquals(2, preview.getInvalid().size());
    }
}
