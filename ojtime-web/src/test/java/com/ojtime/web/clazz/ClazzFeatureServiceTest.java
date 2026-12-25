package com.ojtime.web.clazz;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzFeature;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzFeatureMapper;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 班级功能开关（{@link ClazzFeatureService}）单测：AI 答疑（feature 键 {@code ai}）的判定口径。
 *
 * <p>与商城开关共用同一套语义：缺行 = 开启；学生按所在班级并集；教师/管理员恒可用。</p>
 */
class ClazzFeatureServiceTest {

    private ClazzFeatureMapper featureMapper;
    private ClazzMapper clazzMapper;
    private ClazzMemberMapper memberMapper;
    private ClazzFeatureService service;

    @BeforeEach
    void setUp() {
        featureMapper = mock(ClazzFeatureMapper.class);
        clazzMapper = mock(ClazzMapper.class);
        memberMapper = mock(ClazzMemberMapper.class);
        service = new ClazzFeatureService(featureMapper, clazzMapper, memberMapper);
        when(featureMapper.selectList(any())).thenReturn(List.of());
        when(clazzMapper.selectList(any())).thenReturn(List.of());
        when(memberMapper.selectList(any())).thenReturn(List.of());
    }

    /** 学生（按 id）；权限点里带 ai.use，模拟真实登录态。 */
    private static CurrentUser student(long id) {
        return new CurrentUser(id, "student", 0, 0, Set.of(PermKeys.AI_USE));
    }

    /** 教师（持身份标识点）。 */
    private static CurrentUser teacher() {
        return new CurrentUser(2L, "teacher", 10, 0, Set.of(PermKeys.IDENTITY_TEACHER));
    }

    private void studentIn(long userId, Long... clazzIds) {
        List<ClazzMember> members = java.util.Arrays.stream(clazzIds).map(cid -> {
            ClazzMember m = new ClazzMember();
            m.setUserId(userId);
            m.setClazzId(cid);
            return m;
        }).toList();
        when(memberMapper.selectList(any())).thenReturn(members);
        List<Clazz> clazzes = java.util.Arrays.stream(clazzIds).map(cid -> {
            Clazz c = new Clazz();
            c.setId(cid);
            c.setDeleted(false);
            return c;
        }).toList();
        when(clazzMapper.selectList(any())).thenReturn(clazzes);
    }

    private static ClazzFeature row(long clazzId, String feature, boolean enabled) {
        ClazzFeature f = new ClazzFeature();
        f.setClazzId(clazzId);
        f.setFeature(feature);
        f.setEnabled(enabled);
        return f;
    }

    /**
     * 功能开关行（按查询顺序：{@code myFeatures} 先算 shop 再算 ai，与 KNOWN_FEATURES 顺序一致）。
     */
    private void featureRows(List<ClazzFeature> shopRows, List<ClazzFeature> aiRows) {
        when(featureMapper.selectList(any())).thenReturn(shopRows, aiRows);
    }

    @Test
    void defaultsToEnabledWithoutAnyRow() {
        studentIn(100L, 10L);

        Map<String, Boolean> features = service.myFeatures(student(100L));

        assertTrue(features.get("ai"));
        assertTrue(features.get("shop"));
        assertTrue(service.aiEnabledFor(student(100L)));
    }

    @Test
    void studentWithoutClassKeepsDefaultEnabled() {
        assertTrue(service.aiEnabledFor(student(101L)));
    }

    @Test
    void classLevelOffBlocksStudent() {
        studentIn(102L, 10L);
        featureRows(List.of(), List.of(row(10L, "ai", false)));

        assertFalse(service.aiEnabledFor(student(102L)));
        AccessDeniedException e = assertThrows(AccessDeniedException.class,
                () -> service.requireAiEnabled(student(102L)));
        assertTrue(e.getMessage().contains("已关闭 AI 答疑"));
    }

    @Test
    void anyEnabledClassWins() {
        studentIn(103L, 10L, 11L);
        featureRows(List.of(), List.of(row(10L, "ai", false), row(11L, "ai", true)));

        assertTrue(service.aiEnabledFor(student(103L)));
        assertDoesNotThrow(() -> service.requireAiEnabled(student(103L)));
    }

    @Test
    void shopSwitchIsIndependentFromAi() {
        studentIn(104L, 10L);
        featureRows(List.of(row(10L, "shop", false)), List.of());

        Map<String, Boolean> features = service.myFeatures(student(104L));
        assertFalse(features.get("shop"));
        assertTrue(features.get("ai"));
    }

    @Test
    void staffIsNeverRestricted() {
        studentIn(2L, 10L);
        featureRows(List.of(), List.of(row(10L, "ai", false)));

        assertTrue(service.aiEnabledFor(teacher()));
        assertDoesNotThrow(() -> service.requireAiEnabled(teacher()));
    }

    @Test
    void nullUserPassesThrough() {
        assertDoesNotThrow(() -> service.requireAiEnabled(null));
    }

    @Test
    void unknownFeatureKeyIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.updateClazzFeatures(10L, Map.of("nope", false)));
        assertTrue(e.getMessage().contains("未知的功能键"));
        verify(featureMapper, never()).upsert(anyLong(), eq("nope"), anyBoolean());
    }

    @Test
    void aiKeyIsAcceptedByUpdate() {
        when(featureMapper.upsert(anyLong(), any(String.class), anyBoolean())).thenReturn(1);

        service.updateClazzFeatures(10L, Map.of("ai", false));

        verify(featureMapper).upsert(10L, "ai", false);
    }
}
