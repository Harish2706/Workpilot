package com.labslot.workflow;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.storage.StorageService;
import com.labslot.tool.ToolInput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Content-addressed memoization cache for deterministic workflow steps.
 * Key = SHA-256(toolId | toolVersion | sortedParamJson | inputSha256Tuple).
 */
@Service
public class StepMemoService {

    private static final Logger log = LoggerFactory.getLogger(StepMemoService.class);
    private static final Set<String> NON_CACHEABLE_TOOLS = Set.of(
            "protect_pdf", "unlock_pdf", "add_date_to_pdf"
    );

    private final StepMemoCacheRepository repository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public StepMemoService(
            StepMemoCacheRepository repository,
            StorageService storageService,
            ObjectMapper objectMapper,
            @Value("${app.storage.ttl-minutes:120}") long ttlMinutes
    ) {
        this.repository = repository;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    public boolean isCacheable(String toolId, Map<String, Object> params) {
        if (toolId == null || NON_CACHEABLE_TOOLS.contains(toolId)) {
            return false;
        }
        if (params != null) {
            for (String k : params.keySet()) {
                String lower = k.toLowerCase(Locale.ROOT);
                if (lower.contains("password") || lower.contains("passphrase") || lower.contains("secret")) {
                    return false;
                }
            }
        }
        return true;
    }

    public String computeKey(String toolId, String toolVersion, Map<String, Object> params, List<ToolInput> inputs) {
        try {
            TreeMap<String, Object> sortedParams = new TreeMap<>();
            if (params != null) {
                sortedParams.putAll(params);
            }
            String paramJson = objectMapper.writeValueAsString(sortedParams);

            List<String> inputHashes = new ArrayList<>();
            for (ToolInput input : inputs) {
                inputHashes.add(sha256File(input.path()));
            }
            String material = toolId + "|" + toolVersion + "|" + paramJson + "|" + String.join(",", inputHashes);
            return sha256Text(material);
        } catch (Exception ex) {
            return null;
        }
    }

    @Transactional
    public Optional<StepMemoCache> lookupHit(UUID workspaceId, String cacheKey) {
        if (cacheKey == null) {
            return Optional.empty();
        }
        Optional<StepMemoCache> found = repository.findByWorkspaceIdAndCacheKey(workspaceId, cacheKey);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        StepMemoCache entry = found.get();
        if (entry.getExpiresAt().isBefore(Instant.now())) {
            repository.delete(entry);
            return Optional.empty();
        }
        try {
            Path path = storageService.resolvePath(entry.getOutputStorageKey());
            if (!Files.isRegularFile(path) || Files.size(path) == 0) {
                repository.delete(entry);
                return Optional.empty();
            }
        } catch (Exception ex) {
            repository.delete(entry);
            return Optional.empty();
        }
        entry.recordHit();
        repository.save(entry);
        return Optional.of(entry);
    }

    @Transactional
    public void storeSingleOutput(
            UUID workspaceId,
            String cacheKey,
            String toolId,
            String toolVersion,
            String storageKey,
            String fileName,
            String mimeType,
            long sizeBytes,
            String sha256,
            String validationJson
    ) {
        if (cacheKey == null) {
            return;
        }
        try {
            if (repository.findByWorkspaceIdAndCacheKey(workspaceId, cacheKey).isPresent()) {
                return;
            }
            Instant now = Instant.now();
            repository.save(new StepMemoCache(
                    workspaceId,
                    cacheKey,
                    toolId,
                    toolVersion,
                    storageKey,
                    fileName,
                    mimeType,
                    sizeBytes,
                    sha256,
                    validationJson,
                    now.plus(ttl),
                    now
            ));
        } catch (Exception ex) {
            log.debug("Skipping memo store for key {}: {}", cacheKey, ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${app.execution.cleanup-interval-ms:900000}")
    @Transactional
    public void purgeExpired() {
        List<StepMemoCache> expired = repository.findByExpiresAtBefore(Instant.now());
        if (!expired.isEmpty()) {
            repository.deleteAll(expired);
            log.info("Purged {} expired step memo cache entries", expired.size());
        }
    }

    private String sha256Text(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private String sha256File(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buf = new byte[16_384];
            int read;
            while ((read = in.read(buf)) > 0) {
                md.update(buf, 0, read);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
