package adrianmikula.jakartamigration.dependencyanalysis.service;

import lombok.extern.slf4j.Slf4j;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Simplified Maven Central lookup service with fuzzy matching capabilities.
 * This is a lightweight version of the MavenCentralService for the community module.
 *
 * Implementation is split across package-private collaborators to keep this
 * class focused on caching, orchestration, and the public API:
 * - {@link JakartaArtifactMappings}: static javax→jakarta coordinate mappings
 * - {@link MavenCentralArtifactSearcher}: Maven Central search strategies and HTTP calls
 */
@Slf4j
public class ImprovedMavenCentralLookupService {

    private final MavenCentralArtifactSearcher artifactSearcher;

    // TTL for cached Maven Central lookup results; configurable via env var or system property (minutes)
    private static final Duration LOOKUP_CACHE_TTL = Duration.ofMinutes(
            getConfigLong("JAKARTA_MAVEN_CACHE_TTL_MINUTES", "jakarta.maven.cache.ttl.minutes", 30L));

    // Per-request timeout for Maven Central API calls; configurable via env var or system property (seconds)
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(
            getConfigLong("JAKARTA_MAVEN_LOOKUP_TIMEOUT_SECONDS", "jakarta.maven.lookup.timeout.seconds", 30L));

    // HTTP connect timeout for Maven Central API calls; configurable via env var or system property (seconds)
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(
            getConfigLong("JAKARTA_MAVEN_CONNECT_TIMEOUT_SECONDS", "jakarta.maven.connect.timeout.seconds", 10L));

    private record CacheEntry(List<JakartaArtifactMatch> results, Instant cachedAt) {}

    // Session-scoped cache: groupId:artifactId → results (includes misses)
    private final ConcurrentHashMap<String, CacheEntry> lookupCache = new ConcurrentHashMap<>();

    // Dedicated worker pool for blocking Maven Central HTTP calls so we don't exhaust the ForkJoinPool common pool
    private static final AtomicInteger LOOKUP_THREAD_COUNTER = new AtomicInteger(0);
    private static final ExecutorService LOOKUP_WORKER = Executors.newFixedThreadPool(
            getConfigInt("JAKARTA_MAVEN_LOOKUP_THREADS", "jakarta.maven.lookup.threads", 4),
            r -> {
                Thread t = new Thread(r, "maven-lookup-worker-" + LOOKUP_THREAD_COUNTER.incrementAndGet());
                t.setDaemon(true);
                return t;
            });

    // OpenRewrite package renames used when coordinate searches fail for unknown libraries.
    private final Map<String, String> packageRenameMap;

