package com.labslot.analytics;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import com.labslot.analytics.AnalyticsDtos.DailyPoint;
import com.labslot.analytics.AnalyticsDtos.HitRequest;
import com.labslot.analytics.AnalyticsDtos.PathStat;
import com.labslot.analytics.AnalyticsDtos.ReferrerStat;
import com.labslot.analytics.AnalyticsDtos.ReviewItem;
import com.labslot.analytics.AnalyticsDtos.ReviewsResponse;
import com.labslot.analytics.AnalyticsDtos.SessionEventRequest;
import com.labslot.analytics.AnalyticsDtos.SummaryResponse;
import com.labslot.analytics.AnalyticsDtos.Totals;
import com.labslot.feedback.Feedback;
import com.labslot.feedback.FeedbackRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyticsService {

    private static final int MAX_PATH_LEN = 120;
    private static final int MAX_REF_HOST_LEN = 120;
    private static final int MAX_TOP_ROWS = 20;
    private static final int MAX_SESSION_SECONDS = 4 * 60 * 60; // 4h cap to prevent bad client clocks
    private static final long DEDUPE_WINDOW_MS = 2_000L; // 2s rapid reload / StrictMode double-mount dedupe
    private static final Set<String> EXCLUDED_PATHS = Set.of(
            "/sitemap.xml",
            "/robots.txt",
            "/favicon.ico",
            "/favicon.svg",
            "/manifest.json"
    );
    private static final Pattern BOT_PATTERN = Pattern.compile(
            "bot|crawler|spider|slurp|pingdom|uptimerobot|headless|headlesschrome|lighthouse|pagespeed|curl|wget|python-requests|go-http-client|facebookexternalhit|twitterbot|redditbot|discordbot|slackbot|whatsapp|telegrambot|linkedinbot|preview",
            Pattern.CASE_INSENSITIVE
    );

    private final PageviewEventRepository eventRepository;
    private final DailyPageStatsJdbcRepository dailyStatsRepository;
    private final AnalyticsSessionRepository sessionRepository;
    private final FeedbackRepository feedbackRepository;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    private final String adminKey;
    private final String hashSalt;
    private final ConcurrentHashMap<String, Long> recentHits = new ConcurrentHashMap<>();

    // Backward-compatible constructor for existing unit tests
    public AnalyticsService(
            PageviewEventRepository eventRepository,
            DailyPageStatsJdbcRepository dailyStatsRepository,
            String adminKey,
            String configuredSalt
    ) {
        this(eventRepository, dailyStatsRepository, null, null, null, adminKey, configuredSalt);
    }

    @Autowired
    public AnalyticsService(
            PageviewEventRepository eventRepository,
            DailyPageStatsJdbcRepository dailyStatsRepository,
            AnalyticsSessionRepository sessionRepository,
            FeedbackRepository feedbackRepository,
            org.springframework.jdbc.core.JdbcTemplate jdbcTemplate,
            @Value("${ADMIN_ANALYTICS_KEY:${app.admin.analytics-key:}}") String adminKey,
            @Value("${app.analytics.salt:}") String configuredSalt
    ) {
        this.eventRepository = eventRepository;
        this.dailyStatsRepository = dailyStatsRepository;
        this.sessionRepository = sessionRepository;
        this.feedbackRepository = feedbackRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.adminKey = adminKey == null ? "" : adminKey.trim();
        if (configuredSalt != null && !configuredSalt.isBlank()) {
            this.hashSalt = configuredSalt.trim();
        } else {
            byte[] random = new byte[16];
            new SecureRandom().nextBytes(random);
            this.hashSalt = HexFormat.of().formatHex(random);
        }
    }

    public boolean isBot(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return true;
        }
        return BOT_PATTERN.matcher(userAgent).find();
    }

    public boolean isExcludedPath(String path) {
        if (path == null) return true;
        return path.startsWith("/wp-ops-stats") || EXCLUDED_PATHS.contains(path.toLowerCase(Locale.ROOT));
    }

    public boolean isAdminConfigured() {
        return !adminKey.isEmpty();
    }

    public boolean isAdminKeyValid(String provided) {
        if (adminKey.isEmpty() || provided == null || provided.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                adminKey.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Transactional
    public boolean recordHit(HitRequest request, String clientIp, String userAgent) {
        if (isBot(userAgent)) {
            incrementBotHit();
            return false;
        }
        String path = normalizePath(request != null ? request.path() : "/");
        if (isExcludedPath(path)) {
            return false;
        }
        if (path.startsWith("/d/")) {
            path = "/d/[redacted]";
        }

        String referrerHost = extractReferrerHost(request != null ? request.referrer() : null);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        String identity = (request != null && request.vid() != null && !request.vid().isBlank())
                ? request.vid().trim()
                : (clientIp == null ? "anon" : clientIp);
        String stableHash = hashStableVisitor(identity);
        String visitorHash = hashDailyVisitor(today, identity);
        String sessionId = sanitizeSessionId(request != null ? request.sessionId() : null);

        // Deduplicate rapid StrictMode double-mounts / same-route reloads within 2 seconds.
        long nowMs = System.currentTimeMillis();
        String dedupeKey = stableHash + "|" + path;
        Long prev = recentHits.put(dedupeKey, nowMs);
        if (prev != null && (nowMs - prev) < DEDUPE_WINDOW_MS) {
            return false;
        }
        if (recentHits.size() > 5_000) {
            long cutoff = nowMs - 60_000L;
            recentHits.entrySet().removeIf(e -> e.getValue() < cutoff);
        }

        boolean isNewUnique = !eventRepository.existsByDayAndVisitorHash(today, visitorHash);
        eventRepository.save(new PageviewEvent(
                today, path, referrerHost, visitorHash, stableHash, sessionId, Instant.now()
        ));
        dailyStatsRepository.upsertHit(today, path, isNewUnique);
        return true;
    }

    @Transactional
    public boolean recordSessionEvent(SessionEventRequest request, String clientIp, String userAgent) {
        if (sessionRepository == null || isBot(userAgent) || request == null) {
            return false;
        }
        String sessionId = sanitizeSessionId(request.sessionId());
        if (sessionId == null) {
            return false;
        }
        String path = normalizePath(request.path());
        if (isExcludedPath(path)) {
            return false;
        }
        if (path.startsWith("/d/")) {
            path = "/d/[redacted]";
        }

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Instant now = Instant.now();
        String identity = (request.vid() != null && !request.vid().isBlank())
                ? request.vid().trim()
                : (clientIp == null ? "anon" : clientIp);
        String stableHash = hashStableVisitor(identity);

        int rawDuration = request.durationSeconds() == null ? 0 : request.durationSeconds();
        int clampedDuration = Math.max(0, Math.min(MAX_SESSION_SECONDS, rawDuration));

        Optional<AnalyticsSession> existing = sessionRepository.findById(sessionId);
        if (existing.isPresent()) {
            AnalyticsSession session = existing.get();
            session.updateEngagement(clampedDuration, now);
            sessionRepository.save(session);
        } else {
            sessionRepository.save(new AnalyticsSession(
                    sessionId, today, stableHash, path, clampedDuration, now, now
            ));
        }
        return true;
    }

    @Transactional(readOnly = true)
    public SummaryResponse getSummary(int requestedDays) {
        int days = Math.max(1, Math.min(90, requestedDays));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate since = today.minusDays(days - 1L);

        Map<LocalDate, long[]> seriesMap = new LinkedHashMap<>();
        for (int i = 0; i < days; i++) {
            seriesMap.put(since.plusDays(i), new long[]{0L, 0L});
        }

        long totalPageviews = 0;
        for (Object[] row : eventRepository.aggregateDailySince(since)) {
            LocalDate day = (LocalDate) row[0];
            long pv = ((Number) row[1]).longValue();
            long uv = ((Number) row[2]).longValue();
            totalPageviews += pv;
            seriesMap.put(day, new long[]{pv, uv});
        }

        // Compute returning visitors (2+ distinct days OR 2+ distinct sessions) for forward-going rows.
        Set<String> returningHashes = new HashSet<>();
        List<String> byDays = eventRepository.findReturningVisitorHashesByDays();
        if (byDays != null) returningHashes.addAll(byDays);
        if (sessionRepository != null) {
            List<String> bySessions = sessionRepository.findReturningVisitorHashesBySessions();
            if (bySessions != null) returningHashes.addAll(bySessions);
        }

        Map<LocalDate, Long> returningByDay = new HashMap<>();
        Set<String> rangeReturningSeen = new HashSet<>();
        List<Object[]> dailyStable = eventRepository.findDailyStableVisitorsSince(since);
        if (dailyStable != null) {
            for (Object[] row : dailyStable) {
                LocalDate day = (LocalDate) row[0];
                String stableHash = (String) row[1];
                if (stableHash != null && returningHashes.contains(stableHash)) {
                    returningByDay.merge(day, 1L, Long::sum);
                    rangeReturningSeen.add(stableHash);
                }
            }
        }

        Map<LocalDate, Double> avgDurationByDay = new HashMap<>();
        Double rangeAvgDuration = null;
        if (sessionRepository != null) {
            for (Object[] row : sessionRepository.aggregateAvgDurationByDaySince(since)) {
                LocalDate day = (LocalDate) row[0];
                if (row[1] != null) {
                    avgDurationByDay.put(day, ((Number) row[1]).doubleValue());
                }
            }
            rangeAvgDuration = sessionRepository.averageDurationSince(since);
        }

        List<DailyPoint> dailySeries = new ArrayList<>();
        for (var entry : seriesMap.entrySet()) {
            LocalDate d = entry.getKey();
            long[] pvUv = entry.getValue();
            dailySeries.add(new DailyPoint(
                    d.toString(),
                    pvUv[0],
                    pvUv[1],
                    returningByDay.getOrDefault(d, 0L),
                    avgDurationByDay.getOrDefault(d, null)
            ));
        }

        long[] todayCounts = seriesMap.getOrDefault(today, new long[]{0L, 0L});
        long rangeUnique = eventRepository.countDistinctVisitorsSince(since);

        List<PathStat> topPaths = eventRepository.aggregateTopPathsSince(since).stream()
                .limit(MAX_TOP_ROWS)
                .map(row -> new PathStat(
                        String.valueOf(row[0]),
                        ((Number) row[1]).longValue(),
                        ((Number) row[2]).longValue()
                ))
                .toList();

        List<ReferrerStat> topReferrers = eventRepository.aggregateTopReferrersSince(since).stream()
                .limit(MAX_TOP_ROWS)
                .map(row -> new ReferrerStat(
                        String.valueOf(row[0]),
                        ((Number) row[1]).longValue()
                ))
                .toList();

        long botToday = queryBotHits(today, today);
        long botRange = queryBotHits(since, today);

        return new SummaryResponse(
                days,
                new Totals(
                        todayCounts[0],
                        todayCounts[1],
                        returningByDay.getOrDefault(today, 0L),
                        avgDurationByDay.getOrDefault(today, null)
                ),
                new Totals(
                        totalPageviews,
                        rangeUnique,
                        rangeReturningSeen.size(),
                        rangeAvgDuration
                ),
                dailySeries,
                topPaths,
                topReferrers,
                botToday,
                botRange
        );
    }

    private void incrementBotHit() {
        if (jdbcTemplate == null) return;
        try {
            jdbcTemplate.update(
                    "INSERT INTO daily_bot_hits (day, hits) VALUES (?, 1) "
                            + "ON CONFLICT (day) DO UPDATE SET hits = daily_bot_hits.hits + 1",
                    LocalDate.now(ZoneOffset.UTC)
            );
        } catch (Exception ignored) {
            // Never fail analytics writes if bot counter fails
        }
    }

    private long queryBotHits(LocalDate from, LocalDate to) {
        if (jdbcTemplate == null) return 0L;
        try {
            Long total = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(hits), 0) FROM daily_bot_hits WHERE day >= ? AND day <= ?",
                    Long.class,
                    from,
                    to
            );
            return total == null ? 0L : total;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    @Transactional(readOnly = true)
    public ReviewsResponse getReviews(String filter) {
        if (feedbackRepository == null) {
            return new ReviewsResponse(0L, null, List.of());
        }
        String normFilter = filter == null ? "all" : filter.trim().toLowerCase(Locale.ROOT);
        List<Feedback> allActive = feedbackRepository.findTop200ByArchivedFalseOrderByCreatedAtDesc();

        long ratedCount = 0;
        long ratingSum = 0;
        for (Feedback f : allActive) {
            if (f.getRating() != null) {
                ratedCount++;
                ratingSum += f.getRating();
            }
        }
        Double avg = ratedCount > 0 ? Math.round(((double) ratingSum / ratedCount) * 10.0) / 10.0 : null;

        List<ReviewItem> items = allActive.stream()
                .filter(f -> switch (normFilter) {
                    case "5", "five" -> f.getRating() != null && f.getRating() == 5;
                    case "low", "attention" -> f.getRating() != null && f.getRating() <= 3;
                    default -> true;
                })
                .map(f -> new ReviewItem(f.getId(), f.getRating(), f.getMessage(), f.getPageUrl(), f.getCreatedAt()))
                .toList();

        return new ReviewsResponse(allActive.size(), avg, items);
    }

    @Transactional
    public boolean archiveReview(Long id) {
        if (feedbackRepository == null || id == null) {
            return false;
        }
        Optional<Feedback> found = feedbackRepository.findById(id);
        if (found.isEmpty()) {
            return false;
        }
        Feedback fb = found.get();
        fb.archive();
        feedbackRepository.save(fb);
        return true;
    }

    String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "/";
        }
        String p = rawPath.trim();
        int qIdx = p.indexOf('?');
        if (qIdx >= 0) p = p.substring(0, qIdx);
        int hIdx = p.indexOf('#');
        if (hIdx >= 0) p = p.substring(0, hIdx);
        if (!p.startsWith("/")) p = "/" + p;
        if (p.length() > MAX_PATH_LEN) p = p.substring(0, MAX_PATH_LEN);
        return p;
    }

    String sanitizeSessionId(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim();
        if (!clean.matches("[A-Za-z0-9_-]{8,64}")) return null;
        return clean;
    }

    String extractReferrerHost(String referrer) {
        if (referrer == null || referrer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referrer.trim());
            String host = uri.getHost();
            if (host == null || host.isBlank()) return null;
            String lower = host.toLowerCase(Locale.ROOT);
            if (lower.startsWith("www.")) lower = lower.substring(4);
            if (lower.equals("workpilotwp.in") || lower.equals("localhost") || lower.equals("127.0.0.1")) {
                return null;
            }
            return lower.length() > MAX_REF_HOST_LEN ? lower.substring(0, MAX_REF_HOST_LEN) : lower;
        } catch (Exception ex) {
            return null;
        }
    }

    String hashDailyVisitor(LocalDate day, String identity) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String material = day.toString() + "|" + identity + "|" + hashSalt;
            return HexFormat.of().formatHex(md.digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    String hashStableVisitor(String identity) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String material = "stable|" + identity + "|" + hashSalt;
            return HexFormat.of().formatHex(md.digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
