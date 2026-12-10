package com.ojtime.web.sensitive;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 敏感词匹配前的文本归一化（阶段「敏感词过滤 + 自动禁言」/「变体识别」）。
 *
 * <p>目的：防绕过。把用户输入与词库都按同一规则归一化后再匹配，使
 * 「加空格/标点、全角、大小写、简繁、拆字、零宽插入、emoji 隔断、重复字符」等变体无法绕过。</p>
 *
 * <p>流水线顺序（见 {@link #normalize(String, Options)}）：
 * 原始 → 去控制符/零宽 → 去空白 → 全半角 → 小写 → 简繁 → emoji 去 → 去符号 →
 * 重复压缩。（拼音展开为额外匹配键，在匹配层完成，见 {@link PinyinSupport}。）</p>
 *
 * <p>繁→简字表为内嵌资源 {@code trad-simp.tsv}，来源 <b>OpenCC TSCharacters.txt</b>
 * （Apache-2.0），运行时零第三方依赖；资源缺失时不做繁→简（fail-open）。</p>
 *
 * <p>{@link Normalized} 额外维护「归一化下标 → 原文下标」映射，供替换 / 定位回原文。
 * 注意重复压缩会丢弃重复字符，映射取该次出现的原文下标。</p>
 */
public final class SensitiveNormalizer {

    private SensitiveNormalizer() {
    }

    /** 归一化结果：{@link #text()} 为归一化文本，{@link #map()} 长度 = text.length()+1。 */
    public record Normalized(String text, int[] map) {

        /** 归一化下标 k 对应的原文起始下标（k == text.length() 时为原文长度，表示「到末尾」）。 */
        public int originalIndexOf(int k) {
            int idx = Math.max(0, Math.min(k, map.length - 1));
            return map[idx];
        }
    }

    /**
     * 变体归一化选项（各为独立开关）。
     *
     * @param convertTrad     繁 → 简
     * @param stripSymbols    去除所有非「字母/数字/汉字」字符（拆字、符号插入、零宽等）
     * @param stripEmoji      emoji 视作分隔符去除（防 emoji 隔断）
     * @param collapseRepeats 连续重复字符压缩为一个（防「草草泥泥马马」）
     */
    public record Options(boolean convertTrad, boolean stripSymbols,
                          boolean stripEmoji, boolean collapseRepeats) {

        public static final Options PLAIN = new Options(false, false, false, false);
    }

    private static final String RESOURCE_TRAD_SIMP = "/com/ojtime/web/sensitive/trad-simp.tsv";

    /** 需要剔除的标点 / 符号（含中英文常见形态）。 */
    private static final Set<Character> PUNCT = buildPunct();

    /** 繁体 → 简体字表（内嵌资源，OpenCC TSCharacters，Apache-2.0）。 */
    private static final Map<Character, Character> TRAD_TO_SIMP = loadTradToSimp();

    /**
     * 兼容旧调用：仅做既有归一（去空白/标点、全半角、小写、可选繁简）。
     */
    public static Normalized normalize(String text, boolean convertTrad) {
        return normalize(text, new Options(convertTrad, false, false, false));
    }

    /**
     * 完整变体归一化。
     */
    public static Normalized normalize(String text, Options opt) {
        if (text == null || text.isEmpty()) {
            return new Normalized("", new int[]{0});
        }
        Options o = opt == null ? Options.PLAIN : opt;
        StringBuilder sb = new StringBuilder(text.length());
        int[] tmp = new int[text.length() + 1];
        int n = 0;
        int prevCp = -1;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);

            // 1) 控制字符 / 零宽 / 变体选择符：永远剔除
            if (isControlOrZeroWidth(cp)) {
                i += cc;
                continue;
            }
            // 2) 空白：永远剔除（原有行为）
            if (isWhitespace(cp)) {
                i += cc;
                continue;
            }

            int v = cp;
            // 3) 全角 → 半角（ASCII 可见区）
            if (v >= 0xFF01 && v <= 0xFF5E) {
                v -= 0xFEE0;
            }
            // 4) 小写
            v = Character.toLowerCase(v);
            // 5) 繁 → 简
            if (o.convertTrad() && v <= 0xFFFF) {
                Character s = TRAD_TO_SIMP.get((char) v);
                if (s != null) {
                    v = s;
                }
            }
            // 6) emoji：视作分隔符剔除
            if (o.stripEmoji() && isEmoji(cp)) {
                i += cc;
                continue;
            }
            // 7) 符号：stripSymbols 时剔除所有非「字母/数字/汉字」；否则仅剔除既有标点集
            if (o.stripSymbols()) {
                if (!Character.isLetterOrDigit(v)) {
                    i += cc;
                    continue;
                }
            } else if (v <= 0xFFFF && PUNCT.contains((char) v)) {
                i += cc;
                continue;
            }
            // 8) 重复压缩（按归一化后的码点）
            if (o.collapseRepeats() && v == prevCp) {
                i += cc;
                continue;
            }
            prevCp = v;

            tmp[n] = i;
            if (v <= 0xFFFF) {
                sb.append((char) v);
            } else {
                sb.appendCodePoint(v);
            }
            n++;
            i += cc;
        }
        int[] map = new int[n + 1];
        System.arraycopy(tmp, 0, map, 0, n);
        map[n] = text.length();
        return new Normalized(sb.toString(), map);
    }

    // ------------------------------------------------------------------

    private static boolean isControlOrZeroWidth(int cp) {
        if (cp < 0x20 || cp == 0x7F || (cp >= 0x80 && cp <= 0x9F)) {
            return true;
        }
        // 零宽 / 词连接符 / 变体选择符 / BOM
        return cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0x2060
                || cp == 0xFEFF || (cp >= 0xFE00 && cp <= 0xFE0F);
    }

    private static boolean isWhitespace(int cp) {
        return cp == 0x3000 || cp == 0x00A0 || Character.isWhitespace(cp);
    }

    /** 常见 emoji / 装饰符号区段（视作分隔符剔除）。 */
    private static boolean isEmoji(int cp) {
        return (cp >= 0x1F000 && cp <= 0x1FAFF)
                || (cp >= 0x2190 && cp <= 0x21FF)
                || (cp >= 0x2300 && cp <= 0x23FF)
                || (cp >= 0x2600 && cp <= 0x27BF)
                || (cp >= 0x2B00 && cp <= 0x2BFF)
                || (cp >= 0xFE00 && cp <= 0xFE0F);
    }

    private static Set<Character> buildPunct() {
        Set<Character> s = new HashSet<>();
        String p = "`~!@#$%^&*()-_=+[]{}|\\;:'\",.<>/?"
                + "·~！＠＃￥％…＆×（）——－＿＝＋【】｛｝｜＼；：＇＂，。、《》〈〉「」『』〔〕…‥・·〜～‘’“”"
                + "±§¶©®™°′″€£¥¢○●◆◇■□▲△▼▽★☆※→←↑↓↔⇒⇔∵∴"
                + "\u200B\u200C\u200D\uFEFF"; // 零宽字符
        for (int i = 0; i < p.length(); i++) {
            s.add(p.charAt(i));
        }
        return s;
    }

    private static Map<Character, Character> loadTradToSimp() {
        Map<Character, Character> m = new HashMap<>(8192);
        try (InputStream in = SensitiveNormalizer.class.getResourceAsStream(RESOURCE_TRAD_SIMP)) {
            if (in == null) {
                return m;
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab + 1 >= line.length()) {
                    continue;
                }
                m.putIfAbsent(line.charAt(0), line.charAt(tab + 1));
            }
        } catch (Exception e) {
            // 空表 → 不做繁→简（fail-open）
        }
        return m;
    }
}
