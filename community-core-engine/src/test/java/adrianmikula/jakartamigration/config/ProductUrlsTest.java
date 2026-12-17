package adrianmikula.jakartamigration.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ProductUrls} config-driven URL resolution.
 */
class ProductUrlsTest {

    @Test
    @DisplayName("Marketplace URL should be loaded from product-urls.properties")
    void marketplaceUrlFromProperties() {
        String url = ProductUrls.getMarketplaceUrl();
        assertThat(url).isNotNull().isNotEmpty();
        assertThat(url).startsWith("https://plugins.jetbrains.com/");
    }

    @Test
    @DisplayName("Marketplace updates URL should point at the versions page")
    void marketplaceUpdatesUrlFromProperties() {
        assertThat(ProductUrls.getMarketplaceUpdatesUrl()).endsWith("/versions");
    }

    @Test
    @DisplayName("Sponsor URL should be the GitHub sponsors page")
    void sponsorUrlFromProperties() {
        assertThat(ProductUrls.getSponsorUrl()).isEqualTo("https://github.com/sponsors/adrianmikula");
    }

    @Test
    @DisplayName("Recipe patterns URL should point at the OpenRewrite recipe YAML")
    void recipePatternsUrlFromProperties() {
        assertThat(ProductUrls.getRecipePatternsUrl())
            .contains("raw.githubusercontent.com")
            .contains("jakarta-ee-9.yml");
    }

    @Test
    @DisplayName("Chart.js CDN URL should be non-empty")
    void chartJsCdnUrlFromProperties() {
        assertThat(ProductUrls.getChartJsCdnUrl()).contains("chart.js");
    }

    @Test
    @DisplayName("Cache dir should default to .jakarta-migration under user home")
    void cacheDirDefaultsUnderUserHome() {
        Path cacheDir = ProductUrls.getCacheDir();
        assertThat(cacheDir.toString()).endsWith(".jakarta-migration");
        assertThat(cacheDir.isAbsolute()).isTrue();
    }

    @Test
    @DisplayName("FeatureFlagsProperties.getMarketplaceUrl should delegate to ProductUrls")
    void featureFlagsDelegatesToProductUrls() {
        assertThat(FeatureFlagsProperties.getMarketplaceUrl())
            .isEqualTo(ProductUrls.getMarketplaceUrl());
    }
}
