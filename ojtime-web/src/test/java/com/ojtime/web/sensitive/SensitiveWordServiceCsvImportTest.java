package com.ojtime.web.sensitive;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.sensitive.dto.SensitiveImportResultVO;
import com.ojtime.web.sensitive.dto.SensitiveWordStatsVO;
import com.ojtime.web.sensitive.entity.SensitiveWord;
import com.ojtime.web.sensitive.mapper.SensitiveAllowWordMapper;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 敏感词 CSV 导入（{@link SensitiveWordService#importCsv} / {@link SensitiveWordService#exportCsv} /
 * {@link SensitiveWordService#wordStats}）单测，全程使用 Mockito，不依赖数据库。
 */
class SensitiveWordServiceCsvImportTest {

    private SensitiveWordMapper wordMapper;
    private SensitiveWordLogMapper wordLogMapper;
    private SensitiveWordService service;

    @BeforeEach
    void setUp() {
        wordMapper = mock(SensitiveWordMapper.class);
        wordLogMapper = mock(SensitiveWordLogMapper.class);
        service = new SensitiveWordService(wordMapper, mock(SensitiveAllowWordMapper.class),
                mock(SensitiveHitLogMapper.class), wordLogMapper, mock(SensitiveSettings.class),
                mock(SensitiveEnforcer.class), mock(UserMapper.class), mock(RolePermissionResolver.class));
        CurrentUser cu = new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.SENSITIVE_MANAGE));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void noExistingRows() {
        when(wordMapper.selectCount(any())).thenReturn(0L);
        when(wordMapper.selectOne(any())).thenReturn(null);
        when(wordMapper.insert(any(SensitiveWord.class))).thenReturn(1);
    }

    @Test
    void merge_解析BOM_表头_引号_默认值() {
        noExistingRows();
        String csv = "\uFEFFword,level,enabled,remark\n"
                + "坏词甲,3,true,辱骂\n"
                + "广告词乙,2,1,\"广告,引流\"\n"
                + "轻微词丙,,false,提示\n"
                + "默认级词丁\n";

        SensitiveImportResultVO r = service.importCsv(csv, "merge");

        assertThat(r.getMode()).isEqualTo("merge");
        assertThat(r.getInserted()).isEqualTo(4);
        assertThat(r.getSkipped()).isZero();
        assertThat(r.getErrors()).isEmpty();

        ArgumentCaptor<SensitiveWord> cap = ArgumentCaptor.forClass(SensitiveWord.class);
        verify(wordMapper, times(4)).insert(cap.capture());
        List<SensitiveWord> saved = cap.getAllValues();
        assertThat(saved.get(0).getWord()).isEqualTo("坏词甲");
        assertThat(saved.get(0).getLevel()).isEqualTo(3);
        assertThat(saved.get(0).getEnabled()).isTrue();
        assertThat(saved.get(0).getRemark()).isEqualTo("辱骂");
        // 引号包裹的逗号备注
        assertThat(saved.get(1).getWord()).isEqualTo("广告词乙");
        assertThat(saved.get(1).getRemark()).isEqualTo("广告,引流");
        assertThat(saved.get(1).getEnabled()).isTrue();
        // 空 level → 默认 2
        assertThat(saved.get(2).getLevel()).isEqualTo(2);
        // enabled=false 解析
        assertThat(saved.get(2).getEnabled()).isFalse();
        // 仅一列 → level 默认 2、enabled 默认 true、remark 空
        assertThat(saved.get(3).getWord()).isEqualTo("默认级词丁");
        assertThat(saved.get(3).getLevel()).isEqualTo(2);
        assertThat(saved.get(3).getEnabled()).isTrue();
        assertThat(saved.get(3).getRemark()).isNull();
        verify(wordLogMapper, times(1)).insert(any(com.ojtime.web.sensitive.entity.SensitiveWordLog.class));
    }

    @Test
    void merge_同词同级别更新_而不是新增() {
        noExistingRows();
        SensitiveWord exist = new SensitiveWord();
        exist.setId(9L);
        exist.setWord("已有词");
        exist.setLevel(2);
        exist.setEnabled(true);
        when(wordMapper.selectOne(any())).thenReturn(exist);

        SensitiveImportResultVO r = service.importCsv("word,level,enabled,remark\n已有词,2,false,广告\n", "merge");

        assertThat(r.getInserted()).isZero();
        assertThat(r.getUpdated()).isEqualTo(1);
        assertThat(r.getSkipped()).isZero();
        verify(wordMapper, times(1)).updateById(any(SensitiveWord.class));
        verify(wordMapper, times(0)).insert(any(SensitiveWord.class));
        assertThat(exist.getEnabled()).isFalse();
        assertThat(exist.getRemark()).isEqualTo("广告");
    }

    @Test
    void merge_非法级别与非法启用值被跳过并记录错误() {
        noExistingRows();
        String csv = "word,level,enabled\n"
                + "正常词,2,true\n"
                + "坏级别,9,true\n"
                + "坏启用值,2,maybe\n"
                + ",2,true\n";

        SensitiveImportResultVO r = service.importCsv(csv, "merge");

        assertThat(r.getInserted()).isEqualTo(1);
        assertThat(r.getSkipped()).isEqualTo(3);
        assertThat(r.getErrors()).hasSize(3);
        assertThat(r.getErrors().get(0)).contains("第 3 行").contains("级别非法");
        assertThat(r.getErrors().get(1)).contains("第 4 行").contains("启用值非法");
        assertThat(r.getErrors().get(2)).contains("第 5 行").contains("词条为空");
    }

    @Test
    void merge_文件内重复词被跳过() {
        noExistingRows();
        SensitiveImportResultVO r = service.importCsv("word,level\n同词,2\n同词,2\n同词,3\n", "merge");
        assertThat(r.getInserted()).isEqualTo(2);
        assertThat(r.getSkipped()).isEqualTo(1);
        assertThat(r.getSkippedWords()).containsExactly("同词");
    }

    @Test
    void replace_先清空再导入() {
        when(wordMapper.selectCount(any())).thenReturn(5L);
        when(wordMapper.selectOne(any())).thenReturn(null);
        when(wordMapper.insert(any(SensitiveWord.class))).thenReturn(1);

        SensitiveImportResultVO r = service.importCsv("word,level\n新词一,3\n新词二,2\n", "replace");

        assertThat(r.getMode()).isEqualTo("replace");
        assertThat(r.getRemoved()).isEqualTo(5);
        assertThat(r.getInserted()).isEqualTo(2);
        verify(wordMapper, times(1)).delete(any());
    }

    @Test
    void 导出到导入往返一致() {
        SensitiveWord a = new SensitiveWord();
        a.setId(1L);
        a.setWord("往返词");
        a.setLevel(3);
        a.setEnabled(true);
        a.setRemark("含,逗号");
        SensitiveWord b = new SensitiveWord();
        b.setId(2L);
        b.setWord("另一词");
        b.setLevel(1);
        b.setEnabled(false);
        b.setRemark(null);
        when(wordMapper.selectList(any())).thenReturn(List.of(a, b));

        byte[] csv = service.exportCsv();
        String text = new String(csv, StandardCharsets.UTF_8);
        assertThat(text).startsWith("\uFEFFword,level,enabled,remark");
        assertThat(text).doesNotContain("\uFFFD");

        noExistingRows();
        SensitiveImportResultVO r = service.importCsv(text, "merge");

        assertThat(r.getInserted()).isEqualTo(2);
        assertThat(r.getSkipped()).isZero();
        assertThat(r.getErrors()).isEmpty();
        ArgumentCaptor<SensitiveWord> cap = ArgumentCaptor.forClass(SensitiveWord.class);
        verify(wordMapper, times(2)).insert(cap.capture());
        List<SensitiveWord> saved = cap.getAllValues();
        assertThat(saved.get(0).getWord()).isEqualTo("往返词");
        assertThat(saved.get(0).getLevel()).isEqualTo(3);
        assertThat(saved.get(0).getRemark()).isEqualTo("含,逗号");
        assertThat(saved.get(1).getEnabled()).isFalse();
        assertThat(saved.get(1).getRemark()).isNull();
    }

    @Test
    void 统计返回各分级与启用数() {
        when(wordMapper.selectCount((com.baomidou.mybatisplus.core.conditions.Wrapper<SensitiveWord>) any()))
                .thenReturn(10L)
                .thenReturn(7L)
                .thenReturn(2L)
                .thenReturn(5L)
                .thenReturn(3L);
        SensitiveWordStatsVO vo = service.wordStats();
        assertThat(vo.getTotal()).isEqualTo(10);
        assertThat(vo.getEnabled()).isEqualTo(7);
        assertThat(vo.getDisabled()).isEqualTo(3);
        assertThat(vo.getLevel1()).isEqualTo(2);
        assertThat(vo.getLevel2()).isEqualTo(5);
        assertThat(vo.getLevel3()).isEqualTo(3);
    }
}
