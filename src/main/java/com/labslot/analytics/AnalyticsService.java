package com.labslot.analytics;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.labslot.analytics.AnalyticsDtos.DailyPoint;
import com.labslot.analytics.AnalyticsDtos.HitRequest;
import com.labslot.analytics.AnalyticsDtos.PathStat;
import com.labslot.analytics.AnalyticsDtos.ReferrerStat;
import com.labslot.analytics.AnalyticsDtos.SummaryResponse;
import com.labslot.analytics.AnalyticsDtos.Totals;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyticsService {

    private static final int MAX_PATH_LEN = 120;
    private static final int MAX_REF_HOST_LEN = 120;
    private static final int MAX_TOP_ROWS = 20;
    private static final Pattern BOT_PATTERN = Pattern.compile(
            "bot|crawler|spider|slurp|pingdom|uptimerobot|headless|lighthouse|curl|wget|python-requests|go-http-client|facebookexternalhit|twitterbot|whatsapp|linkedinbot|preview",
            Pattern.CASE_INSENSITIVE
    );

    private final PageviewEventRepository eventRepository;
    private final DailyPageStatsJdbcRepository dailyStatsRepository;
    private final String adminKey;
    private final String hashSalt;

    public AnalyticsService(
            PageviewEventRepository eventRepository,
            DailyPageStatsJdbcRepository dailyStatsRepository,
            @Value("${ADMIN_ANALYTICS_KEY:${app.admin.analytics-key:}}") String adminKey,
            @Value("${app.analytics.salt:}") String configuredSalt
    ) {
        this.eventRepository = eventRepository;
        this.dailyStatsRepository = dailyStatsRepository;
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
            return false;
        }
        String path = normalizePath(request != null ? request.path() : "/");
        if (path.startsWith("/wp-ops-stats")) {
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
        String visitorHash = hashDailyVisitor(today, identity);

        boolean isNewUnique = !eventRepository.existsByDayAndVisitorHash(today, visitorHash);
        eventRepository.save(new PageviewEvent(today, path, referrerHost, visitorHash, Instant.now()));
        dailyStatsRepository.upsertHit(today, path, isNewUnique);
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

        List<DailyPoint> dailySeries = new ArrayList<>();
        for (var entry : seriesMap.entrySet()) {
            dailySeries.add(new DailyPoint(entry.getKey().toString(), entry.getValue()[0], entry.getValue()[1]));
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

        return new SummaryResponse(
                days,
                new Totals(todayCounts[0], todayCounts[1]),
                new Totals(totalPageviews, rangeUnique),
                dailySeries,
                topPaths,
                topReferrers
        );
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
}
