package com.ojtime.web.sensitive;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 轻量汉字→拼音支持（阶段「敏感词变体识别」）。
 *
 * <p>为「拼音/谐音变体」提供无重依赖的字→拼音映射：数据表以资源
 * {@code /com/ojtime/web/sensitive/pinyin-data.tsv} 形式内嵌（每行 {@code 字\t拼音}，
 * 去声调、取常用读音，仅 BMP 汉字区）。数据由 {@code mozillazg/pinyin-data} 生成，
 * 该项目为 <b>MIT 许可证</b>，运行时零第三方依赖。</p>
 *
 * <p>失败模式 fail-open：资源缺失/解析异常时表为空，拼音匹配自动失效，不影响主流程。</p>
 */
public final class PinyinSupport {

    private static final String RESOURCE = "/com/ojtime/web/sensitive/pinyin-data.tsv";

    private static final Map<Integer, String> TABLE = load();

    private PinyinSupport() {
    }

    /** 是否已知该码点的拼音（即是否为可转拼音的汉字）。 */
    public static boolean isChinese(int cp) {
        return TABLE.containsKey(cp);
    }

    /** 文本中是否含至少一个汉字（短路优化用）。 */
    public static boolean hasChinese(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (TABLE.containsKey(cp)) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    /** 整串是否**全部**为汉字（且非空）；用于「只对纯中文词做拼音展开」的判定。 */
    public static boolean allChinese(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (!TABLE.containsKey(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    /** 单字拼音（无则 null）。 */
    public static String pinyinOf(int cp) {
        return TABLE.get(cp);
    }

    /**
     * 文本 → 拼音形态：汉字替换为拼音串，**字与字之间用 {@link #SEP} 分隔**，其余字符原样保留。
     *
     * <p><b>为什么必须分隔（2026-10-22 误判修复）</b>：不分隔时「题号种类太多了」→
     * {@code tihaozhongleitaiduole}，其中 {@code ...tai|duo...} 恰好包含「台独」的拼音
     * {@code taidu}，导致正常语句被当政治敏感词拦截。
     * 用分隔符后，拼音词的边界与汉字边界一致，避免跨字拼接造成的误命中。</p>
     *
     * <p>例：「草泥马」→「cao|ni|ma」；「cao ni」→「cao ni」。</p>
     */
    public static String toPinyin(String s) {
        if (s == null || s.isEmpty()) {
            return s == null ? "" : s;
        }
        if (!hasChinese(s)) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length() * 4);
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            String py = TABLE.get(cp);
            if (py != null) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != SEP) {
                    sb.append(SEP);
                }
                sb.append(py);
                sb.append(SEP);
            } else {
                sb.appendCodePoint(cp);
            }
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    /** 拼音字间分隔符（不可打印，避免与用户真实输入冲突）。 */
    public static final char SEP = '\u0001';

    /** 表规模（诊断用）。 */
    public static int size() {
        return TABLE.size();
    }

    private static Map<Integer, String> load() {
        Map<Integer, String> m = new HashMap<>(32768);
        try (InputStream in = PinyinSupport.class.getResourceAsStream(RESOURCE)) {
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
                if (tab <= 0) {
                    continue;
                }
                int cp = line.codePointAt(0);
                String py = line.substring(tab + 1).trim();
                if (!py.isEmpty()) {
                    m.putIfAbsent(cp, py);
                }
            }
        } catch (Exception e) {
            // 空表 → 拼音匹配失效（fail-open）
        }
        return m;
    }
}
