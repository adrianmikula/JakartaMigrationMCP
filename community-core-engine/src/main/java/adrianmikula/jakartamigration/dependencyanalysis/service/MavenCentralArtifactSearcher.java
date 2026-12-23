package adrianmikula.jakartamigration.dependencyanalysis.service;

import adrianmikula.jakartamigration.config.ProductUrls;
import adrianmikula.jakartamigration.dependencyanalysis.service.ImprovedMavenCentralLookupService.JakartaArtifactMatch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Maven Central search strategies for Jakarta artifact lookup.
 * Extracted from {@link ImprovedMavenCentralLookupService} to keep the service
 * under the file-size limit. All methods perform network lookups via the shared
 * {@link HttpClient} and return raw (unfiltered, unordered) match lists.
 */
@Slf4j
final class MavenCentralArtifactSearcher {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final HttpClient httpClient;

    MavenCentralArtifactSearcher(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    List<JakartaArtifactMatch> performSearchByGroup(String groupId) {
        return performSearchWithEndpoint(ProductUrls.getMavenCentralApiUrl(), groupId, null);
    }

    /**
     * Search with exact match strategy
     */
    List<JakartaArtifactMatch> searchWithExactMatch(String groupId, String artifactId) {
        return performMavenCentralSearch(groupId, artifactId);
    }

    /**
     * Search with common artifact name mappings (javax → jakarta)
     */
    List<JakartaArtifactMatch> searchWithArtifactNameMapping(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        String mappedArtifactId = JakartaArtifactMappings.ARTIFACT_MAPPINGS.get(artifactId);
        if (mappedArtifactId != null) {
            // Also map the groupId if it's a javax group
            String mappedGroupId = JakartaArtifactMappings.GROUP_MAPPINGS.get(groupId);
            if (mappedGroupId != null) {
                results.addAll(performMavenCentralSearch(mappedGroupId, mappedArtifactId));
            } else {
                results.addAll(performMavenCentralSearch(groupId, mappedArtifactId));
            }
        }

        return results;
    }

    /**
     * Search with common group name mappings (javax → jakarta)
     */
    List<JakartaArtifactMatch> searchWithGroupNameMapping(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        String mappedGroupId = JakartaArtifactMappings.GROUP_MAPPINGS.get(groupId);
        if (mappedGroupId != null) {
            results.addAll(performMavenCentralSearch(mappedGroupId, artifactId));
        }

        return results;
    }

    /**
     * Search with naming variations (e.g., "javax.servlet" vs "javax.servlet-api")
     */
    List<JakartaArtifactMatch> searchWithNamingVariations(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Try removing -api suffix if present
        if (artifactId.endsWith("-api")) {
            String baseArtifactId = artifactId.substring(0, artifactId.length() - 4);
            results.addAll(performMavenCentralSearch(groupId, baseArtifactId));
        }
        // Try adding -api suffix if not present
        else if (!artifactId.endsWith("-api")) {
            String apiArtifactId = artifactId + "-api";
            results.addAll(performMavenCentralSearch(groupId, apiArtifactId));
        }

        return results;
    }

    /**
     * Search with case insensitive variations
     */
    List<JakartaArtifactMatch> searchWithCaseInsensitiveVariations(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Try lowercase versions
        String lowerGroupId = groupId.toLowerCase();
        String lowerArtifactId = artifactId.toLowerCase();

        if (!groupId.equals(lowerGroupId) || !artifactId.equals(lowerArtifactId)) {
            results.addAll(performMavenCentralSearch(lowerGroupId, lowerArtifactId));
        }

        return results;
    }

    /**
     * Framework-specific mappings for popular frameworks with complex migration patterns.
     * Handles Spring, JAX-RS implementations, and enterprise frameworks.
     */
    List<JakartaArtifactMatch> searchWithFrameworkMappings(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Spring Framework Ecosystem - same artifact IDs, but version determines Jakarta compatibility
        if (groupId.startsWith("org.springframework")) {
            results.addAll(searchSpringFrameworkArtifacts(groupId, artifactId));
        }

        // JAX-RS Implementations
        if (groupId.contains("jersey") || artifactId.contains("jersey")) {
            results.addAll(searchJerseyArtifacts(groupId, artifactId));
        }
        if (groupId.contains("resteasy") || artifactId.contains("resteasy")) {
            results.addAll(searchResteasyArtifacts(groupId, artifactId));
        }
        if (groupId.contains("cxf") || artifactId.contains("cxf")) {
            results.addAll(searchCxfArtifacts(groupId, artifactId));
        }

        // Enterprise frameworks
        if (groupId.contains("wicket") || artifactId.contains("wicket")) {
            results.addAll(searchWicketArtifacts(groupId, artifactId));
        }
        if (groupId.contains("mybatis") || artifactId.contains("mybatis")) {
            results.addAll(searchMybatisArtifacts(groupId, artifactId));
        }
        if (groupId.contains("hibernate") || artifactId.contains("hibernate")) {
            results.addAll(searchHibernateArtifacts(groupId, artifactId));
        }

        return results;
    }

    /**
     * Spring Framework specific search - handles Boot 2.x → 3.x migrations.
     * Spring Boot 3.x and Framework 6.x are Jakarta EE 9+ compatible.
     */
    private List<JakartaArtifactMatch> searchSpringFrameworkArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Spring artifacts stay in the same group, but we want to find Jakarta-compatible versions
        // Spring Boot 3.x+ and Framework 6.x+ use jakarta.* packages
        if (groupId.equals("org.springframework.boot") && artifactId.startsWith("spring-boot-starter")) {
            // For Spring Boot starters, search for the same artifact (versions 3.x+ are Jakarta)
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        } else if (groupId.equals("org.springframework")) {
            // Spring Framework 6.x+ artifacts
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        } else if (groupId.equals("org.springframework.data")) {
            // Spring Data 2022.x+ (3.x for JPA) supports Jakarta
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        } else if (groupId.equals("org.springframework.security")) {
            // Spring Security 6.x+ supports Jakarta
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * Jersey JAX-RS implementation search.
     * Jersey 3.x+ uses jakarta.* packages with org.glassfish.jersey group.
     */
    private List<JakartaArtifactMatch> searchJerseyArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Jersey moved from com.sun.jersey to org.glassfish.jersey in 2.x
        // Jersey 3.x+ uses jakarta.* packages
        if (groupId.startsWith("com.sun.jersey")) {
            String newGroupId = groupId.replace("com.sun.jersey", "org.glassfish.jersey");
            // Map old artifact names to new ones where changed
            String newArtifactId = artifactId;
            if (artifactId.equals("jersey-servlet")) {
                newArtifactId = "jersey-container-servlet";
            }
            results.addAll(performMavenCentralSearch(newGroupId, newArtifactId));
        } else if (groupId.startsWith("org.glassfish.jersey")) {
            // Already in new group, search for jakarta-compatible versions
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * RESTEasy JAX-RS implementation search.
     * RESTEasy 6.x+ uses jakarta.* packages.
     */
    private List<JakartaArtifactMatch> searchResteasyArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // RESTEasy 6.x+ uses jakarta.* packages, same group ID
        if (groupId.equals("org.jboss.resteasy")) {
            // Map old artifact IDs to new ones where they changed
            String newArtifactId = artifactId;
            if (artifactId.equals("resteasy-jaxrs")) {
                newArtifactId = "resteasy-core";
            }
            results.addAll(performMavenCentralSearch(groupId, newArtifactId));
        }

        return results;
    }

    /**
     * Apache CXF JAX-RS implementation search.
     * CXF 4.x+ uses jakarta.* packages.
     */
    private List<JakartaArtifactMatch> searchCxfArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // CXF 4.x+ uses jakarta.* packages, same group ID
        if (groupId.startsWith("org.apache.cxf")) {
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * Apache Wicket search.
     * Wicket 10.x (Jakarta EE 9) and 9.x (Jakarta EE 8) use jakarta.* packages.
     */
    private List<JakartaArtifactMatch> searchWicketArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Wicket 9.x+ uses jakarta.* packages, same group ID
        if (groupId.equals("org.apache.wicket")) {
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * MyBatis search.
     * MyBatis 3.5.10+ and MyBatis-Spring-Boot 3.x+ support Jakarta.
     */
    private List<JakartaArtifactMatch> searchMybatisArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // MyBatis Spring Boot 3.x+ uses jakarta.* packages
        if (groupId.equals("org.mybatis.spring.boot") || groupId.equals("org.mybatis")) {
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * Hibernate search.
     * Hibernate 6.x+ uses jakarta.* packages natively.
     * Hibernate Validator 7.x+ uses jakarta.* packages.
     */
    private List<JakartaArtifactMatch> searchHibernateArtifacts(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        if (groupId.equals("org.hibernate")) {
            // hibernate-entitymanager was merged into hibernate-core in 5.2+
            // hibernate-core 6.x+ uses jakarta.* packages
            String searchArtifactId = artifactId;
            if (artifactId.equals("hibernate-entitymanager")) {
                searchArtifactId = "hibernate-core";
            }
            results.addAll(performMavenCentralSearch(groupId, searchArtifactId));
        } else if (groupId.equals("org.hibernate.validator")) {
            // Hibernate Validator 7.x+ uses jakarta.* packages
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * Jersey-specific migration path handling for com.sun.jersey → org.glassfish.jersey.
     * Handles the complex artifact restructuring during Jersey 1.x → 2.x/3.x migration.
     */
    List<JakartaArtifactMatch> searchWithJerseyMigrationPath(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Only apply to legacy Jersey artifacts
        if (!groupId.startsWith("com.sun.jersey")) {
            return results;
        }

        log.debug("Applying Jersey migration path for {}:{}", groupId, artifactId);

        // Jersey 1.x (com.sun.jersey) → 2.x/3.x (org.glassfish.jersey)
        String newGroupId = "org.glassfish.jersey";

        // Map artifact IDs from old to new structure
        Map<String, String> jerseyArtifactMapping = new HashMap<>();
        jerseyArtifactMapping.put("jersey-server", "jersey-server");
        jerseyArtifactMapping.put("jersey-client", "jersey-client");
        jerseyArtifactMapping.put("jersey-core", "jersey-core");
        jerseyArtifactMapping.put("jersey-servlet", "jersey-container-servlet");
        jerseyArtifactMapping.put("jersey-grizzly", "jersey-container-grizzly2-http");
        jerseyArtifactMapping.put("jersey-json", "jersey-media-json-jackson");
        jerseyArtifactMapping.put("jersey-multipart", "jersey-media-multipart");

        String mappedArtifactId = jerseyArtifactMapping.get(artifactId);
        if (mappedArtifactId != null) {
            results.addAll(performMavenCentralSearch(newGroupId, mappedArtifactId));
            // Also try with ext for contrib artifacts
            if (groupId.contains("contribs")) {
                results.addAll(performMavenCentralSearch("org.glassfish.jersey.ext", mappedArtifactId));
            }
        } else {
            // Try direct mapping
            results.addAll(performMavenCentralSearch(newGroupId, artifactId));
        }

        return results;
    }

    /**
     * Spring Boot version-aware search strategy.
     * Detects Spring Boot 2.x vs 3.x artifacts and suggests Jakarta-compatible versions.
     */
    List<JakartaArtifactMatch> searchWithSpringBootVersionStrategy(String groupId, String artifactId) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        // Only apply to Spring Boot artifacts
        if (!groupId.equals("org.springframework.boot")) {
            return results;
        }

        log.debug("Applying Spring Boot version strategy for {}:{}", groupId, artifactId);

        // Spring Boot 3.x+ uses Jakarta EE 9+ (jakarta.* packages)
        // For any Spring Boot starter, we search for the same artifact
        // The version will determine Jakarta compatibility
        results.addAll(performMavenCentralSearch(groupId, artifactId));

        // Handle specific Spring Boot Jakarta-related starters
        if (artifactId.equals("spring-boot-starter-jersey")) {
            // Jersey integration in Spring Boot 3.x uses Jersey 3.x (Jakarta)
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        } else if (artifactId.equals("spring-boot-starter-validation")) {
            // Validation in Boot 3.x uses jakarta.validation
            results.addAll(performMavenCentralSearch(groupId, artifactId));
        }

        return results;
    }

    /**
     * Performs the actual Maven Central search
     */
    List<JakartaArtifactMatch> performMavenCentralSearch(String groupId, String artifactId) {
        return performSearchWithEndpoint(ProductUrls.getMavenCentralApiUrl(), groupId, artifactId);
    }

    /**
     * Performs search with a specific endpoint
     */
    private List<JakartaArtifactMatch> performSearchWithEndpoint(String endpoint, String groupId, String artifactId) {
        try {
            String searchQuery = (artifactId != null && !artifactId.isEmpty())
                    ? "g:" + groupId + " AND a:" + artifactId
                    : "g:" + groupId;
            int rows = (artifactId != null && !artifactId.isEmpty()) ? 5 : 20;
            String url = endpoint + "?q=" + URLEncoder.encode(searchQuery, "UTF-8") + "&rows=" + rows + "&wt=json";

            log.debug("[MavenLookup] Querying: {}", url);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(ImprovedMavenCentralLookupService.REQUEST_TIMEOUT)
                    .GET()
                    .header("User-Agent", "Jakarta-Migration-MCP/1.0")
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            log.debug("[MavenLookup] Response status: {}", response.statusCode());

            if (response.statusCode() == 200) {
                String body = response.body();
                log.debug("[MavenLookup] Response body (first 300 chars): {}", body.substring(0, Math.min(300, body.length())));
                List<JakartaArtifactMatch> matches = parseMavenCentralResponse(body);
                log.debug("[MavenLookup] Parsed {} matches", matches.size());
                return matches;
            } else {
                log.warn("Failed to query Maven Central endpoint {}: HTTP {}", endpoint, response.statusCode());
                return new ArrayList<>();
            }
        } catch (java.net.ConnectException e) {
            log.warn("Connection failed to Maven Central endpoint {}: {}", endpoint, e.getMessage());
            return new ArrayList<>();
        } catch (java.net.SocketTimeoutException e) {
            log.warn("Timeout connecting to Maven Central endpoint {}: {}", endpoint, e.getMessage());
            return new ArrayList<>();
        } catch (HttpTimeoutException e) {
            log.warn("Request timed out querying Maven Central endpoint {} for {}:{}", endpoint, groupId, artifactId);
            return new ArrayList<>();
        } catch (Exception e) {
            log.warn("Error querying Maven Central endpoint {} for {}:{}", endpoint, groupId, artifactId, e);
            return new ArrayList<>();
        }
    }

    /**
     * Parses Maven Central response to extract Jakarta artifact information
     */
    private List<JakartaArtifactMatch> parseMavenCentralResponse(String responseBody) {
        List<JakartaArtifactMatch> results = new ArrayList<>();

        try {
            JsonNode rootNode = OBJECT_MAPPER.readTree(responseBody);

            // Navigate to the "docs" array - it's inside the "response" object
            JsonNode responseNode = rootNode.path("response");
            JsonNode docsNode = responseNode.path("docs");

            log.debug("[MavenLookup] Response numFound: {}", responseNode.path("numFound").asInt());
            log.debug("[MavenLookup] Docs array size: {}", docsNode.size());

            if (docsNode.isArray() && docsNode.size() > 0) {
                for (JsonNode docNode : docsNode) {
                    String foundGroupId = docNode.path("g").asText();
                    String foundArtifactId = docNode.path("a").asText();
                    String version = docNode.path("latestVersion").asText();
                    if (version.isEmpty()) {
                        version = docNode.path("v").asText();
                    }

                    log.debug("[MavenLookup] Found artifact: {}:{}:{}", foundGroupId, foundArtifactId, version);

                    if (!foundGroupId.isEmpty() && !foundArtifactId.isEmpty() && !version.isEmpty()) {
                        results.add(JakartaArtifactMatch.of(foundGroupId, foundArtifactId, version));
                        log.debug("Found Jakarta artifact: {}:{}", foundGroupId, foundArtifactId);
                    }
                }
            }

        } catch (Exception e) {
            log.warn("Error parsing Maven Central response", e);
            log.warn("[MavenLookup] Parse error: {}", e.getMessage());
        }

        return results;
    }
}
