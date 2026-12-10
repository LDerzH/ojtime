package com.ojtime.web.myfile.service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 「我的文件」上传校验（136）——<b>纯函数</b>，无 Spring / 无 IO，便于单测。
 *
 * <p>与 135 图片重编码路线的本质差异：136 <b>不做重编码</b>（会毁掉代码 / PDF / 压缩包），
 * 因此安全全靠：</p>
 * <ol>
 *   <li><b>扩展名白名单</b>（{@link #requireAllowedExt}）</li>
 *   <li><b>危险扩展名黑名单</b>（{@link #DANGEROUS_EXT}）——覆盖 exe/sh/bat/cmd/msi/dll/so/jar 等</li>
 *   <li><b>文件名清洗</b>：拒绝路径分隔符 / 空字节 / 隐藏名 / 保留名（{@link #sanitizeFileName}）</li>
 *   <li><b>双扩展名拒绝</b>：中间段命中黑名单即拒（{@link #requireNoDangerousSegment}）</li>
 *   <li><b>魔数嗅探（尽力而为）</b>：强类型校验魔数，文本类允许无魔数但拒绝二进制（{@link #sniffMagic}）</li>
 * </ol>
 *
 * <p>落盘名不使用用户文件名（= {@code hash.ext}），故路径穿越 / 双扩展名 / 空字节在存储层天然免疫；
 * 本类仍做前置拒绝，给出明确 400 文案。</p>
 *
 * <p>主防线是「白名单 + 下载恒 attachment + octet-stream + nosniff」，魔数只是地线。</p>
 */
public final class UserFileValidator {

    private UserFileValidator() {
    }

    /** 默认白名单（逗号分隔，与 {@code myfile.allowedExt} 兜底一致）。
     *  <p>138 起纳入常见图片类型（png/jpg/jpeg/gif/webp/bmp），使「我的文件」也支持图片在线预览。</p> */
    public static final String DEFAULT_ALLOWED_EXT =
            "pdf,zip,doc,docx,ppt,pptx,xls,xlsx,txt,md,cpp,c,h,hpp,py,java,js,ts,html,css,json,csv,7z,rar"
            + ",png,jpg,jpeg,gif,webp,bmp";

    /** 危险扩展名（明确禁止；黑名单只是双保险，白名单才是主门）。 */
    public static final Set<String> DANGEROUS_EXT = buildDangerous();

    /** 允许无魔数的「文本 / 代码族」扩展名。 */
    private static final Set<String> TEXT_EXT = Set.of(
            "txt", "md", "cpp", "c", "h", "hpp", "py", "java", "js", "ts", "html", "css", "json", "csv");

    /** 文件名最大长度（字符；PG VARCHAR(255) 按字符计，留余量）。 */
    private static final int MAX_NAME_LEN = 200;

    // ------------------------------------------------------------------
    // 文件名
    // ------------------------------------------------------------------

    /**
     * 清洗并校验文件名：取安全展示名。
     *
     * @throws IllegalArgumentException 含路径分隔符 / 空字节 / 非法或过长 / 空
     */
    public static String sanitizeFileName(String original) {
        if (original == null || original.isBlank()) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        if (original.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("非法文件名（包含空字节）");
        }
        if (original.indexOf('/') >= 0 || original.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("文件名不能包含路径分隔符");
        }
        // 去除控制字符（保留可见字符与常规空白，再去首尾空白）
        StringBuilder sb = new StringBuilder(original.length());
        for (int i = 0; i < original.length(); i++) {
            char ch = original.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                continue;
            }
            sb.append(ch);
        }
        String name = sb.toString().trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        if (".".equals(name) || "..".equals(name)) {
            throw new IllegalArgumentException("非法文件名");
        }
        if (name.startsWith(".")) {
            throw new IllegalArgumentException("非法文件名（不能以点开头）");
        }
        if (name.length() > MAX_NAME_LEN) {
            // 尽量保留扩展名
            String ext = extOfLenient(name);
            if (ext != null && MAX_NAME_LEN > ext.length() + 6) {
                int keep = MAX_NAME_LEN - ext.length() - 1;
                name = name.substring(0, keep) + "." + ext;
            } else {
                name = name.substring(0, MAX_NAME_LEN);
            }
        }
        return name;
    }

    /** 取小写扩展名（无点）；无扩展名 → 400。 */
    public static String extOf(String fileName) {
        String ext = extOfLenient(fileName);
        if (ext == null) {
            throw new IllegalArgumentException("文件缺少扩展名（无法判断类型）");
        }
        return ext;
    }

    /** 取小写扩展名；无则返回 null（不抛）。 */
    public static String extOfLenient(String fileName) {
        if (fileName == null) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            return null;
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // 扩展名规则
    // ------------------------------------------------------------------

    /** 危险扩展名（先于白名单判定，文案更明确）。 */
    public static void requireNotDangerousExt(String ext) {
        if (ext != null && DANGEROUS_EXT.contains(ext.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("出于安全考虑，不允许上传 " + ext + " 类型的文件");
        }
    }

    /** 白名单校验。 */
    public static void requireAllowedExt(String ext, Set<String> allowed) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        if (!allowed.contains(e)) {
            throw new IllegalArgumentException("不支持的文件类型: " + (e.isEmpty() ? "(未知)" : e));
        }
    }

    /**
     * 拒绝双扩展名：文件名按 {@code .} 切分，除最后一段外任一段命中黑名单即拒。
     * 例：{@code evil.php.pdf}、{@code x.exe.png}、{@code a.sh.txt}。
     *
     * <p>只判<b>长度 ≥ 3</b> 的中间段，避免误伤 {@code a.pdf}（中间段 {@code a}）、
     * {@code v2.final.pdf}（{@code v2}）之类；短扩展名（sh/so/pl/rb）的伪装由魔数嗅探兜底。</p>
     */
    public static void requireNoDangerousSegment(String fileName) {
        if (fileName == null) {
            return;
        }
        String[] segs = fileName.split("\\.", -1);
        for (int i = 0; i < segs.length - 1; i++) {
            String s = segs[i].trim().toLowerCase(Locale.ROOT);
            if (s.length() >= 3 && DANGEROUS_EXT.contains(s)) {
                throw new IllegalArgumentException("文件名包含可疑的双扩展名（" + s + "）");
            }
        }
    }

    // ------------------------------------------------------------------
    // 魔数嗅探（尽力而为）
    // ------------------------------------------------------------------

    /**
     * 魔数嗅探：不信任扩展名与 Content-Type。
     *
     * <ul>
     *   <li>强校验族（pdf/zip/docx/pptx/xlsx/7z/rar/doc/xls/ppt）：魔数与扩展名不符 → 400</li>
     *   <li>文本 / 代码族：允许无魔数，但若出现 NUL 字节或命中危险二进制魔数 → 400</li>
     *   <li>未知类型（配置新增的白名单）：只做通用二进制防护</li>
     * </ul>
     */
    public static void sniffMagic(String ext, byte[] data) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        byte[] head = data == null ? new byte[0] : data;
        switch (e) {
            case "pdf" -> requireAny(head, e, MAGIC_PDF);
            case "zip", "docx", "pptx", "xlsx" -> requireAny(head, e, MAGIC_ZIP3, MAGIC_ZIP5, MAGIC_ZIP7);
            case "7z" -> requireAny(head, e, MAGIC_7Z);
            case "rar" -> requireAny(head, e, MAGIC_RAR4, MAGIC_RAR5);
            case "doc", "xls", "ppt" -> requireAny(head, e, MAGIC_OLE2, MAGIC_ZIP3);
            case "png" -> requireAny(head, e, MAGIC_PNG);
            case "jpg", "jpeg" -> requireAny(head, e, MAGIC_JPEG);
            case "gif" -> requireAny(head, e, MAGIC_GIF87, MAGIC_GIF89);
            case "bmp" -> requireAny(head, e, MAGIC_BMP);
            case "webp" -> requireWebp(head, e);
            default -> {
                if (TEXT_EXT.contains(e) || !e.isEmpty()) {
                    requireNotBinary(head, e);
                }
            }
        }
    }

    /** WebP：RIFF 容器 + 偏移 8 处的 WEBP 标识。 */
    private static void requireWebp(byte[] data, String ext) {
        if (startsWith(data, MAGIC_RIFF) && matchesAt(data, 8, MAGIC_WEBP)) {
            return;
        }
        throw new IllegalArgumentException("文件内容与扩展名不符（疑似伪造扩展名: " + ext + "）");
    }

    /** 命中任一前缀则通过，否则 400。 */
    private static void requireAny(byte[] data, String ext, byte[]... magics) {
        for (byte[] m : magics) {
            if (startsWith(data, m)) {
                return;
            }
        }
        throw new IllegalArgumentException("文件内容与扩展名不符（疑似伪造扩展名: " + ext + "）");
    }

    /** 通用二进制防护：NUL 字节或已知危险魔数 → 400（用于文本/未知类型）。 */
    private static void requireNotBinary(byte[] data, String ext) {
        if (startsWith(data, MAGIC_MZ) || startsWith(data, MAGIC_ELF)
                || startsWith(data, MAGIC_OLE2) || startsWith(data, MAGIC_7Z)
                || startsWith(data, MAGIC_RAR4) || startsWith(data, MAGIC_ZIP3)) {
            throw new IllegalArgumentException("文件内容与扩展名不符（疑似伪造扩展名: " + ext + "）");
        }
        int n = Math.min(data.length, 8192);
        for (int i = 0; i < n; i++) {
            if (data[i] == 0) {
                throw new IllegalArgumentException("文件内容与扩展名不符（二进制内容: " + ext + "）");
            }
        }
    }

    // ------------------------------------------------------------------
    // MIME（仅展示用；下载统一 octet-stream）
    // ------------------------------------------------------------------

    /** 按扩展名猜展示用 MIME；未知返回 application/octet-stream。 */
    public static String guessMime(String ext) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        return switch (e) {
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            case "zip" -> "application/zip";
            case "7z" -> "application/x-7z-compressed";
            case "rar" -> "application/vnd.rar";
            case "doc" -> "application/msword";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xls" -> "application/vnd.ms-excel";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "ppt" -> "application/vnd.ms-powerpoint";
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "txt" -> "text/plain";
            case "md" -> "text/markdown";
            case "csv" -> "text/csv";
            case "html" -> "text/html";
            case "css" -> "text/css";
            case "json" -> "application/json";
            case "js" -> "text/javascript";
            case "ts" -> "text/plain";
            case "py" -> "text/x-python";
            case "java" -> "text/x-java-source";
            case "c", "h" -> "text/x-c";
            case "cpp", "hpp" -> "text/x-c++";
            default -> "application/octet-stream";
        };
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 数据是否以前缀开头。 */
    static boolean startsWith(byte[] data, byte[] prefix) {
        if (data == null || prefix == null || data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** 数据是否在 {@code offset} 处匹配前缀（用于 WebP 等非头部标识）。 */
    static boolean matchesAt(byte[] data, int offset, byte[] magic) {
        if (data == null || magic == null || offset < 0 || data.length < offset + magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (data[offset + i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) v[i];
        }
        return b;
    }

    private static final byte[] MAGIC_PDF = bytes(0x25, 0x50, 0x44, 0x46);                    // %PDF
    private static final byte[] MAGIC_ZIP3 = bytes(0x50, 0x4B, 0x03, 0x04);                   // PK\x03\x04
    private static final byte[] MAGIC_ZIP5 = bytes(0x50, 0x4B, 0x05, 0x06);                   // PK\x05\x06（空档）
    private static final byte[] MAGIC_ZIP7 = bytes(0x50, 0x4B, 0x07, 0x08);                   // PK\x07\x08（分卷）
    private static final byte[] MAGIC_7Z = bytes(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C);         // 7z
    private static final byte[] MAGIC_RAR4 = bytes(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00); // Rar!\x1a\x07\x00
    private static final byte[] MAGIC_RAR5 = bytes(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00);
    private static final byte[] MAGIC_OLE2 = bytes(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1);
    private static final byte[] MAGIC_MZ = bytes(0x4D, 0x5A);                                 // PE/EXE
    private static final byte[] MAGIC_ELF = bytes(0x7F, 0x45, 0x4C, 0x46);                    // ELF
    // 图片（138）
    private static final byte[] MAGIC_PNG = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
    private static final byte[] MAGIC_JPEG = bytes(0xFF, 0xD8, 0xFF);
    private static final byte[] MAGIC_GIF87 = bytes(0x47, 0x49, 0x46, 0x38, 0x37, 0x61);       // GIF87a
    private static final byte[] MAGIC_GIF89 = bytes(0x47, 0x49, 0x46, 0x38, 0x39, 0x61);       // GIF89a
    private static final byte[] MAGIC_BMP = bytes(0x42, 0x4D);                                // BM
    private static final byte[] MAGIC_RIFF = bytes(0x52, 0x49, 0x46, 0x46);                   // RIFF
    private static final byte[] MAGIC_WEBP = bytes(0x57, 0x45, 0x42, 0x50);                   // WEBP

    private static Set<String> buildDangerous() {
        Set<String> s = new LinkedHashSet<>(Set.of(
                "exe", "sh", "bat", "cmd", "msi", "dll", "so", "jar", "com", "scr", "vbs", "vbe",
                "ps1", "php", "phtml", "asp", "aspx", "jsp", "cgi", "pl", "rb", "elf", "bin", "o",
                "a", "dylib", "sys", "reg", "lnk", "apk", "app", "deb", "rpm", "iso", "img", "dmg",
                "pyc", "class", "war", "ear", "hta", "sh4", "run"));
        return s;
    }
}
