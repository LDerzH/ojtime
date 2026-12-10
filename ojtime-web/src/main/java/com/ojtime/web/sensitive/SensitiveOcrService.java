package com.ojtime.web.sensitive;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.sensitive.dto.OcrTestResultVO;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 图片审核异步服务（阶段「敏感词 · 图片审核」）。
 *
 * <p><b>核心口径：先放行后审核、上传同步链路绝不等待 OCR。</b>
 * 上传接口落盘后调用 {@link #submitImage} 仅把任务丢进后台线程池（毫秒级返回），
 * 由 worker 线程调用 {@link SensitiveOcrClient} → 识别文字 → 交给
 * {@link SensitiveWordService#scanImageText} 过敏感词（含变体）→ 命中记日志 / 按档位处罚。
 * 图片先正常显示，命中才处理（不自动撤图，删图留人工）。</p>
 *
 * <p>队列满 / 线程池拒绝 / 任何异常：一律 <b>丢弃该次审核并放行</b>（fail-open），
 * 绝不阻塞或影响上传结果。</p>
 *
 * <p>去重：同一张图（按 hash）成功完成一次识别后，重复上传不再重复调用（省成本）；
 * 失败（超时等）的图不缓存，允许后续重试。</p>
 */
@Service
public class SensitiveOcrService {

    private static final Logger log = LoggerFactory.getLogger(SensitiveOcrService.class);

    /** 已识别 hash 的负缓存上限（省重复调用）。 */
    private static final int SCANNED_CACHE_MAX = 20_000;

    /** 「测试连接」用 64x64 纯白 PNG（≥ 模型最小边长 14px）。 */
    private static final byte[] TINY_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAAS0lEQVR42u3PMQ0AAAwDoPo33UrYvQQckD4XAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAYHLAMpT0sIcNbcEAAAAAElFTkSuQmCC");

    private final SensitiveOcrClient client;
    private final SensitiveWordService wordService;
    private final SensitiveSettings settings;
    private final ExecutorService executor;

    /** 已完成识别的图片 hash（成功 / 无文字 才记；失败不记，便于重试）。 */
    private final ScannedCache scanned = new ScannedCache(SCANNED_CACHE_MAX);

    @Autowired
    public SensitiveOcrService(SensitiveOcrClient client,
                               SensitiveWordService wordService,
                               SensitiveSettings settings) {
        this(client, wordService, settings, defaultExecutor());
    }

    /** 测试用：注入自定义 Executor（可为同步 Executor，或仅记录投递的 fake）。 */
    SensitiveOcrService(SensitiveOcrClient client,
                        SensitiveWordService wordService,
                        SensitiveSettings settings,
                        ExecutorService executor) {
        this.client = client;
        this.wordService = wordService;
        this.settings = settings;
        this.executor = executor;
    }

    // ------------------------------------------------------------------
    // 投递（上传同步链路调用；必须毫秒级返回）
    // ------------------------------------------------------------------

    /**
     * 异步投递图片审核任务。<b>立即返回</b>，不做任何网络 / 重活。
     *
     * @param uid   上传者 users.id（用于命中日志与处罚；可空）
     * @param scope 上传场景（file / common / banner…；用于命中日志，可空）
     * @param hash  图片内容 hash（去重用；可空）
     * @param bytes 图片字节（可空 → 跳过）
     * @param mime  图片 MIME（非 image/* → 跳过）
     */
    public void submitImage(Long uid, String scope, String hash, byte[] bytes, String mime) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        if (!isImage(mime)) {
            return;
        }
        if (bytes.length > SensitiveOcrClient.MAX_IMAGE_BYTES) {
            log.debug("OCR 跳过：图片过大 size={}B", bytes.length);
            return;
        }
        if (hash != null && scanned.contains(hash)) {
            log.debug("OCR 跳过：该图已识别过 hash={}", hash);
            return;
        }
        try {
            executor.execute(() -> run(uid, scope, hash, bytes, mime));
        } catch (RejectedExecutionException e) {
            log.warn("OCR 队列已满，跳过本次图片审核（放行）");
        } catch (Exception e) {
            log.warn("OCR 投递失败（放行）: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------
    // worker
    // ------------------------------------------------------------------

    private void run(Long uid, String scope, String hash, byte[] bytes, String mime) {
        try {
            SensitiveSettings.OcrCfg cfg = settings.loadOcr();
            if (!cfg.enabled()) {
                return;
            }
            if (!cfg.usable()) {
                log.warn("OCR 未配置（缺 apiKey/baseUrl/model），跳过图片审核（放行）");
                return;
            }
            SensitiveOcrClient.Result r = client.recognize(cfg, bytes, mime);
            if (!r.ok()) {
                // 未取得识别文本（超时 / 模型未开通 / 鉴权失败…）→ 视为未命中，放行；不缓存以便重试
                log.warn("OCR 未取得文本（放行）: code={}", r.errorCode());
                return;
            }
            if (hash != null) {
                scanned.add(hash);
            }
            String text = r.text();
            if (text == null || text.isBlank()) {
                return;
            }
            String hitScope = (scope == null || scope.isBlank()) ? "image" : scope;
            java.util.List<SensitiveEnforcer.Hit> hits = wordService.scanImageText(uid, hitScope, text);
            if (!hits.isEmpty()) {
                log.info("图片敏感词命中: uid={} scope={} words={} ocrText={}",
                        uid, hitScope, hitWords(hits), abbreviate(text));
            }
        } catch (Exception e) {
            log.warn("OCR 图片审核异常（放行）: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------
    // 测试连接（管理端按钮）
    // ------------------------------------------------------------------

    /**
     * 用当前（或页面覆盖的）配置对一张小图试调，返回成功 / 失败与耗时。
     *
     * @param overrides 可选页面覆盖值（键同 {@code sensitive.ocr.*}）；apiKey 留空 = 用已保存的
     */
    public OcrTestResultVO testConnection(Map<String, String> overrides) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限测试图片审核连接");
        SensitiveSettings.OcrCfg base = settings.loadOcr();
        SensitiveSettings.OcrCfg cfg = merge(base, overrides);
        OcrTestResultVO vo = new OcrTestResultVO();
        vo.setModel(cfg.model());
        if (cfg.apiKey() == null || cfg.apiKey().isBlank()) {
            vo.setOk(false);
            vo.setElapsedMs(0);
            vo.setMessage("未配置 API Key，请先填写并保存");
            return vo;
        }
        long t0 = System.currentTimeMillis();
        SensitiveOcrClient.Result r = client.recognize(cfg, TINY_PNG, "image/png");
        long cost = System.currentTimeMillis() - t0;
        vo.setOk(r.ok());
        vo.setElapsedMs(cost);
        vo.setMessage(r.ok()
                ? "连接成功：模型 " + cfg.model() + " 返回 " + (r.text() == null ? 0 : r.text().length())
                    + " 字，耗时 " + cost + "ms"
                : "连接失败：" + r.errorCode() + "（耗时 " + cost + "ms，已按未命中处理，不阻塞上传）");
        return vo;
    }

    /** 用（可选）覆盖值合成测试配置；apiKey 留空 = 沿用已保存值。 */
    SensitiveSettings.OcrCfg merge(SensitiveSettings.OcrCfg base, Map<String, String> ov) {
        if (ov == null || ov.isEmpty()) {
            return base;
        }
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : ov.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !e.getValue().isBlank()) {
                m.put(e.getKey(), e.getValue().trim());
            }
        }
        String apiKey = m.getOrDefault(SensitiveSettings.KEY_OCR_API_KEY, "");
        return new SensitiveSettings.OcrCfg(
                parseBool(m.get(SensitiveSettings.KEY_OCR_ENABLED), base.enabled()),
                m.getOrDefault(SensitiveSettings.KEY_OCR_PROVIDER, base.provider()),
                m.getOrDefault(SensitiveSettings.KEY_OCR_BASE_URL, base.baseUrl()),
                m.getOrDefault(SensitiveSettings.KEY_OCR_MODEL, base.model()),
                apiKey.isBlank() ? base.apiKey() : apiKey,
                parseInt(m.get(SensitiveSettings.KEY_OCR_TIMEOUT), base.timeoutMs(), 500, 60000),
                m.getOrDefault(SensitiveSettings.KEY_OCR_PROMPT, base.prompt()));
    }

    @PreDestroy
    void shutdown() {
        try {
            executor.shutdownNow();
        } catch (Exception ignored) {
            // ignore
        }
    }

    // ------------------------------------------------------------------

    private static boolean isImage(String mime) {
        return mime != null && mime.trim().toLowerCase(java.util.Locale.ROOT).startsWith("image/");
    }

    private static boolean parseBool(String v, boolean def) {
        if (v == null || v.isBlank()) {
            return def;
        }
        String t = v.trim().toLowerCase(java.util.Locale.ROOT);
        if ("true".equals(t) || "1".equals(t) || "on".equals(t) || "yes".equals(t)) {
            return true;
        }
        if ("false".equals(t) || "0".equals(t) || "off".equals(t) || "no".equals(t)) {
            return false;
        }
        return def;
    }

    private static int parseInt(String v, int def, int min, int max) {
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            int x = Integer.parseInt(v.trim());
            return (x < min || x > max) ? def : x;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String hitWords(java.util.List<SensitiveEnforcer.Hit> hits) {
        StringBuilder sb = new StringBuilder();
        for (SensitiveEnforcer.Hit h : hits) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(h.word());
        }
        return sb.toString();
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= 200 ? t : t.substring(0, 200) + "…";
    }

    private static ExecutorService defaultExecutor() {
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "sensitive-ocr");
            t.setDaemon(true);
            return t;
        };
        ThreadPoolExecutor ex = new ThreadPoolExecutor(
                1, 2, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(500), tf, new ThreadPoolExecutor.AbortPolicy());
        ex.allowCoreThreadTimeOut(true);
        return ex;
    }

    /** 极简有界 LRU（synchronized；命中记录数量远小于上限，够用）。 */
    private static final class ScannedCache {
        private final int max;
        private final java.util.LinkedHashMap<String, Boolean> map =
                new java.util.LinkedHashMap<>(64, 0.75f, true);

        ScannedCache(int max) {
            this.max = max;
        }

        synchronized boolean contains(String hash) {
            return map.containsKey(hash);
        }

        synchronized void add(String hash) {
            map.put(hash, Boolean.TRUE);
            while (map.size() > max) {
                java.util.Iterator<String> it = map.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                } else {
                    break;
                }
            }
        }
    }
}
