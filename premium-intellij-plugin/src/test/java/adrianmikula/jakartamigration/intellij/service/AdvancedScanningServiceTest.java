package adrianmikula.jakartamigration.intellij.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

import adrianmikula.jakartamigration.advancedscanning.domain.ScanReason;
import adrianmikula.jakartamigration.advancedscanning.domain.TransitiveDependencyUsage;
import adrianmikula.jakartamigration.advancedscanning.domain.TransitiveDependencyProjectScanResult;
import adrianmikula.jakartamigration.advancedscanning.domain.TransitiveDependencyScanResult;
import adrianmikula.jakartamigration.advancedscanning.domain.TransitiveDependencyEdge;
import adrianmikula.jakartamigration.dependencyanalysis.domain.DependencyGraph;
import adrianmikula.jakartamigration.dependencyanalysis.domain.Artifact;
import adrianmikula.jakartamigration.dependencyanalysis.domain.Dependency;
import adrianmikula.jakartamigration.intellij.model.DependencyInfo;
import adrianmikula.jakartamigration.intellij.model.DependencyMigrationStatus;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import adrianmikula.jakartamigration.advancedscanning.domain.ComprehensiveScanResults;
import adrianmikula.jakartamigration.advancedscanning.domain.JpaAnnotationUsage;
import adrianmikula.jakartamigration.advancedscanning.domain.JpaScanResult;
import adrianmikula.jakartamigration.advancedscanning.domain.JpaProjectScanResult;
import adrianmikula.jakartamigration.advancedscanning.domain.ProjectScanResult;
import adrianmikula.jakartamigration.advancedscanning.domain.FileScanResult;

/**
 * Tests for AdvancedScanningService
 * Note: Full IntelliJ UI testing requires platformTestFramework which needs 
 * additional Gradle configuration. This test verifies basic service functionality.
 */
public class AdvancedScanningServiceTest {
    
    @Test
    public void testServiceClassExists() {
        // Verify the service class exists and has the expected methods
        assertThat(AdvancedScanningService.class).isNotNull();
    }
    
    @Test
    public void testScanSummaryClassExists() {
        // Verify the summary class exists
        assertThat(AdvancedScanningService.AdvancedScanSummary.class).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(ScanReason.class)
    public void testDetermineMigrationStatusCoversAllReasons(ScanReason reason) {
        // Create a minimal TranDepUsage with the given reason
        TransitiveDependencyUsage usage = new TransitiveDependencyUsage(
                "test-artifact",
                "test-group",
                "1.0",
                null, // javaxPackage
                null, // severity
                null, // recommendation
                null, // scope
                false, // transitive
                0, // depth
                null, // alternativeVersions
                reason,
                null, // detailMessage
                0.0, // confidence
                false // incompatibilityFromTransitive
        );

        // Get the service instance to call package-private method
        AdvancedScanningService service = new AdvancedScanningService(null);
        DependencyMigrationStatus status = service.determineMigrationStatus(usage);

        // Ensure we get a non-null status
        assertThat(status).isNotNull();
    }

    @Test
    public void testDetermineMigrationStatus_IncompatibleReasons() {
        TransitiveDependencyUsage usageBase = new TransitiveDependencyUsage(
                "a","g","1.0",null,null,null,null,false,0,null,
                null,null,0.0,false);

        // BLACKLISTED -> NEEDS_UPGRADE
        assertThat(createService().determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.BLACKLISTED,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.NEEDS_UPGRADE);

        // BYTECODE_SCAN_JAVAX -> NEEDS_UPGRADE
        assertThat(createService().determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.BYTECODE_SCAN_JAVAX,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.NEEDS_UPGRADE);

        // TRANSITIVE_INCOMPATIBLE -> NEEDS_UPGRADE
        assertThat(createService().determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.TRANSITIVE_INCOMPATIBLE,null,0.0,true)))
                .isEqualTo(DependencyMigrationStatus.NEEDS_UPGRADE);

