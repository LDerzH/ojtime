package com.ojtime.web.award;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

@Component
public class OierAwardLookup {
    static final int SCHOOL_ID = 5904; // 河间市英华学校

    private record Cached(JsonNode body, long expiresAt) {}

    private final LinkedHashMap<String, Cached> cache = new LinkedHashMap<>(64, .75f, true);
    private final RestClient client;

    public OierAwardLookup() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().baseUrl("https://oier.zshfoj.com/api/v1")
                .requestFactory(factory).build();
    }

    public record Candidate(long uid, String province, String enrollmentYear) {}
    public record Award(long id, String contestName, String competition, int year,
                        BigDecimal score, String prize, String school) {}

    public List<Candidate> candidates(String name) {
        JsonNode response = get("/oiers?name={value}&pageSize=50&schoolId=" + SCHOOL_ID, name);
        List<Candidate> result = new ArrayList<>();
        for (JsonNode person : response.path("items")) {
            if (name.equals(person.path("name").asText()) && person.path("uid").asLong() > 0) {
                result.add(new Candidate(person.path("uid").asLong(), person.path("province").asText(""),
                        person.path("enroll_middle").asText("")));
            }
        }
        return result;
    }

    public List<Award> awards(String name, long uid) {
        if (uid <= 0) throw new IllegalArgumentException("无效的选手编号");
        JsonNode person = get("/oiers/{value}?schoolId=" + SCHOOL_ID, uid);
        if (!name.equals(person.path("name").asText())) {
            throw new IllegalArgumentException("选手姓名与当前实名认证不一致");
        }
        List<Award> result = new ArrayList<>();
        for (JsonNode item : person.path("records")) {
            if (item.path("schoolId").asInt(-1) != SCHOOL_ID) continue;
            String prize = item.path("level").asText("").strip();
            if (!prize.matches(".*(等奖|奖牌|金牌|银牌|铜牌|优秀奖|优胜奖|特别奖).*")) continue;
            String contest = item.path("contestName").asText();
            JsonNode score = item.path("score");
            long id = item.path("id").asLong();
            if (id <= 0) continue;
            result.add(new Award(id, contest, competition(contest), item.path("year").asInt(),
                    score.isNumber() ? score.decimalValue() : null, prize, item.path("schoolName").asText("")));
        }
        return result;
    }

    private static String competition(String name) {
        if (name.matches("CSP\\d{4}入门")) return "CSP-J";
        if (name.matches("CSP\\d{4}提高")) return "CSP-S";
        if (name.matches("NOIP\\d{4}(普及|提高|初赛|复赛|普及组|提高组)?")) return "NOIP";
        if (name.matches("NOI\\d{4}")) return "NOI";
        return null;
    }

    private JsonNode get(String path, Object value) {
        String key = path + "|" + value;
        synchronized (cache) {
            Cached entry = cache.get(key);
            if (entry != null && entry.expiresAt() > System.currentTimeMillis()) return entry.body();
        }
        JsonNode body;
        try {
            body = client.get().uri(path, value).retrieve().body(JsonNode.class);
            if (body == null || !body.isObject()) throw new RestClientException("Empty lookup response");
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "选手数据库暂时无法查询，请稍后重试");
        }
        synchronized (cache) {
            cache.put(key, new Cached(body, System.currentTimeMillis() + Duration.ofMinutes(10).toMillis()));
            if (cache.size() > 256) cache.pollFirstEntry();
        }
        return body;
    }
}
