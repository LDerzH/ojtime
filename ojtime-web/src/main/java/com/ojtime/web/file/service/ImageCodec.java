package com.ojtime.web.file.service;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * 图片编解码器（135，<b>纯函数、无状态</b>）。安全上传的「最硬一道防线」。
 *
 * <p>职责（见方案 §4.3 第 4/5 条）：</p>
 * <ol>
 *   <li><b>魔数嗅探</b> {@link #sniff(byte[])}：读文件头判定真实类型（不信任扩展名与 Content-Type）。</li>
 *   <li><b>解码炸弹防护</b>：先用 {@link ImageReader} 读头部宽高，{@code width*height > maxPixels}
 *       直接拒绝，绝不进入全量解码。</li>
 *   <li><b>重新编码</b> {@link #reencode(byte[], Kind, long)}：{@code ImageIO.read} → {@code ImageIO.write}
 *       重写为全新字节流。物理摧毁「图头 + 尾部拼接代码」的图片马（polyglot），
 *       并顺带剥离 EXIF/GPS/相机型号等元数据。</li>
 * </ol>
 *
 * <p>失败语义：非图片 / 损坏 / 超像素 / 读不出像素 → 抛 {@link IllegalArgumentException}（HTTP 400）。</p>
 */
public final class ImageCodec {

    private ImageCodec() {
    }

    static {
        // 主动扫描 ImageIO SPI，确保 WebP（TwelveMonkeys，见 pom）等第三方 reader 一定注册。
        ImageIO.scanForPlugins();
        // 关闭磁盘缓存：上传在内存中完成，避免落临时文件。
        ImageIO.setUseCache(false);
    }

    /** 支持的图片种类（由魔数嗅探得出）。 */
    public enum Kind {
        PNG("png", "image/png"),
        JPEG("jpg", "image/jpeg"),
        GIF("gif", "image/gif"),
        WEBP("webp", "image/webp");

        private final String ext;
        private final String mime;

        Kind(String ext, String mime) {
            this.ext = ext;
            this.mime = mime;
        }

        /** 规范扩展名（jpeg → jpg）。 */
        public String ext() {
            return ext;
        }

        /** MIME。 */
        public String mime() {
            return mime;
        }

        /** 供 ImageIO writer 使用的格式名（net 层实际写入用，可能与 ext 不同）。 */
        String writeFormat() {
            return switch (this) {
                case PNG -> "png";
                case JPEG -> "jpg";
                case GIF -> "gif";
                case WEBP -> "webp";
            };
        }
    }

    /** 重编码产物。 */
    public record Decoded(byte[] bytes, String ext, String mime, int width, int height) {
    }

    /** PNG 魔数。 */
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    /**
     * 魔数嗅探：仅依据文件头几字节判定真实图片类型。
     *
     * <ul>
     *   <li>PNG：{@code 89 50 4E 47 0D 0A 1A 0A}</li>
     *   <li>JPEG：{@code FF D8 FF}</li>
     *   <li>GIF：{@code GIF87a} / {@code GIF89a}</li>
     *   <li>WEBP：{@code RIFF....WEBP}（offset 0 = RIFF，offset 8 = WEBP）</li>
     * </ul>
     *
     * <p>SVG / HTML / JS / PHP / 压缩包 / 任意非图片 → 返回 {@code null}（由调用方拒绝）。</p>
     *
     * @param raw 原始字节（可为 null）
     * @return 命中类型；未命中返回 null
     */
    public static Kind sniff(byte[] raw) {
        if (raw == null || raw.length < 4) {
            return null;
        }
        if (startsWith(raw, PNG_MAGIC)) {
            return Kind.PNG;
        }
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xD8 && (raw[2] & 0xFF) == 0xFF) {
            return Kind.JPEG;
        }
        if (raw.length >= 6
                && raw[0] == 'G' && raw[1] == 'I' && raw[2] == 'F'
                && raw[3] == '8' && (raw[4] == '7' || raw[4] == '9') && raw[5] == 'a') {
            return Kind.GIF;
        }
        if (raw.length >= 12
                && raw[0] == 'R' && raw[1] == 'I' && raw[2] == 'F' && raw[3] == 'F'
                && raw[8] == 'W' && raw[9] == 'E' && raw[10] == 'B' && raw[11] == 'P') {
            return Kind.WEBP;
        }
        return null;
    }

    /**
     * 重编码为全新图片字节流。
     *
     * <p>步骤：先用 reader 读头部宽高（防解码炸弹）→ {@code reader.read(0)} 取像素 →
     * 按目标格式 {@code ImageIO.write} 重写。</p>
     *
     * <p>目标格式选择：源为 WebP 时，Java 侧无 WebP 写入器（TwelveMonkeys 为只读），
     * 统一转 PNG 落盘（{@code ext} 纠正为 {@code png}）；其余保持原格式，
     * 若写入器缺失或写入失败则回退 PNG（PNG 一定能写）。</p>
     *
     * @param raw       原始字节（非空）
     * @param kind      嗅探出的类型
     * @param maxPixels 最大像素数（宽×高），≤0 表示不限制
     * @return 重编码产物（含真实宽高）
     * @throws IllegalArgumentException 非图片 / 损坏 / 超像素
     */
    public static Decoded reencode(byte[] raw, Kind kind, long maxPixels) {
        if (raw == null || raw.length == 0 || kind == null) {
            throw new IllegalArgumentException("不是有效的图片文件");
        }
        BufferedImage image;
        int width;
        int height;
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            if (iis == null) {
                throw new IllegalArgumentException("不是有效的图片文件");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("不是有效的图片文件");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                // 先读头部宽高（不解码像素）→ 解码炸弹防护
                width = reader.getWidth(0);
                height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new IllegalArgumentException("不是有效的图片文件");
                }
                if (maxPixels > 0 && (long) width * (long) height > maxPixels) {
                    throw new IllegalArgumentException(
                            "图片像素过大（" + width + "×" + height + "），超出上限 " + maxPixels);
                }
                image = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // 损坏 / 无法解析 / 不支持 → 一律 400
            throw new IllegalArgumentException("不是有效的图片文件");
        }
        if (image == null) {
            throw new IllegalArgumentException("不是有效的图片文件");
        }

        // 目标格式：WebP 无写入器 → PNG；其余保持源格式
        String target = (kind == Kind.WEBP) ? "png" : kind.writeFormat();
        byte[] out = write(image, target);
        if (out == null) {
            // 写入器缺失/写入失败 → 回退 PNG（一定能写）
            target = "png";
            out = write(image, "png");
        }
        if (out == null) {
            throw new IllegalArgumentException("图片处理失败，请换一张图片");
        }
        String ext;
        String mime;
        if ("jpg".equals(target) || "jpeg".equals(target)) {
            ext = "jpg";
            mime = "image/jpeg";
        } else if ("gif".equals(target)) {
            ext = "gif";
            mime = "image/gif";
        } else {
            ext = "png";
            mime = "image/png";
        }
        return new Decoded(out, ext, mime, width, height);
    }

    /**
     * 以指定格式编码图片；无可写 writer 或编码失败返回 null（由调用方回退）。
     */
    private static byte[] write(BufferedImage image, String format) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(format);
        if (!writers.hasNext()) {
            return null;
        }
        ImageWriter writer = writers.next();
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream();
             ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
            if (ios == null) {
                return null;
            }
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()
                    && param.getCompressionMode() == ImageWriteParam.MODE_EXPLICIT) {
                // JPEG 用较高质量，避免重编码后明显失真
                if ("jpg".equalsIgnoreCase(format) || "jpeg".equalsIgnoreCase(format)) {
                    try {
                        param.setCompressionQuality(0.92f);
                    } catch (RuntimeException ignore) {
                        // 某些 writer 不支持，忽略
                    }
                }
            }
            writer.write(null, new IIOImage(image, null, null), param);
            ios.flush();
            return bos.toByteArray();
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            writer.dispose();
        }
    }

    /** 判断 {@code raw} 是否以 {@code prefix} 开头。 */
    private static boolean startsWith(byte[] raw, byte[] prefix) {
        if (raw.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (raw[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** 便捷：该格式是否有可用的编码器（供单测/诊断）。 */
    static boolean canWrite(String format) {
        return ImageIO.getImageWritersByFormatName(format).hasNext();
    }

    /** 便捷：给定像素类型 + 格式能否编码（供诊断）。 */
    static boolean canEncode(ImageTypeSpecifier spec, String format) {
        Iterator<ImageWriter> it = ImageIO.getImageWriters(spec, format);
        return it.hasNext();
    }
}