        // MAVEN_LOOKUP_FOUND -> NEEDS_UPGRADE (a Jakarta equivalent exists for the javax dependency)
        assertThat(createService().determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.MAVEN_LOOKUP_FOUND,null,0.7,false)))
                .isEqualTo(DependencyMigrationStatus.NEEDS_UPGRADE);
    }

    @Test
    public void testDetermineMigrationStatus_ManualReviewReasons() {
        AdvancedScanningService service = createService();

        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.BYTECODE_SCAN_MIXED,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.REQUIRES_MANUAL_MIGRATION);

        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.UNKNOWN,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.UNKNOWN_REVIEW);
    }

    @Test
    public void testDetermineMigrationStatus_NoJakartaVersion() {
        AdvancedScanningService service = createService();
        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.MAVEN_LOOKUP_NONE,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.MAVEN_LOOKUP_FAILED);
    }

    @Test
    public void testDetermineMigrationStatus_CompatibleReasons() {
        AdvancedScanningService service = createService();

        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.WHITELISTED,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.COMPATIBLE);

        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.BYTECODE_SCAN_JAKARTA,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.COMPATIBLE);
    }

    @Test
    public void testDetermineMigrationStatus_UncertainReasons() {
        AdvancedScanningService service = createService();

        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.BYTECODE_SCAN_UNKNOWN,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.UNKNOWN_REVIEW);

        assertThat(service.determineMigrationStatus(
                new TransitiveDependencyUsage("a","g","1.0",null,null,null,null,false,0,null,
                        ScanReason.UNKNOWN,null,0.0,false)))
                .isEqualTo(DependencyMigrationStatus.UNKNOWN_REVIEW);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            WHITELISTED              | 1.0
            BLACKLISTED              | 0.95
            BYTECODE_SCAN_JAKARTA    | 0.95
            BYTECODE_SCAN_JAVAX      | 0.95
            BYTECODE_SCAN_MIXED      | 0.95
            BYTECODE_SCAN_UNKNOWN    | 0.75
            MAVEN_LOOKUP_FOUND       | 0.90
            MAVEN_LOOKUP_NONE        | 0.67
            TRANSITIVE_INCOMPATIBLE  | 0.95
            BUILD_TOOL_ERROR         | 0.0
            UNKNOWN                  | 0.0
            """
    )
    public void testConvertToDependencyInfo_MapsConfidenceByScanReason(ScanReason reason, double expectedConfidence) {
        AdvancedScanningService service = createService();

        TransitiveDependencyUsage usage = new TransitiveDependencyUsage(
                "test-artifact",
                "com.example",
                "1.0",
                null, // javaxPackage
                "low", // severity
                null, // recommendation
                "compile", // scope
                false, // transitive
                0, // depth
                null, // alternativeVersions
                reason,
                null, // detailMessage
                0.0, // confidence from scanner is ignored; should be overwritten by mapping
                false // incompatibilityFromTransitive
        );

        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
                Path.of("pom.xml"),
                List.of(usage),
                "maven",
                Collections.emptySet(),
                Collections.emptyList()
        );

        TransitiveDependencyProjectScanResult scanResult = new TransitiveDependencyProjectScanResult(
                List.of(fileResult), 1, 1, 1);

        List<DependencyInfo> infos = service.convertToDependencyInfo(scanResult);

        assertThat(infos).hasSize(1);
        assertThat(infos.get(0).getConfidence()).isEqualTo(expectedConfidence);
    }

    private AdvancedScanningService createService() {
        // The constructor expects a RecipeService but we can pass null for unit tests
        return new AdvancedScanningService(null);
    }

    @Test
    public void testBuildDependencyGraphFromDeepResult_NullInput() {
        AdvancedScanningService service = createService();
        DependencyGraph graph = service.buildDependencyGraphFromDeepResult(null);
        
        assertThat(graph).isNotNull();
        assertThat(graph.getNodes()).isEmpty();
        assertThat(graph.getEdges()).isEmpty();
    }

    @Test
    public void testBuildDependencyGraphFromDeepResult_EmptyResult() {
        AdvancedScanningService service = createService();
        TransitiveDependencyProjectScanResult emptyResult = TransitiveDependencyProjectScanResult.empty();
        DependencyGraph graph = service.buildDependencyGraphFromDeepResult(emptyResult);
        
        assertThat(graph).isNotNull();
        assertThat(graph.getNodes()).isEmpty();
        assertThat(graph.getEdges()).isEmpty();
    }

    @Test
    public void testBuildDependencyGraphFromDeepResult_SingleEdge() {
        AdvancedScanningService service = createService();
        
        // Create a single edge: parent -> child
        TransitiveDependencyEdge edge = new TransitiveDependencyEdge(
            "com.example:parent:1.0",
            "com.example:child:2.0"
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            List.of(edge)
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            1
        );
        
        DependencyGraph graph = service.buildDependencyGraphFromDeepResult(result);
        
        assertThat(graph).isNotNull();
        assertThat(graph.getNodes()).hasSize(2);
        assertThat(graph.getEdges()).hasSize(1);
        
        // Verify nodes were created correctly
        Set<Artifact> nodes = graph.getNodes();
        assertThat(nodes).anyMatch(n -> n.groupId().equals("com.example") && n.artifactId().equals("parent"));
        assertThat(nodes).anyMatch(n -> n.groupId().equals("com.example") && n.artifactId().equals("child"));
    }

    @Test
    public void testBuildDependencyGraphFromDeepResult_MultipleEdges() {
        AdvancedScanningService service = createService();
        
        // Create multiple edges forming a chain: root -> dep1 -> dep2
        TransitiveDependencyEdge edge1 = new TransitiveDependencyEdge(
            "com.example:root:1.0",
            "com.example:dep1:1.0"
        );
        
        TransitiveDependencyEdge edge2 = new TransitiveDependencyEdge(
            "com.example:dep1:1.0",
            "com.example:dep2:1.0"
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            List.of(edge1, edge2)
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            2
        );
        
        DependencyGraph graph = service.buildDependencyGraphFromDeepResult(result);
        
        assertThat(graph).isNotNull();
        assertThat(graph.getNodes()).hasSize(3);
        assertThat(graph.getEdges()).hasSize(2);
    }

    @Test
    public void testBuildDependencyGraphFromDeepResult_DeduplicatesNodes() {
        AdvancedScanningService service = createService();
        
        // Create edges that share nodes to test deduplication
        TransitiveDependencyEdge edge1 = new TransitiveDependencyEdge(
            "com.example:root:1.0",
            "com.example:dep1:1.0"
        );
        
        TransitiveDependencyEdge edge2 = new TransitiveDependencyEdge(
            "com.example:root:1.0",
            "com.example:dep2:1.0"
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            List.of(edge1, edge2)
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            2
        );
        
        DependencyGraph graph = service.buildDependencyGraphFromDeepResult(result);
        
        assertThat(graph).isNotNull();
        // Should have 3 unique nodes (root, dep1, dep2)
        assertThat(graph.getNodes()).hasSize(3);
        assertThat(graph.getEdges()).hasSize(2);
    }

    @Test
    public void testConvertToDependencyInfo_NullInput() {
        AdvancedScanningService service = createService();
        List<DependencyInfo> infos = service.convertToDependencyInfo(null);
        
        assertThat(infos).isNotNull();
        assertThat(infos).isEmpty();
    }

    @Test
    public void testConvertToDependencyInfo_EmptyResult() {
        AdvancedScanningService service = createService();
        TransitiveDependencyProjectScanResult emptyResult = TransitiveDependencyProjectScanResult.empty();
        List<DependencyInfo> infos = service.convertToDependencyInfo(emptyResult);
        
        assertThat(infos).isNotNull();
        assertThat(infos).isEmpty();
    }

    @Test
    public void testConvertToDependencyInfo_SingleUsage() {
        AdvancedScanningService service = createService();
        
        TransitiveDependencyUsage usage = new TransitiveDependencyUsage(
            "test-artifact",
            "com.example",
            "1.0",
            null, // javaxPackage
            "high", // severity
            "upgrade", // recommendation
            "compile", // scope
            false, // transitive
            0, // depth
            null, // alternativeVersions
            ScanReason.BYTECODE_SCAN_MIXED, // scanReason
            "Mixed javax and jakarta usage detected", // detailMessage
            0.75, // confidence
            false // incompatibilityFromTransitive
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            List.of(usage),
            "maven",
            Collections.emptySet(),
            Collections.emptyList()
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            1
        );
        
        List<DependencyInfo> infos = service.convertToDependencyInfo(result);
        
        assertThat(infos).hasSize(1);
        DependencyInfo info = infos.get(0);
        assertThat(info.getGroupId()).isEqualTo("com.example");
        assertThat(info.getArtifactId()).isEqualTo("test-artifact");
        assertThat(info.getCurrentVersion()).isEqualTo("1.0");
        assertThat(info.isTransitive()).isFalse();
        assertThat(info.getDepth()).isEqualTo(0);
        assertThat(info.getScope()).isEqualTo("compile");
        assertThat(info.getMigrationStatus()).isEqualTo(DependencyMigrationStatus.REQUIRES_MANUAL_MIGRATION);
        assertThat(info.getJakartaCompatibilityStatus()).isEqualTo("requires-migration");
    }

    @Test
    public void testConvertToDependencyInfo_MultipleUsages() {
        AdvancedScanningService service = createService();
        
        TransitiveDependencyUsage usage1 = new TransitiveDependencyUsage(
            "dep1",
            "com.example",
            "1.0",
            null, // javaxPackage
            "low", // severity
            null, // recommendation
            "compile", // scope
            false, // transitive
            0, // depth
            null, // alternativeVersions
            ScanReason.BYTECODE_SCAN_JAKARTA, // scanReason - compatible
            "Pure Jakarta EE implementation", // detailMessage
            0.95, // confidence
            false // incompatibilityFromTransitive
        );
        
        TransitiveDependencyUsage usage2 = new TransitiveDependencyUsage(
            "dep2",
            "com.example",
            "2.0",
            null, // javaxPackage
            "medium", // severity
            null, // recommendation
            "compile", // scope
            true, // transitive
            1, // depth
            null, // alternativeVersions
            ScanReason.BYTECODE_SCAN_JAVAX, // scanReason - needs upgrade
            "Uses javax.* packages", // detailMessage
            0.85, // confidence
            false // incompatibilityFromTransitive
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            List.of(usage1, usage2),
            "maven",
            Collections.emptySet(),
            Collections.emptyList()
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            2
        );
        
        List<DependencyInfo> infos = service.convertToDependencyInfo(result);
        
        assertThat(infos).hasSize(2);
        
        // Verify first usage
        DependencyInfo info1 = infos.stream()
            .filter(i -> i.getArtifactId().equals("dep1"))
            .findFirst()
            .orElseThrow();
        assertThat(info1.getMigrationStatus()).isEqualTo(DependencyMigrationStatus.COMPATIBLE);
        assertThat(info1.getJakartaCompatibilityStatus()).isEqualTo("compatible");
        
        // Verify second usage
        DependencyInfo info2 = infos.stream()
            .filter(i -> i.getArtifactId().equals("dep2"))
            .findFirst()
            .orElseThrow();
        assertThat(info2.getMigrationStatus()).isEqualTo(DependencyMigrationStatus.NEEDS_UPGRADE);
        assertThat(info2.getJakartaCompatibilityStatus()).isEqualTo("upgrade-available");
        assertThat(info2.isTransitive()).isTrue();
        assertThat(info2.getDepth()).isEqualTo(1);
    }

    @Test
    public void testConvertToDependencyInfo_DeduplicatesByArtifactKey() {
        AdvancedScanningService service = createService();
        
        // Create two usages with the same artifact key (should deduplicate)
        TransitiveDependencyUsage usage1 = new TransitiveDependencyUsage(
            "dep1",
            "com.example",
            "1.0",
            null,
            "low",
            null,
            "compile",
            false,
            0,
            null
        );
        
        TransitiveDependencyUsage usage2 = new TransitiveDependencyUsage(
            "dep1",
            "com.example",
            "1.0",
            null,
            "medium",
            null,
            "compile",
            true,
            1,
            null
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            List.of(usage1, usage2),
            "maven",
            Collections.emptySet(),
            Collections.emptyList()
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            2
        );
        
        List<DependencyInfo> infos = service.convertToDependencyInfo(result);
        
        // Should deduplicate to a single entry
        assertThat(infos).hasSize(1);
        assertThat(infos.get(0).getArtifactId()).isEqualTo("dep1");
    }

    @Test
    public void testConvertToDependencyInfo_WithAlternativeVersions() {
        AdvancedScanningService service = createService();
        
        TransitiveDependencyUsage usage = new TransitiveDependencyUsage(
            "dep1",
            "com.example",
            "1.0",
            null,
            "medium",
            null,
            "compile",
            false,
            0,
            List.of("2.0", "3.0")
        );
        
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            List.of(usage),
            "maven",
            Collections.emptySet(),
            Collections.emptyList()
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1,
            1,
            1
        );
        
        List<DependencyInfo> infos = service.convertToDependencyInfo(result);
        
        assertThat(infos).hasSize(1);
        // Should set the first alternative version as recommended
        assertThat(infos.get(0).getRecommendedVersion()).isEqualTo("2.0");
    }

    @Test
    public void testTransitiveDependencyProjectScanResult_withErrorTracking() {
        // Test that project scan result properly reports error tracking fields
        TransitiveDependencyScanResult fileResult = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            Collections.emptyList(),
            "mvn command not found"
        );
        
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            List.of(fileResult),
            1, // totalBuildFilesScanned
            0, // filesWithJavaxDependencies
            0, // totalJavaxDependencies
            1, // filesWithCommandErrors
            true, // hadCommandNotFoundError
            "Build tool not found" // errorMessage
        );
        
        assertThat(result.getFilesWithCommandErrors()).isEqualTo(1);
        assertThat(result.isHadCommandNotFoundError()).isTrue();
        assertThat(result.getErrorMessage()).isEqualTo("Build tool not found");
    }

    @Test
    public void testTransitiveDependencyProjectScanResult_defaultConstructorHasNoErrors() {
        // Test that default constructor initializes error fields properly
        TransitiveDependencyProjectScanResult result = new TransitiveDependencyProjectScanResult(
            Collections.emptyList(),
            0,
            0,
            0
        );
        
        assertThat(result.getFilesWithCommandErrors()).isEqualTo(0);
        assertThat(result.isHadCommandNotFoundError()).isFalse();
        assertThat(result.getErrorMessage()).isNull();
    }

    @Test
    public void testTransitiveDependencyScanResult_hasErrorWithMessage() {
        TransitiveDependencyScanResult result = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            Collections.emptyList(),
            "Command failed"
        );
        
        assertThat(result.hasError()).isTrue();
        assertThat(result.getErrorMessage()).isEqualTo("Command failed");
    }

    @Test
    public void testTransitiveDependencyScanResult_noErrorWhenMessageNull() {
        TransitiveDependencyScanResult result = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            Collections.emptyList(),
            null
        );
        
        assertThat(result.hasError()).isFalse();
        assertThat(result.getErrorMessage()).isNull();
    }

    @Test
    public void testTransitiveDependencyScanResult_noErrorWhenMessageEmpty() {
        TransitiveDependencyScanResult result = new TransitiveDependencyScanResult(
            Path.of("pom.xml"),
            Collections.emptyList(),
            "maven",
            Collections.emptySet(),
            Collections.emptyList(),
            ""
        );
        
        assertThat(result.hasError()).isFalse();
        assertThat(result.getErrorMessage()).isEqualTo("");
    }

    @Test
    public void testScanReason_BUILD_TOOL_ERROR_Exists() {
        // Verify BUILD_TOOL_ERROR scan reason exists and can be used
        assertThat(ScanReason.BUILD_TOOL_ERROR).isNotNull();
        assertThat(ScanReason.BUILD_TOOL_ERROR.name()).isEqualTo("BUILD_TOOL_ERROR");
    }

    @Test
    public void testTransitiveDependencyUsage_withBuildToolErrorScanReason() {
        TransitiveDependencyUsage usage = new TransitiveDependencyUsage(
            "test-artifact",
            "test-group",
            "1.0",
            null, // javaxPackage
            "high", // severity
            "upgrade", // recommendation
            "compile", // scope
            false, // transitive
            0, // depth
            null, // alternativeVersions
            ScanReason.BUILD_TOOL_ERROR, // scanReason
            "Build tool command failed", // detailMessage
            0.5, // confidence
            false // incompatibilityFromTransitive
        );
        
        assertThat(usage.getScanReason()).isEqualTo(ScanReason.BUILD_TOOL_ERROR);
        assertThat(usage.getDetailMessage()).contains("Build tool");
    }

    @Test
    public void testDetermineMigrationStatus_CoversBuildToolError() {
        AdvancedScanningService service = createService();
        
        TransitiveDependencyUsage usage = new TransitiveDependencyUsage(
            "a","g","1.0",null,null,null,null,false,0,null,
            ScanReason.BUILD_TOOL_ERROR,null,0.0,false);
        
        // BUILD_TOOL_ERROR should map to a valid status (not null)
        DependencyMigrationStatus status = service.determineMigrationStatus(usage);
        assertThat(status).isNotNull();
    }

    @Test
    public void testGetLastScanResults_MapsJpaResultsCorrectly() {
        AdvancedScanningService service = createService();

        // Create a simple JPA usage
        JpaAnnotationUsage usage = new JpaAnnotationUsage(
            "javax.persistence.Entity",
            "jakarta.persistence.Entity",
            42,
            "com.example.Entity",
            "class declaration"
        );
        FileScanResult<JpaAnnotationUsage> fileResult = new FileScanResult<>(
            Path.of("/project/src/main/java/com/example/Entity.java"),
            List.of(usage),
            50
        );
        ProjectScanResult<FileScanResult<JpaAnnotationUsage>> jpaResult =
            new ProjectScanResult<>(List.of(fileResult), 1, 1, 1);

        // Build a minimal AdvancedScanSummary with only JPA populated
        AdvancedScanningService.AdvancedScanSummary summary = new AdvancedScanningService.AdvancedScanSummary(
            jpaResult,
            ProjectScanResult.empty(), // beanValidation
            ProjectScanResult.empty(), // servletJsp
            ProjectScanResult.empty(), // cdiInjection
            ProjectScanResult.empty(), // buildConfig
            ProjectScanResult.empty(), // restSoap
            null, // deprecatedApi
            null, // securityApi
            null, // jmsMessaging
            TransitiveDependencyProjectScanResult.empty(),
            null, // configFile
            null, // classloaderModule
            null, // loggingMetrics
            null, // serializationCache
            null  // thirdPartyLib
        );

        service.setCachedSummary(summary);
        ComprehensiveScanResults results = service.getLastScanResults();

        assertThat(results).isNotNull();
        assertThat(results.jpaResults()).isNotEmpty();
        assertThat(results.totalIssuesFound()).isGreaterThan(0);
        assertThat(results.summary()).isNotNull();
        assertThat(results.summary().totalFilesScanned()).isGreaterThan(0);

        // Verify the JPA result is extractable as JpaProjectScanResult
        JpaProjectScanResult jpaProjectResult = null;
        for (Object value : results.jpaResults().values()) {
            if (value instanceof JpaProjectScanResult) {
                jpaProjectResult = (JpaProjectScanResult) value;
                break;
            }
        }
        assertThat(jpaProjectResult).isNotNull();
        assertThat(jpaProjectResult.totalAnnotationsFound()).isEqualTo(1);
    }

    @Test
    public void testGetLastScanResults_NullCache_ReturnsNull() {
        AdvancedScanningService service = createService();
        // No cached summary set
        ComprehensiveScanResults results = service.getLastScanResults();
        assertThat(results).isNull();
    }
}

