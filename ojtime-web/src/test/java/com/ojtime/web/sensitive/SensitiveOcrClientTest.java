package com.ojtime.web.sensitive;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link SensitiveOcrClient} 单测：成功解析 / ModelNotOpen / 非 2xx / 超时 / 未配置 / URL 归一。
 * 全部用本地 {@link HttpServer}，不触真实 key，不联网。
 */
class SensitiveOcrClientTest {

    private final ObjectMapper om = new ObjectMapper();
    private final SensitiveOcrClient client = new SensitiveOcrClient(om);
    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private String startServer(int status, String jsonBody, long sleepMs) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v3/chat/completions", ex -> {
            if (sleepMs > 0) {
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException ignored) {
                }
            }
            byte[] b = jsonBody.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v3";
    }

    private static SensitiveSettings.OcrCfg cfg(String base) {
        return new SensitiveSettings.OcrCfg(true, "ark", base, "doubao-seed-2-0-lite-260428", "test-key", 2000,
                "识别图中所有文字，原样输出");
    }

    @Test
    void parsesRecognizedText() throws Exception {
        String base = startServer(200,
                "{\"choices\":[{\"message\":{\"content\":\"caonima 群号12345\"}}]}", 0);
        SensitiveOcrClient.Result r = client.recognize(cfg(base), new byte[]{1, 2, 3}, "image/png");
        assertThat(r.ok()).isTrue();
        assertThat(r.text()).contains("caonima").contains("12345");
    }

    @Test
    void modelNotOpenIsFailOpen() throws Exception {
        String base = startServer(400,
                "{\"error\":{\"code\":\"ModelNotOpen\",\"message\":\"model not open\"}}", 0);
        SensitiveOcrClient.Result r = client.recognize(cfg(base), new byte[]{1}, "image/png");
        assertThat(r.ok()).isFalse();
        assertThat(r.errorCode()).isEqualTo("ModelNotOpen");
        assertThat(r.text()).isEmpty();
    }

    @Test
    void authFailureIsFailOpen() throws Exception {
        String base = startServer(404,
                "{\"error\":{\"code\":\"InvalidEndpointOrModel.NotFound\"}}", 0);
        SensitiveOcrClient.Result r = client.recognize(cfg(base), new byte[]{1}, "image/png");
        assertThat(r.ok()).isFalse();
        assertThat(r.errorCode()).isEqualTo("InvalidEndpointOrModel.NotFound");
    }

    @Test
    void readTimeoutIsFailOpen() throws Exception {
        String base = startServer(200, "{\"choices\":[{\"message\":{\"content\":\"x\"}}]}", 1500);
        SensitiveSettings.OcrCfg c = new SensitiveSettings.OcrCfg(true, "ark", base, "m", "k", 300, "p");
        long t0 = System.currentTimeMillis();
        SensitiveOcrClient.Result r = client.recognize(c, new byte[]{1}, "image/png");
        long cost = System.currentTimeMillis() - t0;
        assertThat(r.ok()).isFalse();
        assertThat(cost).isLessThan(1400);
    }

    @Test
    void connectionRefusedIsFailOpen() {
        SensitiveOcrClient.Result r = client.recognize(cfg("http://127.0.0.1:1/api/v3"), new byte[]{1}, "image/png");
        assertThat(r.ok()).isFalse();
        assertThat(r.errorCode()).isEqualTo("TIMEOUT");
    }

    @Test
    void notConfiguredWhenApiKeyMissing() {
        SensitiveSettings.OcrCfg c = new SensitiveSettings.OcrCfg(true, "ark",
                "http://127.0.0.1:1/api/v3", "m", "", 2000, "p");
        SensitiveOcrClient.Result r = client.recognize(c, new byte[]{1}, "image/png");
        assertThat(r.ok()).isFalse();
        assertThat(r.errorCode()).isEqualTo("NOT_CONFIGURED");
    }

    @Test
    void parsesContentArrayForm() throws Exception {
        String base = startServer(200,
                "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"abc\"},{\"type\":\"text\",\"text\":\"def\"}]}}]}",
                0);
        SensitiveOcrClient.Result r = client.recognize(cfg(base), new byte[]{1}, "image/png");
        assertThat(r.ok()).isTrue();
        assertThat(r.text()).isEqualTo("abcdef");
    }

    @Test
    void urlAndMimeNormalization() {
        assertThat(SensitiveOcrClient.chatCompletionsUrl("https://x/y/"))
                .isEqualTo("https://x/y/chat/completions");
        assertThat(SensitiveOcrClient.chatCompletionsUrl("https://x/y/chat/completions"))
                .isEqualTo("https://x/y/chat/completions");
        assertThat(SensitiveOcrClient.normalizeMime(null)).isEqualTo("image/png");
        assertThat(SensitiveOcrClient.normalizeMime("IMAGE/JPEG")).isEqualTo("image/jpeg");
        assertThat(SensitiveOcrClient.normalizeMime("application/pdf")).isEqualTo("image/png");
    }
}
