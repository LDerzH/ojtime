package com.ojtime.web.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.admin.dto.UserImportPreviewVO;
import com.ojtime.web.admin.dto.UserImportResultVO;
import com.ojtime.web.admin.dto.UserImportRowErrorVO;
import com.ojtime.web.admin.dto.UserImportRowVO;
import com.ojtime.web.auth.AccountValidator;
import com.ojtime.web.auth.perm.OwnerRegistry;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 批量导入用户「校验 / 落库」（自 {@link UserImportService} 抽出）：
 * 逐行校验（用户名 / 邮箱格式 + 必填 / 长度）、批内与库内唯一性判重，
 * 以及幂等落库（{@code INSERT ... ON CONFLICT DO NOTHING} + 初始角色 + Owner 保护）。
 *
 * <p>解析（CSV / xlsx → 原始行）由 {@link UserImportParser} 负责，门面
 * {@link UserImportService} 负责编排。对外行为与抽出前一致。</p>
 *
 * <p><b>阶段50：实名信息与初始角色</b>（不再硬编码挂内置「学生」角色）：</p>
 * <ul>
 *   <li>{@code realname} 非空 <b>且</b> {@code grade} 能匹配到年级字典 → 视为<b>已实名</b>：
 *       {@code realname_status=2} + 写 {@code grade_id} + 挂「通过」角色（默认内置「学生」）；</li>
 *   <li>{@code clazz} 能匹配到教学班则一并写入班级成员关系；</li>
 *   <li>年级 / 班级<b>匹配不上 → 忽略该字段（当空）</b>，不整行失败，仅记入结果 {@code warnings}；</li>
 *   <li>未填实名（或年级缺失）→ {@code realname_status=0} + 挂「未实名组」角色（未配置时回退内置「学生」）。</li>
 * </ul>
 *
 * <p><b>安全约定</b>：密码 BCrypt 加密后落库（{@code hash_type='bcrypt'}、
 * {@code password_salt=NULL}）；Owner 保护按用户名判定（{@link OwnerRegistry}）；
 * 导入用户一律 {@code permission=0}。</p>
 */
@Service
public class UserImportImporter {

    private static final Logger log = LoggerFactory.getLogger(UserImportImporter.class);

    private static final int MAX_REALNAME_LEN = 64;
    private static final int MAX_GRADE_LEN = 16;
    /** 班级名最大长度（对齐 {@code clazz.name}）。 */
    private static final int MAX_CLAZZ_LEN = 64;

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final GradeService gradeService;
    private final ClazzService clazzService;
    private final RealnameService realnameService;
    private final com.ojtime.web.campus.CampusService campusService;
    private final com.ojtime.web.clazz.CampusScope campusScope;

    public UserImportImporter(UserMapper userMapper,
                              PasswordEncoder passwordEncoder,
                              GradeService gradeService,
                              ClazzService clazzService,
                              RealnameService realnameService,
                              com.ojtime.web.campus.CampusService campusService,
                              com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.gradeService = gradeService;
        this.clazzService = clazzService;
        this.realnameService = realnameService;
        this.campusService = campusService;
    }

    // ==================================================================
    // 校验（不写库）
    // ==================================================================

