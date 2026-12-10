package com.ojtime.web.sensitive;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.sensitive.dto.SensitiveAllowWordPageVO;
import com.ojtime.web.sensitive.dto.SensitiveAllowWordRequest;
import com.ojtime.web.sensitive.dto.SensitiveAllowWordVO;
import com.ojtime.web.sensitive.dto.SensitiveHitLogVO;
import com.ojtime.web.sensitive.dto.SensitiveHitPageVO;
import com.ojtime.web.sensitive.dto.SensitiveImportRequest;
import com.ojtime.web.sensitive.dto.SensitiveImportResultVO;
import com.ojtime.web.sensitive.dto.SensitiveStatsVO;
import com.ojtime.web.sensitive.dto.SensitiveWordStatsVO;
import com.ojtime.web.sensitive.dto.SensitiveWordLogPageVO;
import com.ojtime.web.sensitive.dto.SensitiveWordLogVO;
import com.ojtime.web.sensitive.dto.SensitiveWordPageVO;
import com.ojtime.web.sensitive.dto.SensitiveWordRequest;
import com.ojtime.web.sensitive.dto.SensitiveWordVO;
import com.ojtime.web.sensitive.entity.SensitiveAllowWord;
import com.ojtime.web.sensitive.entity.SensitiveHitLog;
import com.ojtime.web.sensitive.entity.SensitiveWord;
import com.ojtime.web.sensitive.entity.SensitiveWordLog;
import com.ojtime.web.sensitive.mapper.SensitiveAllowWordMapper;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/**
 * 敏感词核心服务（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>职责：词库 / 豁免词缓存 + Aho-Corasick 自动机；{@link #checkOrThrow} 归一化 → 多模式匹配 →
 * 落命中日志 / 渐进处罚 / 拦截或替换；管理端词库 / 豁免词 CRUD、命中日志、统计。</p>
 *
 * <p>豁免：</p>
 * <ul>
 *   <li>用户豁免：{@code SYSTEM_USER_ID=1}、站点所有者、持 {@code identity.teacher}/{@code identity.admin}
 *       者（受 {@code sensitive.exemptStaff} 开关控制）</li>
 *   <li>豁免词：内容包含任一豁免词 → 整段跳过过滤（「整体词豁免」）</li>
 *   <li>正文图片 markdown 的 alt / URL 文件名也会被检查</li>
 * </ul>
 *
 * <p>失败模式：<b>fail-open</b>——组件异常时放行，绝不因过滤故障阻断正常发布。</p>
 */
@Service
public class SensitiveWordService {

    private static final Logger log = LoggerFactory.getLogger(SensitiveWordService.class);

    private static final long CACHE_TTL_MS = 30_000L;
    private static final int MAX_WORD_LENGTH = 255;
    private static final int MAX_REMARK_LENGTH = 255;

    private final SensitiveWordMapper wordMapper;
    private final SensitiveAllowWordMapper allowMapper;
    private final SensitiveHitLogMapper hitMapper;
    private final SensitiveWordLogMapper wordLogMapper;
    private final SensitiveSettings settings;
    private final SensitiveEnforcer enforcer;
    private final UserMapper userMapper;
    private final RolePermissionResolver permissionResolver;

    private volatile Snapshot snapshot;

    public SensitiveWordService(SensitiveWordMapper wordMapper,
                                SensitiveAllowWordMapper allowMapper,
                                SensitiveHitLogMapper hitMapper,
                                SensitiveWordLogMapper wordLogMapper,
                                SensitiveSettings settings,
                                SensitiveEnforcer enforcer,
                                UserMapper userMapper,
                                RolePermissionResolver permissionResolver) {
        this.wordMapper = wordMapper;
        this.allowMapper = allowMapper;
        this.hitMapper = hitMapper;
        this.wordLogMapper = wordLogMapper;
        this.settings = settings;
        this.enforcer = enforcer;
        this.userMapper = userMapper;
        this.permissionResolver = permissionResolver;
    }

    /** 词库快照：归一化模式串 + 原文 + 级别 + 归一化豁免词 + 拼音形态自动机。 */
    private record Snapshot(List<String> patterns,
                            List<String> rawWords,
                            int[] levels,
                            SensitiveMatcher matcher,
                            SensitiveMatcher pinyinMatcher,
                            List<String> pinyinRawWords,
                            int[] pinyinLevels,
                            List<String> allowPatterns,
                            long builtAt) {

        boolean hasPinyin() {
            return pinyinMatcher != null && pinyinLevels != null && pinyinLevels.length > 0;
        }
    }

    /** 单段文本扫描结果。 */
    private record Scan(List<SensitiveEnforcer.Hit> hits, List<int[]> ranges,
                        boolean sawLevel2, boolean sawHard, boolean pyLevel2) {
    }

    // ==================================================================
    // 匹配 / 拦截
    // ==================================================================

