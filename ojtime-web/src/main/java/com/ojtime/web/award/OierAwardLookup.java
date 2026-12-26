package com.ojtime.web.award;

import com.ojtime.web.campus.CampusOierSchoolsChangedEvent;
import com.ojtime.web.campus.CampusService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

@Component
public class OierAwardLookup {
    private static final Logger log = LoggerFactory.getLogger(OierAwardLookup.class);
    private static final String ARCHIVE = "https://codeload.github.com/OIerDb-ng/OIerDb/zip/refs/heads/master";
    private static final String RAW_ENTRY = "OIerDb-master/data/raw.txt";
    private static final String SOURCE = "https://github.com/OIerDb-ng/OIerDb/blob/master/data/raw.txt";
    private static final Pattern YEAR = Pattern.compile("[0-9]{4}");
    private static final Pattern PRIZE = Pattern.compile("等奖|奖牌|金牌|银牌|铜牌|优秀奖|优胜奖|特别奖");
    private static final long MAX_LINES = 1_000_000;

    private final RestClient client;
    private final ContestAwardNotifier notifier;
    private final JdbcTemplate jdbc;
    private final Object refreshLock = new Object();
    private volatile SyncStatus status = new SyncStatus(null, null);
    private boolean failureNotified;
    private volatile Map<String, List<Award>> snapshot;
    private volatile Map<String, Set<Long>> schoolToCampuses = Map.of();
    private String schoolsFingerprint;
    private String etag;
    private volatile long nextRefreshAt;

    public OierAwardLookup(ContestAwardNotifier notifier, JdbcTemplate jdbc) {
        this.notifier = notifier;
        this.jdbc = jdbc;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        client = RestClient.builder().requestFactory(factory).build();
    }

    public record SyncStatus(Instant lastSuccessAt, Instant failureSince) {}

    public SyncStatus syncStatus() {
        return status;
    }

    public record Award(long id, String contestName, String competition, int year, BigDecimal score,
                        String prize, String school, String grade, long sourceLine) {
        public String sourceUrl() {
            return SOURCE + "#L" + sourceLine;
        }
    }

    public List<Award> awards(String name) {
        return awards(name, null);
    }