    /** 逐行校验并写入预览 VO（valid / invalid / duplicates / willGeneratePassword）。 */
    public void validateInto(List<UserImportParser.RawRow> rows, UserImportPreviewVO vo) {
        if (rows.size() > UserImportParser.MAX_ROWS) {
            vo.setError("单次导入行数超过上限 " + UserImportParser.MAX_ROWS);
            return;
        }
        vo.setTotal(rows.size());

        // 预取库中已存在的用户名（仅对格式合法的做 IN 查询，减小 IN 规模）
        Set<String> candidates = new LinkedHashSet<>();
        for (UserImportParser.RawRow r : rows) {
            String u = nz(r.username);
            if (u != null && AccountValidator.isValidUsername(u)) {
                candidates.add(u);
            }
        }
        Map<String, Long> existing = existingAccounts(candidates);

        // 预取库中已存在的邮箱（大小写不敏感；仅对格式合法的做查询）
        Set<String> emailCandidates = new LinkedHashSet<>();
        for (UserImportParser.RawRow r : rows) {
            String e = emailOf(r);
            if (e != null) {
                emailCandidates.add(e);
            }
        }
        Set<String> existingEmails = existingEmails(emailCandidates);

        Map<String, Integer> firstSeenLine = new LinkedHashMap<>();
        Map<String, Integer> firstSeenEmailLine = new LinkedHashMap<>();
        for (UserImportParser.RawRow r : rows) {
            UserImportRowVO item = new UserImportRowVO();
            item.setRow(r.row);
            String username = nz(r.username);
            item.setUsername(username == null ? "" : username);
            item.setRealname(nz(r.realname));
            item.setEmail(emailOf(r));
            item.setGrade(nz(r.grade));
            item.setClazz(nz(r.clazz));
            item.setCultureClass(nz(r.cultureClass));
            item.setCampus(nz(r.campus));
            item.setSchool(nz(r.school));
            item.setPassword(r.password == null ? "" : r.password);

            String reason = invalidReason(r, username);
            if (reason == null) {
                try {
                    resolvePlacement(item);
                } catch (IllegalArgumentException | org.springframework.security.access.AccessDeniedException e) {
                    reason = e.getMessage();
                }
            }
            if (reason != null) {
                item.setStatus("invalid");
                item.setReason(reason);
                vo.getInvalid().add(new UserImportRowErrorVO(r.row, item.getUsername(), reason));
                continue;
            }
            if (firstSeenLine.containsKey(username)) {
                String why = "本批内重复（第 " + firstSeenLine.get(username) + " 行已出现）";
                item.setStatus("duplicate");
                item.setReason(why);
                vo.getDuplicates().add(new UserImportRowErrorVO(r.row, username, why));
                continue;
            }
            firstSeenLine.put(username, r.row);
            if (existing.containsKey(username)) {
                String why = "用户名已存在";
                item.setStatus("duplicate");
                item.setReason(why);
                var duplicate = new UserImportRowErrorVO(r.row, username, why);
                duplicate.setUserId(existing.get(username));
                vo.getDuplicates().add(duplicate);
                continue;
            }
            // 邮箱（必填）唯一：大小写不敏感
            String email = emailOf(r);
            if (email != null) {
                if (firstSeenEmailLine.containsKey(email)) {
                    String why = "本批内邮箱重复（第 " + firstSeenEmailLine.get(email) + " 行已出现）";
                    item.setStatus("duplicate");
                    item.setReason(why);
                    vo.getDuplicates().add(new UserImportRowErrorVO(r.row, username, why));
                    continue;
                }
                firstSeenEmailLine.put(email, r.row);
                if (existingEmails.contains(email)) {
                    String why = "邮箱已被注册";
                    item.setStatus("duplicate");
                    item.setReason(why);
                    vo.getDuplicates().add(new UserImportRowErrorVO(r.row, username, why));
                    continue;
                }
            }
            item.setStatus("ok");
            vo.getValid().add(item);
        }

        int gen = 0;
        for (UserImportRowVO v : vo.getValid()) {
            if (v.getPassword() == null || v.getPassword().isEmpty()) {
                gen++;
            }
        }
        vo.setWillGeneratePassword(gen);
    }

    private record Placement(Long campusId, Long gradeId, Long clazzId) {}

    private Placement resolvePlacement(UserImportRowVO row) {
        String campusName = nz(row.getCampus());
        String gradeName = nz(row.getGrade());
        String clazzName = nz(row.getClazz());
        Long campusId = campusName == null ? null : campusService.findEnabledIdByName(campusName);
        if (campusName != null && campusId == null) {
            throw new IllegalArgumentException("校区不存在或已停用");
        }
        var actor = com.ojtime.web.auth.AuthUtils.currentUser();
        if (actor != null) {
            campusId = campusScope.resolve(actor, campusId, com.ojtime.web.auth.perm.PermKeys.USER_MANAGE_SCHOOL);
            if (campusId == null && (gradeName != null || clazzName != null)) {
                var campuses = campusService.listEnabled();
                if (campuses.size() != 1) {
                    throw new IllegalArgumentException("填写年级或班级时请选择校区");
                }
                campusId = campuses.getFirst().getId();
            }
        }
        Long gradeId = campusId == null ? gradeService.findEnabledIdByName(gradeName)
                : gradeService.findEnabledIdByName(gradeName, campusId);
        Long clazzId = campusId == null ? clazzService.findIdByName(clazzName)
                : clazzService.findIdByName(clazzName, campusId, gradeId);
        if (campusId != null && gradeName != null && gradeId == null) {
            throw new IllegalArgumentException("该校区没有此启用年级");
        }
        if (campusId != null && clazzName != null && (gradeId == null || clazzId == null)) {
            throw new IllegalArgumentException("班级必须属于所填校区及年级");
        }
        return new Placement(campusId, gradeId, clazzId);
    }

