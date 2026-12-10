package com.ojtime.web.sensitive;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正文中的 Markdown 图片（{@code ![alt](url)}）扫描（阶段「敏感词过滤 + 自动禁言」追加）。
 *
 * <p>作用：把图片 <b>alt 文本</b>与 <b>URL 文件名</b>抽出来单独过一遍敏感词
 * （兜一层，不做 OCR）。URL 文件名额外做一次 percent 解码用于「检测」（不可回写替换，
 * 见 {@link Token#detectionOnly()}）。</p>
 */
final class SensitiveImageScan {

    private SensitiveImageScan() {
    }

    private static final Pattern MD_IMAGE = Pattern.compile("!\\[([^\\]]*)\\]\\(([^)\\s]+)");

    /**
     * 一个待检片段。
     *
     * @param start         在原文中的起始下标（detectionOnly 时为 -1）
     * @param end           在原文中的结束下标（detectionOnly 时为 -1）
     * @param text          片段文本
     * @param detectionOnly true=仅检测（无法回写替换，命中拦截档时按拦截处理）
     */
    record Token(int start, int end, String text, boolean detectionOnly) {
    }

    static List<Token> extract(String content) {
        List<Token> out = new ArrayList<>();
        if (content == null || content.isEmpty()) {
            return out;
        }
        Matcher m = MD_IMAGE.matcher(content);
        while (m.find()) {
            // alt
            int altStart = m.start(1);
            int altEnd = m.end(1);
            if (altEnd > altStart) {
                out.add(new Token(altStart, altEnd, content.substring(altStart, altEnd), false));
            }
            // url 文件名
            String url = m.group(2);
            String fileName = fileNameOf(url);
            if (!fileName.isEmpty()) {
                int idx = content.indexOf(url, m.start(2));
                if (idx >= 0) {
                    int fnStart = idx + url.lastIndexOf('/') + 1;
                    out.add(new Token(fnStart, fnStart + fileName.length(), fileName, false));
                }
                // percent 解码（仅检测）
                String decoded = urlDecode(fileName);
                if (!decoded.equals(fileName) && !decoded.isBlank()) {
                    out.add(new Token(-1, -1, decoded, true));
                }
            }
        }
        return out;
    }

    private static String fileNameOf(String url) {
        String u = url;
        int q = u.indexOf('?');
        if (q >= 0) {
            u = u.substring(0, q);
        }
        int h = u.indexOf('#');
        if (h >= 0) {
            u = u.substring(0, h);
        }
        int slash = u.lastIndexOf('/');
        return slash >= 0 ? u.substring(slash + 1) : u;
    }

    /** 简易 percent 解码（UTF-8）。非法序列原样保留。 */
    static String urlDecode(String s) {
        try {
            return java.net.URLDecoder.decode(s, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return s;
        }
    }
}