    public List<Award> awards(String name, Long campusId) {
        var current = snapshot;
        if (current == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "获奖记录正在同步，请稍后重试");
        }
        var list = current.getOrDefault(name, List.of());
        if (campusId == null || list.isEmpty()) {
            return list;
        }
        var map = schoolToCampuses;
        return list.stream()
                .filter(award -> map.getOrDefault(award.school(), Set.of()).contains(campusId))
                .toList();
    }

    @EventListener
    public void onCampusSchoolsChanged(CampusOierSchoolsChangedEvent event) {
        triggerRefresh();
    }

    public void triggerRefresh() {
        etag = null;
        nextRefreshAt = 0L;
        CompletableFuture.runAsync(this::refresh);
    }

    private CampusSchools loadCampusSchools() {
        Map<String, Set<Long>> mapping = new HashMap<>();
        List<String> fpParts = new ArrayList<>();
        jdbc.query("SELECT id, COALESCE(oier_schools, '') AS oier_schools FROM campus WHERE enabled = true ORDER BY id",
                rs -> {
                    long campusId = rs.getLong("id");
                    List<String> schools = CampusService.parseOierSchools(rs.getString("oier_schools"));
                    fpParts.add(campusId + "=" + String.join("|", schools));
                    for (String s : schools) {
                        mapping.computeIfAbsent(s, ignored -> new LinkedHashSet<>()).add(campusId);
                    }
                });
        Map<String, Set<Long>> frozen = new HashMap<>();
        mapping.forEach((k, v) -> frozen.put(k, Set.copyOf(v)));
        return new CampusSchools(Map.copyOf(frozen), String.join(";;", fpParts));
    }

    private record CampusSchools(Map<String, Set<Long>> schoolToCampuses, String fingerprint) {}

    @Scheduled(initialDelayString = "PT2S", fixedDelayString = "PT1M")
    public void refresh() {
        synchronized (refreshLock) {
            if (System.currentTimeMillis() < nextRefreshAt) return;
            try {
                CampusSchools cs = loadCampusSchools();
                if (!Objects.equals(cs.fingerprint(), schoolsFingerprint)) {
                    etag = null;
                }
                if (cs.schoolToCampuses().isEmpty()) {
                    schoolToCampuses = Map.of();
                    schoolsFingerprint = cs.fingerprint();
                    snapshot = Map.of();
                    Instant now = Instant.now();
                    status = new SyncStatus(now, null);
                    failureNotified = false;
                    nextRefreshAt = now.plus(Duration.ofDays(1)).toEpochMilli();
                    log.info("未配置任何启用校区的 OIerDb 匹配校名，跳过同步");
                    return;
                }
                Set<String> targetSchools = cs.schoolToCampuses().keySet();
                String currentEtag = etag;
                client.get().uri(ARCHIVE).headers(headers -> {
                    if (currentEtag != null) headers.setIfNoneMatch(currentEtag);
                }).exchange((request, response) -> {
                    if (response.getStatusCode().value() == 304) return null;
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new IOException("OIerDb HTTP " + response.getStatusCode().value());
                    }
                    try (var zip = new ZipInputStream(response.getBody())) {
                        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                            if (!RAW_ENTRY.equals(entry.getName())) continue;
                            var reader = new BufferedReader(new InputStreamReader(zip, StandardCharsets.UTF_8));
                            var updated = readAwards(reader, targetSchools);
                            schoolToCampuses = cs.schoolToCampuses();
                            schoolsFingerprint = cs.fingerprint();
                            snapshot = updated;
                            etag = response.getHeaders().getETag();
                            log.info("已同步 OIerDb 原始数据，校名数={}，匹配选手数={}", targetSchools.size(), updated.size());
                            return null;
                        }
                        throw new IOException("OIerDb 压缩包中缺少原始记录文件");
                    }
                });
                Instant now = Instant.now();
                status = new SyncStatus(now, null);
                failureNotified = false;
                nextRefreshAt = now.plus(Duration.ofDays(1)).toEpochMilli();
            } catch (RuntimeException e) {
                log.warn("OIerDb 原始数据同步失败，将保留上次成功结果", e);
                Instant now = Instant.now();
                Instant since = status.failureSince() == null ? now : status.failureSince();
                status = new SyncStatus(status.lastSuccessAt(), since);
                if (!failureNotified && !now.isBefore(since.plus(Duration.ofMinutes(30)))) {
                    failureNotified = notifier.notifySyncFailure();
                }
            }
        }
    }

    static Map<String, List<Award>> readAwards(BufferedReader reader, Set<String> targetSchools) throws IOException {
        var people = new HashMap<String, Map<Long, Award>>();
        long lineNumber = 0;
        for (String line; (line = reader.readLine()) != null; ) {
            if (++lineNumber > MAX_LINES) throw new IOException("OIerDb 原始数据超出预期行数");
            String[] fields = line.split(",", -1);
            if (fields.length != 9 || !targetSchools.contains(fields[4].strip())) continue;
            String contest = fields[0].strip();
            String prize = fields[1].strip();
            String name = fields[2].strip();
            String school = fields[4].strip();
            var year = YEAR.matcher(contest);
            if (name.isEmpty() || !year.find() || !PRIZE.matcher(prize).find()) continue;
            BigDecimal score = parseScore(fields[5]);
            String key = String.join("\u001f", name, contest, prize, school,
                    score == null ? "" : score.toPlainString());
            // Trim to 52 bits so a record ID round-trips through JavaScript without losing precision.
            long id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getLeastSignificantBits() & ((1L << 52) - 1);
            var award = new Award(id, contest, competition(contest), Integer.parseInt(year.group()),
                    score, prize, school, fields[3].strip(), lineNumber);
            people.computeIfAbsent(name, ignored -> new LinkedHashMap<>()).putIfAbsent(id, award);
        }
        var result = new HashMap<String, List<Award>>();
        people.forEach((name, awards) -> result.put(name, awards.values().stream()
                .sorted(Comparator.comparingInt(Award::year).reversed().thenComparing(Comparator.comparingLong(Award::sourceLine).reversed()))
                .toList()));
        return Map.copyOf(result);
    }

    private static BigDecimal parseScore(String raw) {
        try {
            return new BigDecimal(raw.strip()).stripTrailingZeros();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String competition(String name) {
        if (name.matches("CSP\\d{4}入门")) return "CSP-J";
        if (name.matches("CSP\\d{4}提高")) return "CSP-S";
        if (name.matches("NOIP\\d{4}(普及|提高|初赛|复赛|普及组|提高组)?")) return "NOIP";
        if (name.matches("NOI\\d{4}")) return "NOI";
        return null;
    }
}