    public String checkOrThrow(Long uid, String scope, String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        try {
            SensitiveSettings.Cfg cfg = settings.load();
            if (!cfg.enabled()) {
                return text;
            }
            if (isExempt(uid, cfg)) {
                return text;
            }
            Snapshot snap = snapshot(cfg);
            if (snap.patterns().isEmpty()) {
                return text;
            }
            SensitiveNormalizer.Normalized n = SensitiveNormalizer.normalize(text, cfg.normalizeOptions());
            if (n.text().isEmpty()) {
                return text;
            }
            // 整体词豁免：内容含任一豁免词 → 跳过
            for (String aw : snap.allowPatterns()) {
                if (!aw.isEmpty() && n.text().contains(aw)) {
                    return text;
                }
            }

            boolean replaceMode = SensitiveSettings.ACTION_REPLACE.equals(cfg.action());
            LinkedHashSet<String> hitKeys = new LinkedHashSet<>();
            List<SensitiveEnforcer.Hit> hits = new ArrayList<>();
            List<int[]> ranges = new ArrayList<>();

            // 正文
            Scan s1 = scan(snap, n.text(), cfg.variantPinyin(), replaceMode,
                    n::originalIndexOf, n::originalIndexOf, true);
            merge(s1, hitKeys, hits, ranges);
            boolean unreplaceableL2 = s1.pyLevel2();

            // 正文图片 markdown 的 alt / 文件名
            for (SensitiveImageScan.Token t : SensitiveImageScan.extract(text)) {
                if (t.text() == null || t.text().isBlank()) {
                    continue;
                }
                SensitiveNormalizer.Normalized tn =
                        SensitiveNormalizer.normalize(t.text(), cfg.normalizeOptions());
                if (tn.text().isEmpty()) {
                    continue;
                }
                boolean canReplace = !t.detectionOnly();
                Scan s2 = scan(snap, tn.text(), cfg.variantPinyin(), replaceMode,
                        i -> canReplace ? t.start() + tn.originalIndexOf(i) : -1,
                        i -> canReplace ? t.start() + tn.originalIndexOf(i) : -1,
                        canReplace);
                if (s2.sawLevel2() && !canReplace) {
                    unreplaceableL2 = true;
                }
                if (s2.pyLevel2()) {
                    unreplaceableL2 = true;
                }
                merge(s2, hitKeys, hits, ranges);
            }

            if (hits.isEmpty()) {
                return text;
            }

            boolean hasLevel2 = false;
            boolean hasHard = false;
            for (SensitiveEnforcer.Hit h : hits) {
                if (h.level() == 2) {
                    hasLevel2 = true;
                }
                if (h.level() >= 3) {
                    hasHard = true;
                }
            }
            boolean blocked = hasHard || (hasLevel2 && (!replaceMode || unreplaceableL2));

            // 命中日志 + 自动禁言（独立事务；业务事务随后可能因 400 回滚）
            try {
                enforcer.recordAndEnforce(uid, scope, text, hits, cfg, blocked, hasHard);
            } catch (Exception e) {
                log.warn("敏感词命中落库/处罚失败（不影响拦截判定）: {}", e.toString());
            }

            if (blocked) {
                throw new IllegalArgumentException("内容含违规词：" + joinBlockWords(hits) + "，已拦截");
            }
            if (replaceMode && !ranges.isEmpty()) {
                return applyReplace(text, ranges);
            }
            return text;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.warn("敏感词检查异常（放行）: {}", e.toString());
            return text;
        }
    }