    /** 返回不通过原因；null 表示通过格式校验。 */
    private String invalidReason(UserImportParser.RawRow r, String username) {
        if (username == null) {
            return "用户名不能为空";
        }
        if (!AccountValidator.isValidUsername(username)) {
            return "用户名格式非法（3~32 位字母 / 数字 / 下划线）";
        }
        // 邮箱必填（阶段38）：缺失 / 格式非法均不通过
        String email = nz(r.email);
        if (email == null) {
            return "邮箱不能为空";
        }
        if (!AccountValidator.isValidEmail(email)) {
            return "邮箱格式不正确";
        }
        if (r.realname != null && r.realname.length() > MAX_REALNAME_LEN) {
            return "实名长度超过 " + MAX_REALNAME_LEN;
        }
        if (r.grade != null && r.grade.length() > MAX_GRADE_LEN) {
            return "年级长度超过 " + MAX_GRADE_LEN;
        }
        if (r.clazz != null && r.clazz.length() > MAX_CLAZZ_LEN) {
            return "班级长度超过 " + MAX_CLAZZ_LEN;
        }
        if (r.cultureClass != null) {
            String cc = r.cultureClass.strip();
            if (cc.length() > 32 || cc.codePoints().anyMatch(Character::isISOControl)) {
                return "文化课班级最多 32 字，且不能包含控制字符";
            }
        }
        return null;
    }

