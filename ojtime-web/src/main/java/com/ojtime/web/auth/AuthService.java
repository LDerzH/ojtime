package com.ojtime.web.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.auth.dto.ChangePasswordRequest;
import com.ojtime.web.auth.dto.LoginRequest;
import com.ojtime.web.auth.dto.LoginResponse;
import com.ojtime.web.auth.dto.RegisterRequest;
import com.ojtime.web.auth.dto.RenameUsernameRequest;
import com.ojtime.web.auth.dto.RecordsPublicUpdateRequest;
import com.ojtime.web.auth.dto.SignatureUpdateRequest;
import com.ojtime.web.auth.dto.UserInfoVO;
import com.ojtime.web.coin.CoinService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 认证服务：注册 / 登录 / 当前用户。
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RoleService roleService;
    private final SystemSettingService systemSettingService;
    private final RealnameService realnameService;
    private final com.ojtime.web.audit.AuditService auditService;
    private static final int SIGNATURE_LIMIT = 1000;

    /**
     * 哇点服务（145）：改名扣费用。
     *
     * <p>用 {@link Lazy} 断环：CoinService 构造器依赖 {@link SystemSettingService}，
     * 虽当前无环，仍按保守策略延迟注入，避免今后 CoinService 依赖链变化时启动失败。</p>
     */
    private final CoinService coinService;

    /** 改名冷却天数（145）：同一用户 7 天内最多改 1 次。 */
    private static final int RENAME_COOLDOWN_DAYS = 7;

    public AuthService(UserMapper userMapper, PasswordEncoder passwordEncoder, JwtService jwtService,
                       RoleService roleService, SystemSettingService systemSettingService,
                       RealnameService realnameService,
                       com.ojtime.web.audit.AuditService auditService,
                       @Lazy CoinService coinService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.roleService = roleService;
        this.systemSettingService = systemSettingService;
        this.realnameService = realnameService;
        this.auditService = auditService;
        this.coinService = coinService;
    }

    /**
     * 记录「认证类」审计事件（登录/登出/注册/改密/找回密码）。
     *
     * <p>登录失败时用户尚未登录，故 actor 以「尝试的用户名」代入；密码等敏感值绝不写入。
     * 记录失败只 warn，绝不影响认证主流程。</p>
     */
    private void auditAuth(String action, Long actorId, String actorName, boolean success, String detail) {
        try {
            com.ojtime.web.audit.entity.AuditLog e = new com.ojtime.web.audit.entity.AuditLog();
            e.setActorId(actorId);
            e.setActorName(actorName);
            e.setAction(action);
            e.setTargetType("auth");
            e.setTargetId(actorName);
            e.setTargetName(actorName);
            e.setSuccess(success);
            e.setDetail(detail);
            e.setIp(currentIp());
            auditService.record(e);
        } catch (Exception ex) {
            log.warn("认证审计记录失败（不影响主流程）: action={} err={}", action, ex.toString());
        }
    }

    /** 取当前请求 IP（可能为空）。 */
    private static String currentIp() {
        try {
            org.springframework.web.context.request.RequestAttributes ra =
                    org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            if (ra instanceof org.springframework.web.context.request.ServletRequestAttributes sra) {
                jakarta.servlet.http.HttpServletRequest req = sra.getRequest();
                String xff = req.getHeader("X-Forwarded-For");
                if (xff != null && !xff.isBlank()) {
                    int comma = xff.indexOf(',');
                    return (comma > 0 ? xff.substring(0, comma) : xff).trim();
                }
                return req.getRemoteAddr();
            }
        } catch (Exception ignore) {
            // 非请求上下文（定时任务等）→ 无 IP
        }
        return null;
    }

    /**
     * 公开注册：默认 permission=0（学生）、status=0（正常）、
     * realname_status=0（未提交实名），并<b>自动挂默认角色</b>：优先「未实名组」
     * （阶段49；未配置时回退内置「学生」）。
     *
     * <p><b>阶段48</b>：档位体系已废除，注册后用户的权限完全来自角色；{@code users.permission} 列仍写 0
     * （列保留、不再参与鉴权）。<b>阶段49</b>：注册后默认挂「未实名组」角色（未配置时回退内置「学生」），
     * 用户处于「未提交实名」状态，需前往实名页提交审核。</p>
     *
     * <p>阶段36：邮箱<b>必填</b> + <b>格式校验</b> + <b>唯一（大小写不敏感）</b>；
     * 落库时统一 trim 并转小写。</p>
     *
     * <p>阶段38：受系统设置 {@code auth.allowRegister} 控制。关闭时直接拒绝
     * （400「暂未开放注册，请联系老师」），管理员仍可通过「添加用户 / 批量导入」建号。</p>
     */
    @Transactional
    public UserInfoVO register(RegisterRequest req) {
        if (!systemSettingService.isAllowRegister()) {
            throw new IllegalArgumentException("暂未开放注册，请联系老师");
        }
        // 用户名 / 邮箱规则集中定义在 AccountValidator（与批量导入 / 管理员添加共用同一套逻辑）
        String username = AccountValidator.validateUsername(req == null ? null : req.getUsername());
        String password = req == null ? "" : (req.getPassword() == null ? "" : req.getPassword());
        String email = AccountValidator.validateEmail(req == null ? null : req.getEmail());
        // 密码规则与自助改密 / 管理员重置共用（PasswordPolicy）
        PasswordPolicy.validate(password);

        if (userMapper.countByUsername(username) > 0) {
            throw new IllegalArgumentException("用户名已存在: " + username);
        }
        // 邮箱唯一（大小写不敏感）
        if (userMapper.countByEmailIgnoreCase(email) > 0) {
            throw new IllegalArgumentException("该邮箱已被注册");
        }

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setHashType("bcrypt");
        user.setPasswordSalt(null);
        user.setEmail(email);
        user.setRealname(req.getRealname());
        user.setSchool(req.getSchool());
        user.setPermission(0);
        user.setStatus(0);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("用户名已存在: " + username);
        }
        // 自动挂默认角色（阶段49）：优先「未实名组」（未配置时回退内置「学生」）。
        // 注册后即「未提交实名」状态（realname_status 默认 0），引导其去实名页。
        // 容错：角色表缺失 / 查询异常不影响注册主流程（新用户将无任何权限，属预期的安全收敛）。
        try {
            Long targetRoleId = realnameService.defaultRoleIdForNewUser();
            if (targetRoleId != null) {
                roleService.assignRole(user.getId(), targetRoleId);
            }
        } catch (Exception e) {
            log.warn("注册后自动挂默认角色失败: username={}, err={}", username, e.toString());
        }
        auditAuth("auth.register", user.getId(), username, true, null);
        return toVO(user);
    }

    /**
     * 登录：校验密码 → 签发 JWT。
     *
     * <p>密码校验分两种路径：</p>
     * <ul>
     *   <li>{@code hashType='hydro'} 且 {@code passwordSalt} 非空 → Hydro PBKDF2 校验
     *       （从 HydroOJ 迁移来的老账号）。校验通过后<b>自动升级</b>为 BCrypt：
     *       重写 passwordHash、hashType 改 'bcrypt'、passwordSalt 清空。</li>
     *   <li>其余（bcrypt）→ 原 BCrypt 校验逻辑不变。</li>
     * </ul>
     */
    public LoginResponse login(LoginRequest req) {
        String username = req.getUsername() == null ? "" : req.getUsername().trim();
        String password = req.getPassword() == null ? "" : req.getPassword();

        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
        if (user == null) {
            auditAuth("auth.login.fail", null, username, false, "{\"reason\":\"用户不存在\"}");
            throw new BadCredentialsException("用户名或密码错误");
        }

        boolean hydro = isHydroHash(user);
        if (!verifyPassword(user, password)) {
            auditAuth("auth.login.fail", user.getId(), user.getUsername(), false, "{\"reason\":\"密码错误\"}");
            throw new BadCredentialsException("用户名或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() != 0) {
            auditAuth("auth.login.fail", user.getId(), user.getUsername(), false, "{\"reason\":\"账号已禁用\"}");
            throw new AccessDeniedException("账号已被禁用，无法登录");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (hydro) {
            // 老 Hydro 哈希校验通过 → 升级为 BCrypt 并清空 salt（用显式 UPDATE 以便把 salt 写回 NULL）
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getId, user.getId())
                    .set(User::getPasswordHash, passwordEncoder.encode(password))
                    .set(User::getHashType, "bcrypt")
                    .set(User::getPasswordSalt, null)
                    .set(User::getLastLoginAt, now));
        } else {
            // 回写最后登录时间
            user.setLastLoginAt(now);
            userMapper.updateById(user);
        }

        CurrentUser cu = new CurrentUser(user.getId(), user.getUsername(),
                user.getPermission() == null ? 0 : user.getPermission(),
                user.getStatus() == null ? 0 : user.getStatus(), null);
        String token = jwtService.generate(cu);
        auditAuth("auth.login", user.getId(), user.getUsername(), true, null);
        return new LoginResponse(token, user.getId(), user.getUsername(), cu.permission());
    }


    /** 当前用户是否为站点所有者（owner）。用于站长专属操作鉴权（不写权限表）。 */
    public boolean isOwner(Long userId) {
        if (userId == null) return false;
        User u = userMapper.selectById(userId);
        return u != null && roleService.isOwnerUser(u);
    }

    /**
     * 站长代登：站点所有者（owner）无需目标密码，直接签发目标用户的 JWT。
     *
     * <p><b>安全约束（严格）</b>：</p>
     * <ul>
     *   <li>调用者必须是站点所有者（{@code is_owner}）；其他管理员一律 403（由调用方判定后传参）。</li>
     *   <li>目标用户必须存在且未被禁用。</li>
     *   <li><b>禁止代登 owner / system 账号</b>（防止提权链与误操作）。</li>
     *   <li>全程写审计事件 {@code auth.impersonate}（actor=站长，target=被代登用户）。</li>
     * </ul>
     *
     * @param targetId 目标用户 id
     * @param actorId  发起代登的站长 id（用于审计）
     * @return 目标用户的登录响应（含其 JWT）
     */
    @Transactional
    public LoginResponse impersonate(Long targetId, Long actorId) {
        if (targetId == null) {
            throw new IllegalArgumentException("目标用户 ID 不能为空");
        }
        User actor = userMapper.selectById(actorId);
        User target = userMapper.selectById(targetId);
        if (target == null) {
            auditImpersonate(actorId, actor == null ? null : actor.getUsername(), targetId, null, false, "目标用户不存在");
            throw new ResourceNotFoundException("目标用户不存在");
        }
        if (roleService.isOwnerUser(target) || roleService.isSystemUser(target)) {
            auditImpersonate(actorId, actor == null ? null : actor.getUsername(), targetId, target.getUsername(), false, "禁止代登 owner/system 账号");
            throw new IllegalArgumentException("不可代登站点所有者或系统账号");
        }
        if (target.getStatus() != null && target.getStatus() != 0) {
            auditImpersonate(actorId, actor == null ? null : actor.getUsername(), targetId, target.getUsername(), false, "目标账号已禁用");
            throw new IllegalArgumentException("目标账号已被禁用，无法代登");
        }

        CurrentUser cu = new CurrentUser(target.getId(), target.getUsername(),
                target.getPermission() == null ? 0 : target.getPermission(),
                target.getStatus() == null ? 0 : target.getStatus(), null);
        String token = jwtService.generate(cu);
        auditImpersonate(actorId, actor == null ? null : actor.getUsername(), targetId, target.getUsername(), true, null);
        return new LoginResponse(token, target.getId(), target.getUsername(), cu.permission());
    }

    /** 代登审计（静默失败，不影响主流程）。 */
    private void auditImpersonate(Long actorId, String actorName, Long targetId, String targetName,
                                  boolean success, String reason) {
        try {
            com.ojtime.web.audit.entity.AuditLog e = new com.ojtime.web.audit.entity.AuditLog();
            e.setActorId(actorId);
            e.setActorName(actorName);
            e.setAction("auth.impersonate");
            e.setTargetType("user");
            e.setTargetId(targetId == null ? null : String.valueOf(targetId));
            e.setTargetName(targetName);
            e.setSuccess(success);
            e.setDetail(reason == null ? null : "{\"reason\":\"" + reason + "\"}");
            e.setIp(currentIp());
            auditService.record(e);
        } catch (Exception ex) {
            log.warn("代登审计记录失败（不影响主流程）: actor={} target={} err={}", actorId, targetId, ex.toString());
        }
    }

    /**
     * 自助修改密码：校验原密码 → 写入新的 BCrypt 哈希。
     *
     * <p>原密码校验与登录完全共用 {@link #verifyPassword}（因此兼容 Hydro PBKDF2
     * 老账号）；校验通过后统一升级/写入 {@code hash_type='bcrypt'} 并清空 salt。</p>
     *
     * <p>失败约定：原密码错误 / 新密码不合规 / 新旧相同 → {@link IllegalArgumentException} 走 400。
     * 这里刻意不用 401，避免前端 401 拦截器把「原密码错误」误判为登录过期而强制登出。</p>
     *
     * @param req 含原密码与新密码（明文，不写日志）
     */
    @Transactional
    public void changePassword(ChangePasswordRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String oldPassword = req.getOldPassword() == null ? "" : req.getOldPassword();
        String newPassword = PasswordPolicy.validate(req.getNewPassword());

        User user = userMapper.selectById(cu.id());
        if (user == null) {
            throw new UnauthorizedException("用户不存在");
        }
        if (!verifyPassword(user, oldPassword)) {
            throw new IllegalArgumentException("原密码不正确");
        }
        if (oldPassword.equals(newPassword)) {
            throw new IllegalArgumentException("新密码不能与原密码相同");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getPasswordHash, passwordEncoder.encode(newPassword))
                .set(User::getHashType, "bcrypt")
                .set(User::getPasswordSalt, null));
        auditAuth("auth.password.change", user.getId(), user.getUsername(), true, null);
    }

    /**
     * 自助修改用户名（145）。
     *
     * <p>规则：</p>
     * <ul>
     *   <li>格式沿用 {@link AccountValidator#validateUsername}（3~32 位字母 / 数字 / 下划线）；</li>
     *   <li>禁用名（大小写不敏感）：guest / admin / root / administrator / ojtime / teacher / student / owner；</li>
     *   <li>唯一性：与其他用户重复 → 400「用户名已存在」；</li>
     *   <li>冷却：同一用户 7 天内最多改 1 次（管理员代改不受此限）；</li>
     *   <li>费用：<b>终身首次免费</b>（{@code renameCount == 0}）；之后每次扣
     *       {@link SystemSettingService#getRenameCoinCost()} 哇点（0 = 免费）。余额不足 → 400。</li>
     * </ul>
     *
     * <p>旧名不保留：历史记录均引用 {@code user_id}，展示时自然用新名。</p>
     *
     * @return 更新后的用户信息（供前端刷新 store）
     */
    @Transactional
    public UserInfoVO renameSelf(RenameUsernameRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String newUsername = AccountValidator.validateUsername(req.getNewUsername());
        if (AccountValidator.isReservedUsername(newUsername)) {
            throw new IllegalArgumentException("该用户名为系统保留名，不可使用");
        }

        User user = userMapper.selectById(cu.id());
        if (user == null) {
            throw new UnauthorizedException("用户不存在");
        }
        // 受保护账号保护（145/194，保守策略）：所有者/系统账号身份按用户名（OwnerRegistry）登记，
        // 改名会导致数据重导时丢失身份标记，故禁止其自行改名。
        if (roleService.isProtectedUser(user)) {
            throw new IllegalArgumentException("受保护账号（站点所有者/系统账号）不可修改用户名");
        }
        if (newUsername.equalsIgnoreCase(user.getUsername())) {
            throw new IllegalArgumentException("新用户名与当前用户名相同");
        }
        // 唯一性（排除自己）：查同名用户，若存在且不是自己 → 400
        User existing = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, newUsername));
        if (existing != null && !existing.getId().equals(user.getId())) {
            throw new IllegalArgumentException("用户名已存在");
        }

        OffsetDateTime now = OffsetDateTime.now();
        // 冷却：7 天内只能改一次
        OffsetDateTime last = user.getLastRenameAt();
        if (last != null && last.plusDays(RENAME_COOLDOWN_DAYS).isAfter(now)) {
            throw new IllegalArgumentException("7 天内只能修改一次用户名");
        }

        int renameCount = user.getRenameCount() == null ? 0 : user.getRenameCount();
        // 费用：终身首次免费；之后每次扣 setting 里的哇点数（0 = 免费）
        if (renameCount > 0) {
            int cost = systemSettingService.getRenameCoinCost();
            if (cost > 0) {
                try {
                    coinService.debit(user.getId(), cost, "修改用户名", "RENAME", null);
                } catch (IllegalArgumentException e) {
                    // CoinService 抛「哇点余额不足」→ 包装成对用户友好的提示
                    throw new IllegalArgumentException("哇点不足，改名需 " + cost + " 哇点");
                }
            }
        }

        String oldUsername = user.getUsername();
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getUsername, newUsername)
                .set(User::getRenameCount, renameCount + 1)
                .set(User::getLastRenameAt, now));
        auditAuth("auth.username.change", user.getId(), newUsername, true,
                "{\"oldUsername\":\"" + oldUsername + "\",\"newUsername\":\"" + newUsername + "\"}");
        User fresh = userMapper.selectById(user.getId());
        return toVO(fresh == null ? user : fresh);
    }

    /**
     * 自助修改个性签名（151）。
     *
     * <p>规则：trim 后长度最多 1000 字符；trim 后为空 = 清空（写回 null）。
     * 超长 → 400。成功后返回更新后的用户信息。</p>
     *
     * @param req 含 signature（可为空串以清空）
     */
    @Transactional
    public UserInfoVO updateSignature(SignatureUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String raw = req.getSignature();
        String signature = raw == null ? "" : raw.trim();
        if (signature.isEmpty()) {
            signature = null; // 清空
        }
        if (signature != null && signature.length() > SIGNATURE_LIMIT) {
            throw new IllegalArgumentException("个性签名不能超过 " + SIGNATURE_LIMIT + " 字符");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, cu.id())
                .set(User::getSignature, signature));
        auditAuth("auth.signature.update", cu.id(), cu.username(), true, null);
        User fresh = userMapper.selectById(cu.id());
        if (fresh == null) {
            throw new UnauthorizedException("用户不存在");
        }
        return toVO(fresh);
    }

    @Transactional
    public UserInfoVO updateSchool(String input) {
        CurrentUser cu = AuthUtils.requireUser();
        String school = input == null ? "" : input.strip();
        if (school.length() > 128 || school.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("学校名称最多 128 字，且不能包含控制字符");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, cu.id())
                .set(User::getSchool, school.isEmpty() ? null : school));
        User fresh = userMapper.selectById(cu.id());
        if (fresh == null) throw new UnauthorizedException("用户不存在");
        return toVO(fresh);
    }

    @Transactional
    public UserInfoVO updateCultureClass(String input) {
        CurrentUser cu = AuthUtils.requireUser();
        String cc = input == null ? "" : input.strip();
        if (cc.length() > 32 || cc.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("文化课班级最多 32 字，且不能包含控制字符");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, cu.id())
                .set(User::getCultureClass, cc.isEmpty() ? null : cc));
        User fresh = userMapper.selectById(cu.id());
        if (fresh == null) throw new UnauthorizedException("用户不存在");
        return toVO(fresh);
    }

    /**
     * 自助设置「提交记录公开」开关（172）。
     *
     * <p>body {@code {recordsPublic}}；true=任何登录用户可查看该用户全部提交记录（默认），
     * false=仅本人+教师/管理员可查看。成功后返回更新后的用户信息。</p>
     */
    @Transactional
    public UserInfoVO updateRecordsPublic(RecordsPublicUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null || req.getRecordsPublic() == null) {
            throw new IllegalArgumentException("recordsPublic 不能为空");
        }
        boolean value = Boolean.TRUE.equals(req.getRecordsPublic());
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, cu.id())
                .set(User::getRecordsPublic, value));
        auditAuth("auth.records-public.update", cu.id(), cu.username(), true,
                "{\"recordsPublic\":" + value + "}");
        User fresh = userMapper.selectById(cu.id());
        if (fresh == null) {
            throw new UnauthorizedException("用户不存在");
        }
        return toVO(fresh);
    }

    /**
     * 自助设置「排行榜显示我」开关（阶段206）。
     *
     * <p>仅教师/管理员（持 identity.teacher / identity.admin 身份权限点）可设置；
     * 学生调用会被拒绝（403）。body {@code {showInRanking}}：true=在排行榜中显示我，
     * false=不在排行榜中显示（默认）。成功后返回更新后的用户信息。</p>
     */
    @Transactional
    public UserInfoVO updateShowInRanking(com.ojtime.web.auth.dto.ShowInRankingUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null || req.getShowInRanking() == null) {
            throw new IllegalArgumentException("showInRanking 不能为空");
        }
        // 仅教师/管理员可设置该开关；学生无意义（始终上榜）
        if (!roleService.isTeacherIdentity(cu.id())) {
            throw new org.springframework.security.access.AccessDeniedException("仅教师或管理员可设置排行榜显示开关");
        }
        boolean value = Boolean.TRUE.equals(req.getShowInRanking());
        userMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<User>()
                .eq(User::getId, cu.id())
                .set(User::getShowInRanking, value));
        auditAuth("auth.show-in-ranking.update", cu.id(), cu.username(), true,
                "{\"showInRanking\":" + value + "}");
        User fresh = userMapper.selectById(cu.id());
        if (fresh == null) {
            throw new UnauthorizedException("用户不存在");
        }
        return toVO(fresh);
    }

    /**
     * 校验用户密码是否匹配（兼容 Hydro PBKDF2 老账号）。
     *
     * <p>登录、自助改密与邮箱换绑（151）共用此逻辑，保证口径一致：
     * {@code hash_type='hydro'} 且 salt 非空 → PBKDF2；其余 → BCrypt。</p>
     */
    public boolean verifyPassword(User user, String rawPassword) {
        if (isHydroHash(user)) {
            return HydroPasswordVerifier.verify(rawPassword, user.getPasswordSalt(), user.getPasswordHash());
        }
        return passwordEncoder.matches(rawPassword, user.getPasswordHash());
    }

    /**
     * 是否为 Hydro PBKDF2 哈希（从 HydroOJ 迁移来的老账号）。
     */
    private boolean isHydroHash(User user) {
        return "hydro".equals(user.getHashType())
                && user.getPasswordSalt() != null
                && !user.getPasswordSalt().isEmpty();
    }

    /**
     * 当前登录用户信息。
     */
    public UserInfoVO me() {
        CurrentUser cu = AuthUtils.requireUser();
        User user = userMapper.selectById(cu.id());
        if (user == null) {
            throw new UnauthorizedException("用户不存在");
        }
        return toVO(user);
    }

    private UserInfoVO toVO(User user) {
        UserInfoVO vo = new UserInfoVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setPermission(user.getPermission());
        // 站点所有者（阶段32）：前端展示标记；所有者权限恒为全量
        vo.setIsOwner(roleService.isOwnerUser(user));
        // 系统账号（阶段194）：权限仍全量，但标识为「系统账号」
        vo.setIsSystem(roleService.isSystemUser(user));
        // 权限点：该用户全部角色的并集（阶段31；无角色数据时回退档位预设）；
        // 站点所有者直接返回全量（不查角色）
        vo.setPermissions(List.copyOf(roleService.effectivePermissions(user.getId(), user.getPermission())));
        vo.setStatus(user.getStatus());
        vo.setEmail(user.getEmail());
        vo.setRealname(user.getRealname());
        vo.setRealnameStatus(user.getRealnameStatus() == null ? 0 : user.getRealnameStatus());
        vo.setGradeId(user.getGradeId());
        vo.setCampusId(user.getCampusId());
        vo.setSchool(user.getSchool());
        vo.setCultureClass(user.getCultureClass());
        // 151 个性签名
        vo.setSignature(user.getSignature());
        // 172 提交记录公开开关
        vo.setRecordsPublic(user.getRecordsPublic() == null ? Boolean.TRUE : user.getRecordsPublic());
        // 比赛模式（备赛状态）
        vo.setContestMode(Boolean.TRUE.equals(user.getContestMode()));
        // 备赛编号（仅备赛状态时有值）：YH + 用户 id 补足 4 位
        vo.setContestNo(Boolean.TRUE.equals(user.getContestMode())
                ? com.ojtime.web.contestmode.service.ContestModeSubmitService.contestNo(user.getId())
                : null);
        // 135 头像：有 avatar_file_id 时给出访问地址（未设置 = null）
        vo.setAvatarUrl(avatarUrlOf(user));
        vo.setAvatarRejectedAt(user.getAvatarRejectedAt());
        vo.setAvatarRejectReason(user.getAvatarRejectReason());
        // 145 改名相关：免费态 / 费用 / 冷却 / 余额（供前端弹窗展示）
        int renameCount = user.getRenameCount() == null ? 0 : user.getRenameCount();
        vo.setRenameCount(renameCount);
        vo.setRenameFree(renameCount == 0);
        vo.setRenameCost(systemSettingService.getRenameCoinCost());
        vo.setRenameCooldownDays(RENAME_COOLDOWN_DAYS);
        vo.setNextRenameAt(user.getLastRenameAt() == null
                ? null : user.getLastRenameAt().plusDays(RENAME_COOLDOWN_DAYS));
        vo.setCoinBalance(user.getCoinBalance() == null ? 0L : user.getCoinBalance());
        // 排行榜显示开关（阶段206）：staff 默认 false（不上榜），学生无意义（始终上榜）
        vo.setShowInRanking(Boolean.TRUE.equals(user.getShowInRanking()));
        return vo;
    }

    /** 头像访问地址：{@code /api/files/{id}}；未设置或被管理员下架时返回 null。 */
    static String avatarUrlOf(User user) {
        Long fid = user.getAvatarFileId();
        // 阶段207：被下架的头像不再对外显示（前端自然回退默认头像）
        if (fid == null || user.getAvatarRejectedAt() != null) {
            return null;
        }
        return "/api/files/" + fid;
    }
}