    public ImprovedMavenCentralLookupService() {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build(), Map.of());
    }

    public ImprovedMavenCentralLookupService(Map<String, String> packageRenameMap) {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build(), packageRenameMap);
    }

    // Package-private constructor for testing with mocked HTTP client
    ImprovedMavenCentralLookupService(HttpClient httpClient) {
        this(httpClient, Map.of());
    }

    ImprovedMavenCentralLookupService(HttpClient httpClient, Map<String, String> packageRenameMap) {
        this.packageRenameMap = packageRenameMap != null ? packageRenameMap : Map.of();
        this.artifactSearcher = new MavenCentralArtifactSearcher(httpClient);
    }

    /**
     * Result of an artifact lookup containing Jakarta artifact information.
     */
    public record JakartaArtifactMatch(
            String groupId,
            String artifactId,
            String version,
            boolean found,
            double confidence
    ) {
        public static JakartaArtifactMatch notFound() {
            return new JakartaArtifactMatch(null, null, null, false, 0.0);
        }

        public static JakartaArtifactMatch of(String groupId, String artifactId, String version) {
            return new JakartaArtifactMatch(groupId, artifactId, version, true, 1.0);
        }

        public static JakartaArtifactMatch of(String groupId, String artifactId, String version, double confidence) {
            double clamped = Math.max(0.0, Math.min(1.0, confidence));
            return new JakartaArtifactMatch(groupId, artifactId, version, true, clamped);
        }
    }

    /**
     * Finds Jakarta equivalent artifacts with fuzzy matching strategies.
     * Uses session-scoped cache and static-mapping fast path to minimize network calls.
     */
    public CompletableFuture<List<JakartaArtifactMatch>> findJakartaEquivalents(
            String javaxGroupId,
            String javaxArtifactId) {

        log.debug("Searching for Jakarta equivalents for {}:{}", javaxGroupId, javaxArtifactId);

        // Input validation
        if (javaxGroupId == null || javaxGroupId.trim().isEmpty() ||
            javaxArtifactId == null || javaxArtifactId.trim().isEmpty()) {
            log.warn("Invalid coordinates provided: groupId='{}', artifactId='{}'", javaxGroupId, javaxArtifactId);
            return CompletableFuture.completedFuture(List.of());
        }

        // Normalize to lowercase for case-insensitive matching
        String normalizedGroupId = javaxGroupId.toLowerCase();
        String normalizedArtifactId = javaxArtifactId.toLowerCase();
        String cacheKey = normalizedGroupId + ":" + normalizedArtifactId;

        // T2: Session-scoped cache check
        List<JakartaArtifactMatch> cached = getCached(cacheKey);
        if (cached != null) {
            log.debug("Cache hit for {}:{}", normalizedGroupId, normalizedArtifactId);
            return CompletableFuture.completedFuture(cached);
        }

        // T3: Static-mapping fast path — check ARTIFACT_MAPPINGS and GROUP_MAPPINGS before network calls
        List<JakartaArtifactMatch> fastPathResult = tryStaticMappingFastPath(normalizedGroupId, normalizedArtifactId);
        if (fastPathResult != null) {
            putCache(cacheKey, fastPathResult);
            log.info("Static mapping fast path found {} results for {}:{}", fastPathResult.size(), normalizedGroupId, normalizedArtifactId);
            return CompletableFuture.completedFuture(fastPathResult);
        }

        // Skip network lookup for coordinates that are not plausible Jakarta candidates
        if (!isJakartaCandidate(normalizedGroupId, normalizedArtifactId)) {
            return CompletableFuture.completedFuture(List.of());
        }

        return CompletableFuture.supplyAsync(() -> {
            List<JakartaArtifactMatch> allResults = new ArrayList<>();

            // Try multiple search strategies for fuzzy matching
            allResults.addAll(artifactSearcher.searchWithExactMatch(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithArtifactNameMapping(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithGroupNameMapping(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithNamingVariations(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithCaseInsensitiveVariations(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithFrameworkMappings(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithJerseyMigrationPath(normalizedGroupId, normalizedArtifactId));
            allResults.addAll(artifactSearcher.searchWithSpringBootVersionStrategy(normalizedGroupId, normalizedArtifactId));

            // Remove duplicates and return first few results
            // Prefer Jakarta-namespace matches and drop the original javax coordinate
            String originalKey = normalizedGroupId + ":" + normalizedArtifactId;
            List<JakartaArtifactMatch> uniqueResults = allResults.stream()
                    .distinct()
                    .filter(match -> match.groupId() != null && match.artifactId() != null)
                    .filter(match -> {
                        String key = match.groupId() + ":" + match.artifactId();
                        return !(key.equals(originalKey) && normalizedGroupId.startsWith("javax."));
                    })
                    .sorted((a, b) -> Integer.compare(jakartaScore(b), jakartaScore(a)))
                    .limit(5) // Limit to top 5 results
                    .toList();

            // T2: Cache both hits and misses
            putCache(cacheKey, uniqueResults);

            log.info("Found {} unique Jakarta artifacts for {}:{}", uniqueResults.size(), javaxGroupId, javaxArtifactId);
            return uniqueResults;
        }, LOOKUP_WORKER);
    }

    /**
     * Finds Jakarta equivalents, optionally using detected javax package names to drive
     * the search via OpenRewrite package rename mappings.
     */
    public CompletableFuture<List<JakartaArtifactMatch>> findJakartaEquivalents(
            String javaxGroupId,
            String javaxArtifactId,
            java.util.Collection<String> javaxPackages) {

        return CompletableFuture.supplyAsync(() -> {
            List<JakartaArtifactMatch> coordinateMatches = findJakartaEquivalents(javaxGroupId, javaxArtifactId).join();
            if (!coordinateMatches.isEmpty()) {
                return coordinateMatches;
            }
            if (javaxPackages == null || javaxPackages.isEmpty() || packageRenameMap.isEmpty()) {
                return List.of();
            }
            List<JakartaArtifactMatch> packageMatches = searchByPackageRename(javaxPackages);
            if (!packageMatches.isEmpty()) {
                log.info("Package-rename search found {} candidate(s) for {}:{}",
                    packageMatches.size(), javaxGroupId, javaxArtifactId);
            }
            return packageMatches;
        }, LOOKUP_WORKER);
    }

    private List<JakartaArtifactMatch> searchByPackageRename(java.util.Collection<String> javaxPackages) {
        List<JakartaArtifactMatch> all = new ArrayList<>();
        for (String javaxPackage : javaxPackages) {
            String jakartaPackage = packageRenameMap.get(javaxPackage);
            if (jakartaPackage != null && !jakartaPackage.isEmpty()) {
                List<JakartaArtifactMatch> candidates = artifactSearcher.performSearchByGroup(jakartaPackage);
                for (JakartaArtifactMatch candidate : candidates) {
                    double confidence = confidenceForPackageRename(jakartaPackage, candidate);
                    all.add(JakartaArtifactMatch.of(
                            candidate.groupId(), candidate.artifactId(), candidate.version(), confidence));
                }
            }
        }
        return all.stream()
                .distinct()
                .filter(match -> match.groupId() != null && match.artifactId() != null)
                .sorted((a, b) -> Integer.compare(jakartaScore(b), jakartaScore(a)))
                .limit(5)
                .toList();
    }

    /**
     * Scores how confident we are that a Maven Central candidate is the Jakarta equivalent
     * of a package detected in the bytecode. Higher when the candidate's groupId exactly matches
     * the expected jakarta package prefix and when the artifactId contains the package's tail segment.
     */
    private double confidenceForPackageRename(String expectedJakartaPackage, JakartaArtifactMatch match) {
        double confidence = 0.5;
        String groupId = match.groupId();
        String artifactId = match.artifactId();
        if (expectedJakartaPackage.equals(groupId)) {
            confidence += 0.4;
        } else if (groupId != null && groupId.startsWith(expectedJakartaPackage + ".")) {
            confidence += 0.2;
        }
        if (artifactId != null) {
            int lastDot = expectedJakartaPackage.lastIndexOf('.');
            String tail = lastDot >= 0 ? expectedJakartaPackage.substring(lastDot + 1) : expectedJakartaPackage;
            if (artifactId.contains(tail)) {
                confidence += 0.1;
            }
        }
        return Math.min(1.0, confidence);
    }

    /**
     * Returns a cached result only if it has not exceeded the configured TTL; stale entries are removed.
     */
    private List<JakartaArtifactMatch> getCached(String key) {
        CacheEntry entry = lookupCache.get(key);
        if (entry == null) {
            return null;
        }
        if (Duration.between(entry.cachedAt(), Instant.now()).compareTo(LOOKUP_CACHE_TTL) > 0) {
            lookupCache.remove(key, entry);
            return null;
        }
        return entry.results();
    }

    /**
     * Stores a lookup result with the current timestamp.
     */
    private void putCache(String key, List<JakartaArtifactMatch> results) {
        lookupCache.put(key, new CacheEntry(results, Instant.now()));
    }

    /**
     * Scores a match by how strongly it looks like a Jakarta artifact.
     */
    private static boolean isJakartaCandidate(String groupId, String artifactId) {
        if (groupId.startsWith("javax.") || groupId.startsWith("jakarta.")
                || groupId.contains("jakarta") || groupId.contains("javax") || groupId.contains("ee4j")) {
            return true;
        }
        if (JakartaArtifactMappings.ARTIFACT_MAPPINGS.containsKey(artifactId)
                || JakartaArtifactMappings.GROUP_MAPPINGS.containsKey(groupId)) {
            return true;
        }
        for (String prefix : JakartaArtifactMappings.GROUP_MAPPINGS.keySet()) {
            if (groupId.equals(prefix) || groupId.startsWith(prefix + ".")) {
                return true;
            }
        }
        String lowerArtifact = artifactId.toLowerCase();
        return lowerArtifact.startsWith("javax.") || lowerArtifact.startsWith("jakarta.")
                || lowerArtifact.contains("jakarta") || lowerArtifact.contains("javax");
    }

    private static int jakartaScore(JakartaArtifactMatch match) {
        int score = 0;
        if (match.groupId() != null) {
            if (match.groupId().startsWith("jakarta.")) score += 20;
            if (match.groupId().contains("jakarta")) score += 5;
        }
        if (match.artifactId() != null) {
            if (match.artifactId().startsWith("jakarta.")) score += 10;
            if (match.artifactId().contains("jakarta")) score += 3;
        }
        return score;
    }

    /**
     * T3: Static-mapping fast path — returns known Jakarta equivalents without network calls,
     * or null if no static mapping exists.
     */
    private List<JakartaArtifactMatch> tryStaticMappingFastPath(String groupId, String artifactId) {
        String mappedGroupId = groupId;
        String mappedArtifactId = artifactId;

        // Check artifact name mapping (e.g., javax.servlet-api → jakarta.servlet-api)
        String artifactMapping = JakartaArtifactMappings.ARTIFACT_MAPPINGS.get(artifactId);
        if (artifactMapping != null) {
            mappedArtifactId = artifactMapping;
            if (groupId.startsWith("javax.")) {
                mappedGroupId = "jakarta." + groupId.substring("javax.".length());
            }
            // A group mapping may override the derived jakarta group (e.g. com.sun.jersey)
            String groupMapping = JakartaArtifactMappings.GROUP_MAPPINGS.get(groupId);
            if (groupMapping != null) {
                mappedGroupId = groupMapping;
            }
        } else {
            // Check group name mapping (e.g., javax.servlet → jakarta.servlet)
            String groupMapping = JakartaArtifactMappings.GROUP_MAPPINGS.get(groupId);
            if (groupMapping == null) {
                return null;
            }
            mappedGroupId = groupMapping;
        }

        // Trivial self-mapping (e.g. org.apache.cxf → org.apache.cxf): don't duplicate
        // the exact-match network call; return the mapped coordinate straight away.
        if (mappedGroupId.equals(groupId) && mappedArtifactId.equals(artifactId)) {
            return List.of(JakartaArtifactMatch.of(mappedGroupId, mappedArtifactId, null));
        }

        // Hydrate the static mapping with a live Maven Central lookup so the result
        // includes the real latestVersion. Fall back to the mapped coordinate with a
        // null version if Maven Central is unreachable or has no match.
        List<JakartaArtifactMatch> liveResults = artifactSearcher.performMavenCentralSearch(mappedGroupId, mappedArtifactId);
        if (!liveResults.isEmpty()) {
            return liveResults;
        }
        return List.of(JakartaArtifactMatch.of(mappedGroupId, mappedArtifactId, null));
    }

    private static long getConfigLong(String envKey, String sysKey, long defaultValue) {
        String envValue = System.getenv(envKey);
        if (envValue != null && !envValue.isEmpty()) {
            try {
                return Long.parseLong(envValue);
            } catch (NumberFormatException ignored) {
                // fall through to system property or default
            }
        }
        return Long.getLong(sysKey, defaultValue);
    }

    private static int getConfigInt(String envKey, String sysKey, int defaultValue) {
        String envValue = System.getenv(envKey);
        if (envValue != null && !envValue.isEmpty()) {
            try {
                return Integer.parseInt(envValue);
            } catch (NumberFormatException ignored) {
                // fall through to system property or default
            }
        }
        return Integer.getInteger(sysKey, defaultValue);
    }
}