    private Map<String, Long> existingAccounts(Set<String> candidates) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (candidates.isEmpty()) {
            return out;
        }
        List<User> found = userMapper.selectList(
                new LambdaQueryWrapper<User>().in(User::getUsername, candidates));
        for (User u : found) {
            out.put(u.getUsername(), u.getId());
        }
        return out;
    }

    /**
     * 库中已存在的邮箱（统一小写返回），供大小写不敏感的唯一性校验使用。
     * 空集时不查库。
     */
    private Set<String> existingEmails(Set<String> candidates) {
        Set<String> out = new LinkedHashSet<>();
        if (candidates.isEmpty()) {
            return out;
        }
        List<User> found = userMapper.selectList(
                new QueryWrapper<User>().select("lower(email) AS email").in("lower(email)", candidates));
        for (User u : found) {
            if (u.getEmail() != null && !u.getEmail().isEmpty()) {
                out.add(u.getEmail().toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /** 规范化邮箱：trim + 小写；空则返回 null。 */
    private static String emailOf(UserImportParser.RawRow r) {
        String e = nz(r.email);
        return e == null ? null : e.toLowerCase(Locale.ROOT);
    }

    // ==================================================================
    // 执行导入
    // ==================================================================

    /**
     * 校验 + 幂等落库；非法行记失败、重复行计跳过、其余插入并按实名信息挂初始角色。
     *
     * <p>年级 / 班级名匹配不上年级字典 / 教学班时，忽略该字段（当空）并记 warning，不整行失败。</p>
     */
    public UserImportResultVO doImport(List<UserImportParser.RawRow> rows) {
        UserImportPreviewVO preview = new UserImportPreviewVO();
        validateInto(rows, preview);
        if (preview.getError() != null) {
            throw new IllegalArgumentException(preview.getError());
        }
        UserImportResultVO res = new UserImportResultVO();

        // 先把「非法行」记入失败清单（不导入），把「重复行」计入跳过（幂等）
        for (UserImportRowErrorVO e : preview.getInvalid()) {
            res.getFailed().add(new UserImportRowErrorVO(e.getRow(), e.getUsername(), e.getReason()));
        }
        res.setSkipped(res.getSkipped() + preview.getDuplicates().size());

        Set<String> processedOwners = new LinkedHashSet<>();
        Set<String> processedSystems = new LinkedHashSet<>();
        for (UserImportRowVO v : preview.getValid()) {
            String username = v.getUsername();
            boolean blankPwd = v.getPassword() == null || v.getPassword().isEmpty();
            String plain = blankPwd ? UserImportService.DEFAULT_PASSWORD : v.getPassword();
            boolean isOwner = OwnerRegistry.isOwnerUsername(username);
            boolean isSystem = OwnerRegistry.isSystemUsername(username);

            // 年级 / 班级名 → id（匹配不上 → null，视为空；不整行失败）
            String gradeText = nz(v.getGrade());
            String clazzText = nz(v.getClazz());
            try {
                Placement placement = resolvePlacement(v);
                Long campusId = placement.campusId();
                Long gradeId = placement.gradeId();
                Long clazzId = placement.clazzId();
                int n = userMapper.insertIgnore(
                        username,
                        passwordEncoder.encode(plain),
                        v.getEmail(),
                        nz(v.getRealname()),
                        // 年级文本：匹配不上就不落库（当空）；匹配上则落库以便旧名册按文本筛选
                        gradeId != null ? gradeText : null,
                        0,
                        isOwner,
                        isSystem);
                if (n == 1) {
                    res.setInserted(res.getInserted() + 1);
                    if (blankPwd) {
                        res.setDefaultPasswordUsed(res.getDefaultPasswordUsed() + 1);
                    }
                    User created = findUser(username);
                    if (created != null) {
                        String cultureClass = nz(v.getCultureClass());
                        if (campusId != null || cultureClass != null) {
                            userMapper.update(null, new LambdaUpdateWrapper<User>()
                                    .eq(User::getId, created.getId())
                                    .set(campusId != null, User::getCampusId, campusId)
                                    .set(cultureClass != null, User::getCultureClass, cultureClass));
                        }
                        // 统一入口设置实名状态 + grade_id + 班级成员 + 初始角色（不再硬编码挂「学生」）
                        boolean approved = realnameService.assignInitialRealname(
                                created.getId(), v.getRealname(), gradeId, clazzId);
                        appendMatchWarnings(res, v, gradeText, gradeId, clazzText, clazzId, approved);
                    }
                } else {
                    res.setSkipped(res.getSkipped() + 1);
                }
                if (isOwner) {
                    processedOwners.add(username);
                }
                if (isSystem) {
                    processedSystems.add(username);
                }
            } catch (Exception e) {
                log.warn("批量导入用户失败: username={}, err={}", username, e.toString());
                res.getFailed().add(new UserImportRowErrorVO(v.getRow(), username, "写入失败: " + e.getMessage()));
            }
        }

        // Owner 保护：按 username 强制回填 is_owner（即便该行因已存在被跳过，也不丢保护）
        for (String u : processedOwners) {
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getUsername, u)
                    .set(User::getIsOwner, true));
        }

        // System 账号保护（阶段194）：按 username 强制回填 is_system（重导/重跑不丢身份）
        for (String u : processedSystems) {
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getUsername, u)
                    .set(User::getIsSystem, true));
        }

        return res;
    }

    /** 追加「年级 / 班级匹配失败」的非致命 warning。 */
    private void appendMatchWarnings(UserImportResultVO res, UserImportRowVO v,
                                     String gradeText, Long gradeId,
                                     String clazzText, Long clazzId,
                                     boolean approved) {
        boolean hasRealname = nz(v.getRealname()) != null;
        if (gradeText != null && gradeId == null) {
            String extra = hasRealname ? "（该行填了实名，但年级未匹配，未按「已实名」处理）" : "";
            res.getWarnings().add("第 " + v.getRow() + " 行 " + v.getUsername()
                    + "：年级「" + gradeText + "」未匹配到年级字典，已忽略" + extra);
        } else if (hasRealname && !approved) {
            res.getWarnings().add("第 " + v.getRow() + " 行 " + v.getUsername()
                    + "：填写了实名但缺少有效年级，未按「已实名」处理（realname_status=0）");
        }
        if (clazzText != null && clazzId == null) {
            res.getWarnings().add("第 " + v.getRow() + " 行 " + v.getUsername()
                    + "：班级「" + clazzText + "」未匹配到教学班，已忽略");
        }
    }

    private User findUser(String username) {
        List<User> found = userMapper.selectList(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username).last("LIMIT 1"));
        return found.isEmpty() ? null : found.get(0);
    }

    private static String nz(String s) {
        if (s == null) {
            return null;
        }
        String v = s.trim();
        return v.isEmpty() ? null : v;
    }
}
