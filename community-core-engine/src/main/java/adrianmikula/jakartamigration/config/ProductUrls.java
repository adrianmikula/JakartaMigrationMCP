package adrianmikula.jakartamigration.config;

import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Central access point for external product URLs and shared paths.
 *
 * <p>Values are loaded from {@code product-urls.properties} on the classpath
 * and can be overridden at runtime, following the same pattern used by
 * {@link MarketplaceLicenseService}:
 * <ol>
 *   <li>Environment variable (e.g. {@code JAKARTA_MIGRATION_MARKETPLACE_URL})</li>
 *   <li>System property (e.g. {@code jakarta.migration.urls.marketplace})</li>
 *   <li>Value from {@code product-urls.properties}</li>
 *   <li>Built-in default</li>
 * </ol>
 */
public final class ProductUrls {

    private static final String RESOURCE_NAME = "product-urls.properties";

    private static final String DEFAULT_MARKETPLACE_URL =
        "https://plugins.jetbrains.com/plugin/30093-jakarta-migration";
    private static final String DEFAULT_MARKETPLACE_UPDATES_URL =
        "https://plugins.jetbrains.com/plugin/30093-jakarta-migration/versions";
    private static final String DEFAULT_MARKETPLACE_API_URL =
        "https://plugins.jetbrains.com/api/license/";
    private static final String DEFAULT_SPONSOR_URL =
        "https://github.com/sponsors/adrianmikula";
    private static final String DEFAULT_RECIPE_PATTERNS_URL =
        "https://raw.githubusercontent.com/openrewrite/rewrite-migrate-java/main/src/main/resources/META-INF/rewrite/jakarta-ee-9.yml";
    private static final String DEFAULT_CHARTJS_CDN_URL =
        "https://cdn.jsdelivr.net/npm/chart.js@4.4.0/dist/chart.umd.min.js";
    private static final String DEFAULT_MAVEN_CENTRAL_API_URL =
        "https://search.maven.org/solrsearch/select";
    private static final String DEFAULT_MODERNE_API_URL =
        "https://api.moderne.io/query";
    private static final String DEFAULT_GITHUB_REWRITE_API_URL =
        "https://api.github.com/repos/openrewrite/rewrite-migrate-java/contents/src/main/resources/META-INF/rewrite";
    private static final String DEFAULT_CACHE_DIR = ".jakarta-migration";

    private static final Properties URL_PROPERTIES = loadProperties();

    private ProductUrls() {
    }

    private static Properties loadProperties() {
        Properties props = new Properties();
        try (InputStream input = ProductUrls.class.getClassLoader().getResourceAsStream(RESOURCE_NAME)) {
            if (input != null) {
                props.load(input);
            }
        } catch (Exception ignored) {
            // Missing/unreadable resource falls through to built-in defaults
        }
        return props;
    }

    /**
     * JetBrains Marketplace plugin page URL.
     */
    public static String getMarketplaceUrl() {
        return resolve(
            "JAKARTA_MIGRATION_MARKETPLACE_URL",
            "jakarta.migration.urls.marketplace",
            DEFAULT_MARKETPLACE_URL);
    }

    /**
     * JetBrains Marketplace plugin versions/updates page URL.
     */
    public static String getMarketplaceUpdatesUrl() {
        return resolve(
            "JAKARTA_MIGRATION_MARKETPLACE_UPDATES_URL",
            "jakarta.migration.urls.marketplace.updates",
            DEFAULT_MARKETPLACE_UPDATES_URL);
    }

    /**
     * JetBrains Marketplace license validation API base URL.
     */
    public static String getMarketplaceApiUrl() {
        return resolve(
            "JAKARTA_MIGRATION_MARKETPLACE_API_URL",
            "jakarta.migration.urls.marketplace.api",
            DEFAULT_MARKETPLACE_API_URL);
    }

    /**
     * GitHub Sponsors page URL.
     */
    public static String getSponsorUrl() {
        return resolve(
            "JAKARTA_MIGRATION_SPONSOR_URL",
            "jakarta.migration.urls.sponsor",
            DEFAULT_SPONSOR_URL);
    }

    /**
     * OpenRewrite Jakarta EE recipe YAML URL used by {@code RecipePatternExtractor}.
     */
    public static String getRecipePatternsUrl() {
        return resolve(
            "JAKARTA_MIGRATION_RECIPE_PATTERNS_URL",
            "jakarta.migration.urls.recipe.patterns",
            DEFAULT_RECIPE_PATTERNS_URL);
    }

    /**
     * Chart.js CDN URL embedded in generated HTML/PDF reports.
     */
    public static String getChartJsCdnUrl() {
        return resolve(
            "JAKARTA_MIGRATION_CHARTJS_CDN_URL",
            "jakarta.migration.urls.chartjs.cdn",
            DEFAULT_CHARTJS_CDN_URL);
    }

    /**
     * Maven Central Solr search API endpoint.
     */
    public static String getMavenCentralApiUrl() {
        return resolve(
            "JAKARTA_MIGRATION_MAVEN_CENTRAL_API_URL",
            "jakarta.migration.urls.maven.central.api",
            DEFAULT_MAVEN_CENTRAL_API_URL);
    }

    /**
     * Moderne GraphQL API endpoint used for recipe discovery.
     */
    public static String getModerneApiUrl() {
        return resolve(
            "JAKARTA_MIGRATION_MODERNE_API_URL",
            "jakarta.migration.urls.moderne.api",
            DEFAULT_MODERNE_API_URL);
    }

    /**
     * GitHub API endpoint listing OpenRewrite Jakarta migration recipes.
     */
    public static String getGitHubRewriteApiUrl() {
        return resolve(
            "JAKARTA_MIGRATION_GITHUB_REWRITE_API_URL",
            "jakarta.migration.urls.github.api.rewrite",
            DEFAULT_GITHUB_REWRITE_API_URL);
    }

    /**
     * Directory used for local caches (e.g. fetched recipe patterns).
     * Relative paths are resolved against the user's home directory.
     */
    public static Path getCacheDir() {
        String override = firstNonBlank(
            System.getenv("JAKARTA_MIGRATION_CACHE_DIR"),
            System.getProperty("jakarta.migration.cache.dir"),
            URL_PROPERTIES.getProperty("jakarta.migration.cache.dir"));
        String dirName = (override == null || override.isBlank()) ? DEFAULT_CACHE_DIR : override;
        Path path = Paths.get(dirName);
        return path.isAbsolute() ? path : Paths.get(System.getProperty("user.home")).resolve(path);
    }

    private static String resolve(String envKey, String sysKey, String fallback) {
        String value = firstNonBlank(
            System.getenv(envKey),
            System.getProperty(sysKey),
            URL_PROPERTIES.getProperty(sysKey));
        return value != null ? value : fallback;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
