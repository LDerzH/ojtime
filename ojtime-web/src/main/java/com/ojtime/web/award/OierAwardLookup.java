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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

@Component
public class OierAwardLookup {
    private record School(int id, String name) {}

    private static final List<School> SCHOOLS = List.of(
            new School(5904, "河间市英华学校"),
            new School(6784, "河间市英华高级中学"),
            new School(6785, "河间英华学校"),
            new School(12345, "河间市志峥高级中学"));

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

    public record Candidate(long uid, String province, String enrollmentYear, List<String> schools) {}
    public record Award(long id, String contestName, String competition, int year,
                        BigDecimal score, String prize, String school, int schoolId) {}

    public List<Candidate> candidates(String name) {
        var result = new LinkedHashMap<Long, Candidate>();
        for (School school : SCHOOLS) {
            for (JsonNode person : searchSchool(name, school)) {
                long uid = person.path("uid").asLong();
                if (!name.equals(person.path("name").asText()) || uid <= 0) continue;
                var candidate = result.computeIfAbsent(uid, key -> new Candidate(key,
                        person.path("province").asText(""), person.path("enroll_middle").asText(""), new ArrayList<>()));
                if (!candidate.schools().contains(school.name())) candidate.schools().add(school.name());
            }
        }
        return List.copyOf(result.values());
    }

    public List<Award> awards(String name, long uid) {
        if (uid <= 0) throw new IllegalArgumentException("无效的选手编号");
        var candidate = candidates(name).stream().filter(value -> value.uid() == uid).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("该选手不在当前实名对应的学校范围内"));
        var result = new LinkedHashMap<Long, Award>();
        for (School school : SCHOOLS) {
            if (!candidate.schools().contains(school.name())) continue;
            JsonNode person = get("/oiers/{value}?schoolId=" + school.id(), uid);
            if (!name.equals(person.path("name").asText())) {
                throw new IllegalArgumentException("选手姓名与当前实名认证不一致");
            }
            for (JsonNode item : person.path("records")) {
                if (item.path("schoolId").asInt(-1) != school.id()) continue;
                String prize = item.path("level").asText("").strip();
                if (!prize.matches(".*(等奖|奖牌|金牌|银牌|铜牌|优秀奖|优胜奖|特别奖).*")) continue;
                String contest = item.path("contestName").asText();
                JsonNode score = item.path("score");
                long id = item.path("id").asLong();
                if (id <= 0) continue;
                result.putIfAbsent(id, new Award(id, contest, competition(contest), item.path("year").asInt(),
                        score.isNumber() ? score.decimalValue() : null, prize, school.name(), school.id()));
            }
        }
        return result.values().stream().sorted(Comparator.comparingInt(Award::year).reversed()
                .thenComparing(Comparator.comparingLong(Award::id).reversed())).toList();
    }

    private JsonNode searchSchool(String name, School school) {
        return get("/oiers?name={value}&pageSize=50&schoolId=" + school.id(), name).path("items");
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