    /**
     * 图片 OCR 文本扫描（<b>非抛异常</b>版本，供异步图片审核 worker 调用）。
     *
     * <p>识别出的文字 → 归一化 → 多模式匹配（含拼音/变体）→ 命中落日志 / 按档位处罚。
     * 与正文不同：图片无法「替换放行」，故 level≥2 一律视为拦截（记 block）并触发渐进处罚。
     * 任何异常 fail-open，返回空列表，绝不抛出（不影响上传/worker）。</p>
     *
     * @param scope 命中日志场景（默认 image）
     * @return 命中词列表（空表示未命中 / 已放行）
     */
    public List<SensitiveEnforcer.Hit> scanImageText(Long uid, String scope, String text) {
        List<SensitiveEnforcer.Hit> empty = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return empty;
        }
        try {
            SensitiveSettings.Cfg cfg = settings.load();
            if (!cfg.enabled() || isExempt(uid, cfg)) {
                return empty;
            }
            Snapshot snap = snapshot(cfg);
            if (snap.patterns().isEmpty()) {
                return empty;
            }
            SensitiveNormalizer.Normalized n = SensitiveNormalizer.normalize(text, cfg.normalizeOptions());
            if (n.text().isEmpty()) {
                return empty;
            }
            for (String aw : snap.allowPatterns()) {
                if (!aw.isEmpty() && n.text().contains(aw)) {
                    return empty;
                }
            }
            Scan s = scan(snap, n.text(), cfg.variantPinyin(), false, i -> i, i -> i, false);
            LinkedHashSet<String> hitKeys = new LinkedHashSet<>();
            List<SensitiveEnforcer.Hit> hits = new ArrayList<>();
            List<int[]> ranges = new ArrayList<>();
            merge(s, hitKeys, hits, ranges);
            if (hits.isEmpty()) {
                return empty;
            }
            boolean hasLevel2 = false;
            boolean hasHard = false;
            for (SensitiveEnforcer.Hit h : hits) {
                if (h.level() == 2) {
                    hasLevel2 = true;
                }
                if (h.level() >= 3) {
                    hasHard = true;
                }
            }
            boolean blocked = hasHard || hasLevel2;
            String hitScope = (scope == null || scope.isBlank()) ? "image" : scope;
            try {
                enforcer.recordAndEnforce(uid, hitScope, text, hits, cfg, blocked, hasHard,
                        SensitiveEnforcer.SOURCE_IMAGE);
            } catch (Exception e) {
                log.warn("图片命中落库/处罚失败（不影响放行）: {}", e.toString());
            }
            return hits;
        } catch (Exception e) {
            log.warn("图片 OCR 敏感词检查异常（放行）: {}", e.toString());
            return empty;
        }
    }

    private Scan scan(Snapshot snap, String normText, boolean usePinyin, boolean replaceMode,
                      IntUnaryOperator mapStart, IntUnaryOperator mapEnd, boolean canReplace) {
        List<SensitiveEnforcer.Hit> hs = new ArrayList<>();
        List<int[]> rs = new ArrayList<>();
        boolean l2 = false;
        boolean h3 = false;
        // 记录「中文形态已命中」的词键，避免拼音形态对同一词重复计数（尤其 replace 模式）
        Set<String> cnKeys = new LinkedHashSet<>();
        for (SensitiveMatcher.Match m : snap.matcher().matchAll(normText)) {
            int pid = m.patternIndex();
            int lv = snap.levels()[pid];
            String raw = snap.rawWords().get(pid);
            hs.add(new SensitiveEnforcer.Hit(raw, lv));
            cnKeys.add(lv + "|" + raw);
            if (lv == 2) {
                l2 = true;
                if (replaceMode && canReplace) {
                    rs.add(new int[]{mapStart.applyAsInt(m.start()), mapEnd.applyAsInt(m.end())});
                }
            }
            if (lv >= 3) {
                h3 = true;
            }
        }
        // 拼音/谐音形态（附加匹配键）：仅当开关开启、存在拼音模式时做一次
        // （无中文时 toPinyin 原样返回，故用户直接输入的拼音串也能命中）
        boolean pyL2 = false;
        if (usePinyin && snap.hasPinyin()) {
            String py = PinyinSupport.toPinyin(normText);
            for (SensitiveMatcher.Match m : snap.pinyinMatcher().matchAll(py)) {
                int pid = m.patternIndex();
                int lv = snap.pinyinLevels()[pid];
                String raw = snap.pinyinRawWords().get(pid);
                if (cnKeys.contains(lv + "|" + raw)) {
                    continue; // 同一词已由中文形态命中，不重复计数
                }
                // 边界校验（2026-10-22 误判修复）：
                // 拼音模式形如 "\1tai\1du\1"，要求命中区间两端是分隔符或字符串边界，
                // 避免 "tai|duo" 中 "tai"+"du" 跨字拼接误命中 "taidu"。
                if (!pinyinBoundaryOk(py, m.start(), m.end())) {
                    continue;
                }
                hs.add(new SensitiveEnforcer.Hit(raw, lv));
                // 拼音形态无法回写替换（定位/长度不对应原文），替换模式下按拦截处理
                if (lv == 2) {
                    pyL2 = true;
                }
                if (lv >= 3) {
                    h3 = true;
                }
            }
        }
        return new Scan(hs, rs, l2, h3, pyL2);
    }

    private static void merge(Scan s, Set<String> hitKeys, List<SensitiveEnforcer.Hit> hits, List<int[]> ranges) {
        for (SensitiveEnforcer.Hit h : s.hits()) {
            String k = h.level() + "|" + h.word();
            if (hitKeys.add(k)) {
                hits.add(h);
            }
        }
        ranges.addAll(s.ranges());
    }

    private static String joinBlockWords(List<SensitiveEnforcer.Hit> hits) {
        StringBuilder sb = new StringBuilder();
        for (SensitiveEnforcer.Hit h : hits) {
            if (h.level() < 2) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('、');
            }
            sb.append(h.word());
        }
        return sb.toString();
    }

    private static String applyReplace(String text, List<int[]> ranges) {
        List<int[]> rs = new ArrayList<>(ranges);
        rs.sort((a, b) -> Integer.compare(a[0], b[0]));
        StringBuilder sb = new StringBuilder(text);
        int curEnd = -1;
        for (int[] r : rs) {
            int s = Math.max(r[0], curEnd);
            int e = Math.min(r[1], text.length());
            for (int i = s; i < e; i++) {
                sb.setCharAt(i, '*');
            }
            curEnd = Math.max(curEnd, e);
        }
        return sb.toString();
    }

    /** 用户豁免判定。 */
    private boolean isExempt(Long uid, SensitiveSettings.Cfg cfg) {
        if (uid == null) {
            return false;
        }
        if (uid == MuteService.SYSTEM_USER_ID) {
            return true;
        }
        if (!cfg.exemptStaff()) {
            return false;
        }
        try {
            if (permissionResolver.isProtected(uid)) {
                return true;
            }
            User u = userMapper.selectById(uid);
            if (u == null) {
                return false;
            }
            Set<String> perms = permissionResolver.effectivePermissions(uid, u.getPermission());
            return perms != null && (perms.contains(PermKeys.IDENTITY_TEACHER)
                    || perms.contains(PermKeys.IDENTITY_ADMIN));
        } catch (Exception e) {
            log.debug("豁免判定失败（按不豁免处理）: uid={}, err={}", uid, e.toString());
            return false;
        }
    }

    // ==================================================================
    // 快照
    // ==================================================================

    private Snapshot snapshot(SensitiveSettings.Cfg cfg) {
        Snapshot s = snapshot;
        long now = System.currentTimeMillis();
        if (s != null && now - s.builtAt() < CACHE_TTL_MS) {
            return s;
        }
        synchronized (this) {
            s = snapshot;
            if (s != null && System.currentTimeMillis() - s.builtAt() < CACHE_TTL_MS) {
                return s;
            }
            s = build(cfg);
            snapshot = s;
            return s;
        }
    }

    private Snapshot build(SensitiveSettings.Cfg cfg) {
        List<SensitiveWord> words = wordMapper.selectList(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getEnabled, true)
                .orderByAsc(SensitiveWord::getId));
        List<String> patterns = new ArrayList<>();
        List<String> raws = new ArrayList<>();
        List<Integer> levels = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        java.util.Map<String, Integer> seenIndex = new java.util.HashMap<>();
        for (SensitiveWord w : words) {
            String raw = w.getWord();
            if (raw == null || raw.isBlank()) {
                continue;
            }
            // 归一化选项必须与 checkOrThrow/匹配侧完全一致（否则含重复字/符号/emoji 的词会漏匹配）
            String norm = SensitiveNormalizer.normalize(raw, cfg.normalizeOptions()).text();
            int lv = w.getLevel() == null ? 2 : w.getLevel();
            Integer at = seenIndex.get(norm);
            if (at != null) {
                // 同归一化形式重复：取更严格的级别（硬拦优先）
                if (lv > levels.get(at)) {
                    levels.set(at, lv);
                }
                continue;
            }
            if (norm.isEmpty()) {
                continue;
            }
            seen.add(norm);
            seenIndex.put(norm, patterns.size());
            patterns.add(norm);
            raws.add(raw.trim());
            levels.add(lv);
        }
        int[] lv = new int[levels.size()];
        for (int i = 0; i < lv.length; i++) {
            lv[i] = levels.get(i);
        }

        List<String> allowPatterns = new ArrayList<>();
        for (SensitiveAllowWord a : allowMapper.selectList(null)) {
            if (a.getWord() == null || a.getWord().isBlank()) {
                continue;
            }
            // 豁免词同样用与匹配侧一致的归一化选项
            String norm = SensitiveNormalizer.normalize(a.getWord(), cfg.normalizeOptions()).text();
            if (!norm.isEmpty()) {
                allowPatterns.add(norm);
            }
        }

        SensitiveMatcher matcher = SensitiveMatcher.build(patterns);

        // 拼音/谐音变体：仅对「纯中文且长度≥2」的词生成拼音模式（防短词误伤），同级取更严格
        List<String> pyPatterns = new ArrayList<>();
        List<String> pyRaws = new ArrayList<>();
        List<Integer> pyLevels = new ArrayList<>();
        if (cfg.variantPinyin()) {
            java.util.Map<String, Integer> pyIndex = new java.util.HashMap<>();
            for (int i = 0; i < patterns.size(); i++) {
                String norm = patterns.get(i);
                if (norm.length() < 2 || !PinyinSupport.allChinese(norm)) {
                    continue;
                }
                String py = PinyinSupport.toPinyin(norm);
                if (py.isEmpty() || py.equals(norm)) {
                    continue;
                }
                int wlv = lv[i];
                Integer at = pyIndex.get(py);
                if (at != null) {
                    if (wlv > pyLevels.get(at)) {
                        pyLevels.set(at, wlv);
                    }
                    continue;
                }
                pyIndex.put(py, pyPatterns.size());
                pyPatterns.add(py);
                pyRaws.add(raws.get(i));
                pyLevels.add(wlv);
            }
        }
        int[] pyl = new int[pyLevels.size()];
        for (int i = 0; i < pyl.length; i++) {
            pyl[i] = pyLevels.get(i);
        }
        SensitiveMatcher pyMatcher = pyPatterns.isEmpty() ? null : SensitiveMatcher.build(pyPatterns);
        log.debug("敏感词库已加载: {} 条（拼音形态 {} 条）/ 豁免词 {} 条",
                patterns.size(), pyPatterns.size(), allowPatterns.size());
        return new Snapshot(patterns, raws, lv, matcher, pyMatcher, pyRaws, pyl,
                allowPatterns, System.currentTimeMillis());
    }

    /**
     * 拼音形态命中的边界校验。
     *
     * <p>拼音模式已用 {@link PinyinSupport#SEP} 把字隔开（如 {@code taidu} → {@code \1tai\1du\1}），
     * 但用户直接输入的连续英文（如 {@code taidu}）没有分隔符。此时要求：</p>
     * <ul>
     *   <li>命中区间两端处于「分隔符或串边界」，或</li>
     *   <li>命中区间两端相邻字符<b>不是字母</b>（避免 {@code taiduan} 命中 {@code taidu}）。</li>
     * </ul>
     *
     * <p>例子：{@code tihaozhongleitaiduole} 中 {@code taidu} 两端都是字母 → 不命中（误判修复）；
     * {@code taidu} 整体输入 → 命中。</p>
     */
    private static boolean pinyinBoundaryOk(String py, int start, int end) {
        if (py == null || start < 0 || end > py.length() || start >= end) {
            return false;
        }
        boolean leftOk;
        if (start == 0 || py.charAt(start - 1) == PinyinSupport.SEP) {
            leftOk = true;
        } else {
            // 两端需同时处于字边界；单纯「前一个不是字母」不够（如 t ai du）
            leftOk = !Character.isLetter(py.charAt(start - 1));
        }
        boolean rightOk;
        if (end == py.length() || py.charAt(end) == PinyinSupport.SEP) {
            rightOk = true;
        } else {
            rightOk = !Character.isLetter(py.charAt(end));
        }
        return leftOk && rightOk;
    }

    public void invalidate() {
        snapshot = null;
    }

    // ==================================================================
    // 管理端：词库 CRUD / 导入
    // ==================================================================

    public SensitiveWordPageVO list(String keyword, Integer level, Boolean enabled, String category, long page, long size) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看敏感词库");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        LambdaQueryWrapper<SensitiveWord> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(word) LIKE lower({0})", "%" + keyword.trim() + "%");
        }
        if (level != null) {
            qw.eq(SensitiveWord::getLevel, level);
        }
        if (enabled != null) {
            qw.eq(SensitiveWord::getEnabled, enabled);
        }
        if (category != null && !category.isBlank()) {
            qw.eq(SensitiveWord::getCategory, category.trim());
        }
        qw.orderByDesc(SensitiveWord::getId);
        Page<SensitiveWord> result = wordMapper.selectPage(new Page<>(p, s), qw);
        SensitiveWordPageVO vo = new SensitiveWordPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (SensitiveWord w : result.getRecords()) {
            vo.getItems().add(toVO(w));
        }
        return vo;
    }

    @Audit(action = "sensitive.word.create", targetType = "sensitive_word")
    @Transactional
    public SensitiveWordVO create(SensitiveWordRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限新增敏感词");
        String word = trimWord(req == null ? null : req.getWord());
        int level = normalizeLevel(req == null ? null : req.getLevel());
        boolean enabled = req == null || req.getEnabled() == null || req.getEnabled();
        String remark = trimRemark(req == null ? null : req.getRemark());
        requireNotExistsAt(word, level, null);

        SensitiveWord w = new SensitiveWord();
        w.setWord(word);
        w.setLevel(level);
        w.setEnabled(enabled);
        w.setCategory(trimCategory(req == null ? null : req.getCategory()));
        w.setRemark(remark);
        w.setCreatedBy(cu.id());
        w.setCreatedAt(OffsetDateTime.now());
        w.setUpdatedAt(OffsetDateTime.now());
        try {
            wordMapper.insert(w);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该敏感词已存在：" + word + "（级别 " + level + "）");
        }
        logChange(cu, "create", null, w, level, null);
        invalidate();
        return toVO(wordMapper.selectById(w.getId()));
    }

    @Audit(action = "sensitive.word.update", targetType = "sensitive_word", idArg = 0)
    @Transactional
    public SensitiveWordVO update(Long id, SensitiveWordRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限编辑敏感词");
        SensitiveWord w = wordMapper.selectById(id);
        if (w == null) {
            throw new IllegalArgumentException("敏感词不存在: id=" + id);
        }
        SensitiveWord before = copy(w);
        String newWord = w.getWord();
        int newLevel = w.getLevel() == null ? 2 : w.getLevel();
        if (req.getWord() != null) {
            newWord = trimWord(req.getWord());
            w.setWord(newWord);
        }
        if (req.getLevel() != null) {
            newLevel = normalizeLevel(req.getLevel());
            w.setLevel(newLevel);
        }
        requireNotExistsAt(newWord, newLevel, id);
        if (req.getEnabled() != null) {
            w.setEnabled(req.getEnabled());
        }
        if (req.getCategory() != null) {
            w.setCategory(trimCategory(req.getCategory()));
        }
        if (req.getRemark() != null) {
            w.setRemark(trimRemark(req.getRemark()));
        }
        w.setUpdatedAt(OffsetDateTime.now());
        try {
            wordMapper.updateById(w);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该敏感词已存在：" + w.getWord() + "（级别 " + newLevel + "）");
        }
        logChange(cu, "update", before, w, newLevel, null);
        invalidate();
        return toVO(wordMapper.selectById(id));
    }

    @Audit(action = "sensitive.word.delete", targetType = "sensitive_word", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限删除敏感词");
        SensitiveWord w = id == null ? null : wordMapper.selectById(id);
        if (w == null) {
            throw new IllegalArgumentException("敏感词不存在: id=" + id);
        }
        wordMapper.deleteById(id);
        logChange(cu, "delete", w, null, w.getLevel(), null);
        invalidate();
    }

    @Audit(action = "sensitive.word.import", targetType = "sensitive_word")
    @Transactional
    public SensitiveImportResultVO importWords(SensitiveImportRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限导入敏感词");
        int level = normalizeLevel(req == null ? null : req.getLevel());
        boolean enabled = req == null || req.getEnabled() == null || req.getEnabled();
        String remark = trimRemark(req == null ? null : req.getRemark());

        // 解析：words 列表（用请求 level）+ rawText（逐行；支持 "词,级别" CSV）
        java.util.List<String[]> pairs = new java.util.ArrayList<>();
        if (req != null && req.getWords() != null) {
            for (String s : req.getWords()) {
                if (s != null && !s.isBlank()) {
                    pairs.add(new String[]{s.trim(), null});
                }
            }
        }
        if (req != null && req.getRawText() != null) {
            for (String line : req.getRawText().split("\\r?\\n")) {
                String ln = line.trim();
                if (ln.isEmpty()) {
                    continue;
                }
                for (String tok : ln.split("[;；\\t]+")) {
                    String t = tok.trim();
                    if (!t.isEmpty()) {
                        pairs.add(parseImportToken(t));
                    }
                }
            }
        }

        SensitiveImportResultVO result = new SensitiveImportResultVO();
        Set<String> batchKey = new LinkedHashSet<>();
        for (String[] pair : pairs) {
            String word = pair[0];
            int lv = pair[1] == null ? level : Integer.parseInt(pair[1]);
            String key = word + "|" + lv;
            if (word.length() > MAX_WORD_LENGTH || !batchKey.add(key) || existsAt(word, lv)) {
                result.getSkippedWords().add(word);
                result.setSkipped(result.getSkipped() + 1);
                continue;
            }
            SensitiveWord w = new SensitiveWord();
            w.setWord(word);
            w.setLevel(lv);
            w.setEnabled(enabled);
            w.setRemark(remark);
            w.setCreatedBy(cu.id());
            w.setCreatedAt(OffsetDateTime.now());
            w.setUpdatedAt(OffsetDateTime.now());
            try {
                wordMapper.insert(w);
                result.setInserted(result.getInserted() + 1);
            } catch (DuplicateKeyException e) {
                result.getSkippedWords().add(word);
                result.setSkipped(result.getSkipped() + 1);
            }
        }
        if (result.getInserted() > 0) {
            SensitiveWordLog logRow = new SensitiveWordLog();
            logRow.setAction("import");
            logRow.setRemark("导入新增 " + result.getInserted() + " 条，跳过 " + result.getSkipped() + " 条");
            logRow.setLevel(level);
            logRow.setOperatorId(cu.id());
            logRow.setOperatorName(cu.username());
            logRow.setCreatedAt(OffsetDateTime.now());
            wordLogMapper.insert(logRow);
        }
        invalidate();
        result.setTotal(wordMapper.selectCount(null));
        return result;
    }

    // ==================================================================
    // 管理端：词库规模统计（概览，不返回词条内容）
    // ==================================================================

    /** 词库规模统计：总数 / 启用·停用 / 各级别条数。 */
    public SensitiveWordStatsVO wordStats() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看敏感词库统计");
        SensitiveWordStatsVO vo = new SensitiveWordStatsVO();
        Long total = wordMapper.selectCount(null);
        vo.setTotal(total == null ? 0L : total);
        Long enabled = wordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getEnabled, true));
        vo.setEnabled(enabled == null ? 0L : enabled);
        vo.setDisabled(vo.getTotal() - vo.getEnabled());
        vo.setLevel1(countLevel(1));
        vo.setLevel2(countLevel(2));
        vo.setLevel3(countLevel(3));
        return vo;
    }

    private long countLevel(int level) {
        Long c = wordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getLevel, level));
        return c == null ? 0L : c;
    }

    // ==================================================================
    // 管理端：CSV 文件导入（与导出同一格式 word,level,enabled,remark）
    // ==================================================================

    /** CSV 行。 */
    private record CsvRow(String word, int level, boolean enabled, String remark) {
    }

    /**
     * 导入 CSV 文本（列顺序 {@code word,level,enabled,remark}，与「导出词库」同格式）。
     *
     * @param content 文件内容（已按 UTF-8 解码）
     * @param mode    {@code merge}（默认：追加 / 同词同级别更新）或 {@code replace}（先清空再导入）
     */
    @Audit(action = "sensitive.word.import", targetType = "sensitive_word")
    @Transactional
    public SensitiveImportResultVO importCsv(String content, String mode) {
        CurrentUser cu = PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限导入敏感词");
        boolean replace = "replace".equalsIgnoreCase(mode == null ? "" : mode.trim());
        SensitiveImportResultVO result = new SensitiveImportResultVO();
        result.setMode(replace ? "replace" : "merge");

        List<CsvRow> rows = parseCsv(content, result);
        if (replace) {
            Long existing = wordMapper.selectCount(null);
            if (existing != null && existing > 0) {
                wordMapper.delete(new LambdaQueryWrapper<SensitiveWord>());
                result.setRemoved(existing.intValue());
            }
        }

        Set<String> batchKey = new LinkedHashSet<>();
        for (CsvRow r : rows) {
            String word = r.word();
            int lv = r.level();
            if (!batchKey.add(word + "|" + lv)) {
                result.setSkipped(result.getSkipped() + 1);
                addSkippedWord(result, word);
                continue;
            }
            SensitiveWord exist = findAt(word, lv);
            if (exist != null) {
                if (replace) {
                    result.setSkipped(result.getSkipped() + 1);
                    addSkippedWord(result, word);
                    continue;
                }
                exist.setEnabled(r.enabled());
                exist.setRemark(r.remark());
                exist.setUpdatedAt(OffsetDateTime.now());
                wordMapper.updateById(exist);
                result.setUpdated(result.getUpdated() + 1);
                continue;
            }
            SensitiveWord w = new SensitiveWord();
            w.setWord(word);
            w.setLevel(lv);
            w.setEnabled(r.enabled());
            w.setRemark(r.remark());
            w.setCreatedBy(cu.id());
            w.setCreatedAt(OffsetDateTime.now());
            w.setUpdatedAt(OffsetDateTime.now());
            try {
                wordMapper.insert(w);
                result.setInserted(result.getInserted() + 1);
            } catch (DuplicateKeyException e) {
                result.setSkipped(result.getSkipped() + 1);
                addSkippedWord(result, word);
            }
        }

        SensitiveWordLog logRow = new SensitiveWordLog();
        logRow.setAction("import");
        logRow.setRemark((replace ? "覆盖导入" : "合并导入")
                + "：新增 " + result.getInserted() + "，更新 " + result.getUpdated()
                + (replace ? "，清除 " + result.getRemoved() : "")
                + "，跳过 " + result.getSkipped());
        logRow.setOperatorId(cu.id());
        logRow.setOperatorName(cu.username());
        logRow.setCreatedAt(OffsetDateTime.now());
        wordLogMapper.insert(logRow);

        invalidate();
        Long totalAfter = wordMapper.selectCount(null);
        result.setTotal(totalAfter == null ? 0L : totalAfter);
        return result;
    }

    /** 解析 CSV（跳过表头；支持 UTF-8 BOM、双引号字段、逗号分隔）。 */
    private List<CsvRow> parseCsv(String content, SensitiveImportResultVO result) {
        List<CsvRow> rows = new ArrayList<>();
        if (content == null) {
            return rows;
        }
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        String[] lines = content.split("\r\n|\r|\n", -1);
        boolean headerChecked = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line == null || line.isBlank()) {
                continue;
            }
            int lineNo = i + 1;
            List<String> cols = splitCsvLine(line);
            if (!headerChecked) {
                headerChecked = true;
                String first = cols.isEmpty() ? "" : cols.get(0).trim().toLowerCase(java.util.Locale.ROOT);
                if (first.equals("word") || first.equals("词条") || first.equals("敏感词")) {
                    continue; // 表头
                }
            }
            String word = cols.isEmpty() ? "" : cols.get(0).trim();
            if (word.isEmpty()) {
                note(result, lineNo, "词条为空，已跳过");
                continue;
            }
            if (word.length() > MAX_WORD_LENGTH) {
                note(result, lineNo, "词条超过 " + MAX_WORD_LENGTH + " 字符，已跳过");
                continue;
            }
            int level = 2;
            if (cols.size() > 1) {
                String lv = cols.get(1).trim();
                if (!lv.isEmpty()) {
                    Integer parsed = parseLevel(lv);
                    if (parsed == null) {
                        note(result, lineNo, "级别非法(" + lv + ")，已跳过");
                        continue;
                    }
                    level = parsed;
                }
            }
            boolean enabled = true;
            if (cols.size() > 2) {
                String en = cols.get(2).trim();
                if (!en.isEmpty()) {
                    Boolean parsed = parseBool(en);
                    if (parsed == null) {
                        note(result, lineNo, "启用值非法(" + en + ")，已跳过");
                        continue;
                    }
                    enabled = parsed;
                }
            }
            String remark = cols.size() > 3 ? cols.get(3).trim() : null;
            if (remark != null) {
                if (remark.length() > MAX_REMARK_LENGTH) {
                    remark = remark.substring(0, MAX_REMARK_LENGTH);
                }
                if (remark.isEmpty()) {
                    remark = null;
                }
            }
            rows.add(new CsvRow(word, level, enabled, remark));
        }
        return rows;
    }

    private static void note(SensitiveImportResultVO r, int lineNo, String msg) {
        r.setSkipped(r.getSkipped() + 1);
        if (r.getErrors().size() < 50) {
            r.getErrors().add("第 " + lineNo + " 行：" + msg);
        }
    }

    private static void addSkippedWord(SensitiveImportResultVO r, String word) {
        if (r.getSkippedWords().size() < 100) {
            r.getSkippedWords().add(word);
        }
    }

    private static Integer parseLevel(String s) {
        String v = s.trim();
        switch (v) {
            case "1", "提示" -> {
                return 1;
            }
            case "2", "拦截" -> {
                return 2;
            }
            case "3", "硬拦" -> {
                return 3;
            }
            default -> {
            }
        }
        try {
            int n = Integer.parseInt(v);
            return (n >= 1 && n <= 3) ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Boolean parseBool(String s) {
        String v = s.trim().toLowerCase(java.util.Locale.ROOT);
        if (v.equals("true") || v.equals("1") || v.equals("yes") || v.equals("y")
                || v.equals("启用") || v.equals("是") || v.equals("开")) {
            return Boolean.TRUE;
        }
        if (v.equals("false") || v.equals("0") || v.equals("no") || v.equals("n")
                || v.equals("停用") || v.equals("否") || v.equals("关")) {
            return Boolean.FALSE;
        }
        return null;
    }

    /** 简单 CSV 行解析：支持双引号包裹字段与 "" 转义。 */
    private static List<String> splitCsvLine(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        sb.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    sb.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                out.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        out.add(sb.toString());
        return out;
    }

    private SensitiveWord findAt(String word, int level) {
        return wordMapper.selectOne(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getWord, word)
                .eq(SensitiveWord::getLevel, level)
                .last("limit 1"));
    }

    public SensitiveHitPageVO hits(Long userId, String action, Integer level, long page, long size) {
        return hits(userId, action, level, null, null, page, size);
    }

    public SensitiveHitPageVO hits(Long userId, String action, Integer level, String source, long page, long size) {
        return hits(userId, action, level, source, null, page, size);
    }

    /**
     * 命中日志分页。
     *
     * @param word 命中词原文精确匹配（可空）；二期新增，支撑规则页反查该词的全部命中记录。
     *             命中日志不存词条 id，改名/删除后的历史命中仍按当时记录的原文可查。
     */
    public SensitiveHitPageVO hits(Long userId, String action, Integer level, String source, String word,
                                   long page, long size) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看命中日志");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        LambdaQueryWrapper<SensitiveHitLog> qw = new LambdaQueryWrapper<>();
        if (userId != null) {
            qw.eq(SensitiveHitLog::getUserId, userId);
        }
        if (action != null && !action.isBlank()) {
            qw.eq(SensitiveHitLog::getAction, action.trim());
        }
        if (level != null) {
            qw.eq(SensitiveHitLog::getLevel, level);
        }
        if (source != null && !source.isBlank()) {
            qw.eq(SensitiveHitLog::getSource, source.trim());
        }
        if (word != null && !word.isBlank()) {
            qw.eq(SensitiveHitLog::getWord, word.trim());
        }
        qw.orderByDesc(SensitiveHitLog::getId);
        Page<SensitiveHitLog> result = hitMapper.selectPage(new Page<>(p, s), qw);

        Map<Long, String> names = usernames(result.getRecords());
        SensitiveHitPageVO vo = new SensitiveHitPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (SensitiveHitLog l : result.getRecords()) {
            SensitiveHitLogVO v = new SensitiveHitLogVO();
            v.setId(l.getId());
            v.setUserId(l.getUserId());
            v.setUsername(names.get(l.getUserId()));
            v.setWord(l.getWord());
            v.setLevel(l.getLevel());
            v.setScope(l.getScope());
            v.setContentExcerpt(l.getContentExcerpt());
            v.setAction(l.getAction());
            v.setSource(l.getSource());
            v.setMuteId(l.getMuteId());
            v.setCreatedAt(l.getCreatedAt());
            vo.getItems().add(v);
        }
        return vo;
    }

    // ==================================================================
    // 管理端：豁免词 CRUD
    // ==================================================================

    public SensitiveAllowWordPageVO listAllowWords(String keyword, long page, long size) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看豁免词");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        LambdaQueryWrapper<SensitiveAllowWord> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(word) LIKE lower({0})", "%" + keyword.trim() + "%");
        }
        qw.orderByDesc(SensitiveAllowWord::getId);
        Page<SensitiveAllowWord> result = allowMapper.selectPage(new Page<>(p, s), qw);
        SensitiveAllowWordPageVO vo = new SensitiveAllowWordPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (SensitiveAllowWord a : result.getRecords()) {
            vo.getItems().add(toAllowVO(a));
        }
        return vo;
    }

    @Audit(action = "sensitive.allow.create", targetType = "sensitive_allow_word")
    @Transactional
    public SensitiveAllowWordVO createAllowWord(SensitiveAllowWordRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限新增豁免词");
        String word = trimWord(req == null ? null : req.getWord());
        if (allowMapper.selectCount(new LambdaQueryWrapper<SensitiveAllowWord>()
                .eq(SensitiveAllowWord::getWord, word)) > 0) {
            throw new IllegalArgumentException("该豁免词已存在：" + word);
        }
        SensitiveAllowWord a = new SensitiveAllowWord();
        a.setWord(word);
        a.setRemark(trimRemark(req == null ? null : req.getRemark()));
        a.setCreatedBy(cu.id());
        a.setCreatedAt(OffsetDateTime.now());
        try {
            allowMapper.insert(a);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该豁免词已存在：" + word);
        }
        invalidate();
        return toAllowVO(allowMapper.selectById(a.getId()));
    }

    @Audit(action = "sensitive.allow.delete", targetType = "sensitive_allow_word", idArg = 0)
    @Transactional
    public void deleteAllowWord(Long id) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限删除豁免词");
        if (id == null || allowMapper.selectById(id) == null) {
            throw new IllegalArgumentException("豁免词不存在: id=" + id);
        }
        allowMapper.deleteById(id);
        invalidate();
    }

    // ==================================================================
    // 管理端：统计（误杀监控）
    // ==================================================================

    public SensitiveStatsVO stats(int days) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看敏感词统计");
        int d = days <= 0 ? 7 : Math.min(days, 365);
        OffsetDateTime since = OffsetDateTime.now().minusDays(d);

        SensitiveStatsVO vo = new SensitiveStatsVO();
        vo.setDays(d);
        Long total = hitMapper.selectCount(new LambdaQueryWrapper<SensitiveHitLog>()
                .ge(SensitiveHitLog::getCreatedAt, since));
        vo.setTotalHits(total == null ? 0L : total);

        for (Map<String, Object> row : hitMapper.topWords(since, 10)) {
            SensitiveStatsVO.WordCount c = new SensitiveStatsVO.WordCount();
            c.setWord(str(row.get("word")));
            c.setCount(num(row.get("cnt")));
            vo.getTopWords().add(c);
        }
        for (Map<String, Object> row : hitMapper.topUsers(since, 10)) {
            SensitiveStatsVO.UserCount c = new SensitiveStatsVO.UserCount();
            c.setUserId(row.get("user_id") == null ? null : num(row.get("user_id")));
            c.setUsername(str(row.get("username")));
            c.setCount(num(row.get("cnt")));
            vo.getTopUsers().add(c);
        }
        for (Map<String, Object> row : hitMapper.dailyTrend(since)) {
            SensitiveStatsVO.DayCount c = new SensitiveStatsVO.DayCount();
            c.setDay(str(row.get("day")));
            c.setCount(num(row.get("cnt")));
            vo.getDaily().add(c);
        }
        for (Map<String, Object> row : hitMapper.levelDistribution(since)) {
            SensitiveStatsVO.LevelCount c = new SensitiveStatsVO.LevelCount();
            c.setLevel(row.get("level") == null ? null : (int) num(row.get("level")));
            c.setCount(num(row.get("cnt")));
            vo.getLevels().add(c);
        }
        return vo;
    }

    // ------------------------------------------------------------------

    private Map<Long, String> usernames(List<SensitiveHitLog> rows) {
        Set<Long> ids = new LinkedHashSet<>();
        for (SensitiveHitLog l : rows) {
            if (l.getUserId() != null) {
                ids.add(l.getUserId());
            }
        }
        Map<Long, String> map = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (User u : userMapper.selectBatchIds(ids)) {
            map.put(u.getId(), u.getUsername());
        }
        return map;
    }

    private boolean existsAt(String word, int level) {
        return wordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getWord, word)
                .eq(SensitiveWord::getLevel, level)) > 0;
    }

    private void requireNotExistsAt(String word, int level, Long excludeId) {
        LambdaQueryWrapper<SensitiveWord> qw = new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getWord, word)
                .eq(SensitiveWord::getLevel, level);
        if (excludeId != null) {
            qw.ne(SensitiveWord::getId, excludeId);
        }
        if (wordMapper.selectCount(qw) > 0) {
            throw new IllegalArgumentException("该敏感词已存在：" + word + "（级别 " + level + "）");
        }
    }

    // ==================================================================
    // 导出 / 改动留档
    // ==================================================================

    /** 导出当前词库为 CSV（utf-8 BOM；列：word,level,enabled,remark）。 */
    public byte[] exportCsv() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限导出敏感词库");
        List<SensitiveWord> all = wordMapper.selectList(new LambdaQueryWrapper<SensitiveWord>()
                .orderByAsc(SensitiveWord::getId));
        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF');
        sb.append("word,level,enabled,remark\n");
        for (SensitiveWord w : all) {
            sb.append(csv(w.getWord())).append(',')
                    .append(w.getLevel() == null ? 2 : w.getLevel()).append(',')
                    .append(Boolean.TRUE.equals(w.getEnabled())).append(',')
                    .append(csv(w.getRemark())).append('\n');
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 改动留档分页。 */
    public SensitiveWordLogPageVO listLogs(String action, long page, long size) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看敏感词改动记录");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        LambdaQueryWrapper<SensitiveWordLog> qw = new LambdaQueryWrapper<>();
        if (action != null && !action.isBlank()) {
            qw.eq(SensitiveWordLog::getAction, action.trim());
        }
        qw.orderByDesc(SensitiveWordLog::getId);
        Page<SensitiveWordLog> result = wordLogMapper.selectPage(new Page<>(p, s), qw);
        SensitiveWordLogPageVO vo = new SensitiveWordLogPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (SensitiveWordLog l : result.getRecords()) {
            SensitiveWordLogVO v = new SensitiveWordLogVO();
            v.setId(l.getId());
            v.setAction(l.getAction());
            v.setWord(l.getWord());
            v.setLevel(l.getLevel());
            v.setBeforeValue(l.getBeforeValue());
            v.setAfterValue(l.getAfterValue());
            v.setRemark(l.getRemark());
            v.setOperatorId(l.getOperatorId());
            v.setOperatorName(l.getOperatorName());
            v.setCreatedAt(l.getCreatedAt());
            vo.getItems().add(v);
        }
        return vo;
    }

    private void logChange(CurrentUser cu, String action, SensitiveWord before, SensitiveWord after,
                           Integer level, String remark) {
        try {
            SensitiveWordLog l = new SensitiveWordLog();
            l.setAction(action);
            l.setWord(after != null ? after.getWord() : (before != null ? before.getWord() : null));
            l.setLevel(level != null ? level : (after != null ? after.getLevel()
                    : (before != null ? before.getLevel() : null)));
            l.setBeforeValue(before == null ? null : wordJson(before));
            l.setAfterValue(after == null ? null : wordJson(after));
            l.setRemark(remark);
            l.setOperatorId(cu == null ? null : cu.id());
            l.setOperatorName(cu == null ? null : cu.username());
            l.setCreatedAt(OffsetDateTime.now());
            wordLogMapper.insert(l);
        } catch (Exception e) {
            log.warn("敏感词改动留档失败（不影响主流程）: {}", e.toString());
        }
    }

    private static SensitiveWord copy(SensitiveWord w) {
        SensitiveWord c = new SensitiveWord();
        c.setId(w.getId());
        c.setWord(w.getWord());
        c.setLevel(w.getLevel());
        c.setEnabled(w.getEnabled());
        c.setRemark(w.getRemark());
        return c;
    }

    private static String wordJson(SensitiveWord w) {
        if (w == null) {
            return null;
        }
        return "{\"word\":\"" + esc(w.getWord()) + "\",\"level\":" + w.getLevel()
                + ",\"enabled\":" + w.getEnabled() + ",\"remark\":"
                + (w.getRemark() == null ? "null" : "\"" + esc(w.getRemark()) + "\"") + "}";
    }

    /** 解析导入 token：支持 "词" 与 "词,级别"（级别 1/2/3）。返回 [word, levelOrNull]。 */
    private static String[] parseImportToken(String t) {
        int idx = t.lastIndexOf(',');
        if (idx < 0) {
            idx = t.lastIndexOf('，');
        }
        if (idx > 0 && idx < t.length() - 1) {
            String lv = t.substring(idx + 1).trim();
            if (lv.equals("1") || lv.equals("2") || lv.equals("3")) {
                return new String[]{t.substring(0, idx).trim(), lv};
            }
        }
        return new String[]{t.trim(), null};
    }

    private static String csv(String v) {
        if (v == null) {
            return "";
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static String trimWord(String word) {
        if (word == null || word.isBlank()) {
            throw new IllegalArgumentException("敏感词不能为空");
        }
        String w = word.trim();
        if (w.length() > MAX_WORD_LENGTH) {
            throw new IllegalArgumentException("敏感词不能超过 " + MAX_WORD_LENGTH + " 字符");
        }
        return w;
    }

    /** 分类：trim + 截断 32 字；空 -> null。 */
    private static String trimCategory(String c) {
        if (c == null) return null;
        String v = c.trim();
        if (v.isEmpty()) return null;
        return v.length() > 32 ? v.substring(0, 32) : v;
    }

    private static String trimRemark(String remark) {
        if (remark == null) {
            return null;
        }
        String r = remark.trim();
        if (r.length() > MAX_REMARK_LENGTH) {
            throw new IllegalArgumentException("备注不能超过 " + MAX_REMARK_LENGTH + " 字符");
        }
        return r.isEmpty() ? null : r;
    }

    private static int normalizeLevel(Integer level) {
        if (level == null) {
            return 2;
        }
        if (level < 1 || level > 3) {
            throw new IllegalArgumentException("敏感词级别必须为 1（提示）/ 2（拦截）/ 3（硬拦）");
        }
        return level;
    }

    private static SensitiveWordVO toVO(SensitiveWord w) {
        SensitiveWordVO v = new SensitiveWordVO();
        v.setId(w.getId());
        v.setWord(w.getWord());
        v.setLevel(w.getLevel());
        v.setEnabled(w.getEnabled());
        v.setCategory(w.getCategory());
        v.setRemark(w.getRemark());
        v.setCreatedBy(w.getCreatedBy());
        v.setCreatedAt(w.getCreatedAt());
        v.setUpdatedAt(w.getUpdatedAt());
        return v;
    }

    private static SensitiveAllowWordVO toAllowVO(SensitiveAllowWord a) {
        SensitiveAllowWordVO v = new SensitiveAllowWordVO();
        v.setId(a.getId());
        v.setWord(a.getWord());
        v.setRemark(a.getRemark());
        v.setCreatedBy(a.getCreatedBy());
        v.setCreatedAt(a.getCreatedAt());
        return v;
    }
}
