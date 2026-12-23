package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.dependencyanalysis.domain.*;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Analysis report persistence operations for {@link CentralMigrationAnalysisStore}.
 * Handles saving/loading analysis reports and querying dependencies across all
 * repositories. Extracted to keep the store under the file-size limit.
 * Write-path helpers live in {@link CentralAnalysisReportWriter}.
 */
@Slf4j
final class CentralAnalysisReportStore {

    private final CentralMigrationAnalysisStore store;

    CentralAnalysisReportStore(CentralMigrationAnalysisStore store) {
        this.store = store;
    }

    // ==================== Analysis Report Operations ====================

    /**
     * Saves a complete dependency analysis report.
     */
    void saveAnalysisReport(Path repositoryPath, DependencyAnalysisReport report, boolean isOrgRepo) {
        // Register/update repository to satisfy foreign keys
        store.registerRepository(repositoryPath, isOrgRepo);

        try (Connection conn = store.getConnection()) {
            conn.setAutoCommit(false);

            // Save raw report as JSON
            String rawReportJson = store.objectMapper.toJson(report);
            NamespaceCompatibilityMap namespaceMap = report.namespaceMap();

            // Count org dependencies
            long orgDepsCount = report.dependencyGraph().getNodes().stream()
                    .filter(a -> store.isOrgDependency(a.groupId()))
                    .count();

            // Insert analysis report
            long reportId;
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO analysis_reports (
                        repository_path, total_dependencies, direct_dependencies,
                        transitive_dependencies, org_dependencies,
                        jakarta_ready_count, needs_migration_count,
                        blocked_count, readiness_score, risk_level, raw_report
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {

                Set<Artifact> allArtifacts = report.dependencyGraph().getNodes();
                stmt.setString(1, repositoryPath.toString());
                stmt.setInt(2, allArtifacts.size());
                stmt.setInt(3, (int) allArtifacts.stream().filter(a -> !a.transitive()).count());
                stmt.setInt(4, (int) allArtifacts.stream().filter(a -> a.transitive()).count());
                stmt.setInt(5, (int) orgDepsCount);
                stmt.setInt(6, countJakartaReady(allArtifacts, namespaceMap));
                stmt.setInt(7, countNeedsMigration(allArtifacts, namespaceMap));
                stmt.setInt(8, report.blockers().size());
                stmt.setDouble(9, report.readinessScore().score());
                stmt.setString(10, riskLevelFromScore(report.riskAssessment().riskScore()));
                stmt.setString(11, rawReportJson);
                stmt.executeUpdate();
            }

            // Get the last inserted row id for SQLite
            try (Statement stmt = conn.createStatement();
                    ResultSet rs = stmt.executeQuery("SELECT last_insert_rowid()")) {
                reportId = rs.next() ? rs.getLong(1) : -1;
            }

            // Save dependencies with org classification
            CentralAnalysisReportWriter.saveDependencies(store, conn, repositoryPath, report, namespaceMap);

            // Save dependency edges
            CentralAnalysisReportWriter.saveDependencyEdges(conn, repositoryPath, report);

            // Save blockers
            CentralAnalysisReportWriter.saveBlockers(conn, repositoryPath, reportId, report.blockers());

            // Save recommendations
            CentralAnalysisReportWriter.saveRecommendations(conn, repositoryPath, reportId,
                    report.recommendations());

            // Update last analyzed timestamp
            try (PreparedStatement stmt = conn.prepareStatement("""
                    UPDATE repositories SET last_analyzed_at = datetime('now')
                    WHERE repository_path = ?
                    """)) {
                stmt.setString(1, repositoryPath.toString());
                stmt.executeUpdate();
            }

            conn.commit();
            log.info("Saved analysis report for repository: {}", repositoryPath);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to save analysis report", e);
        }
    }

    /**
     * Gets the latest dependency analysis report for a repository.
     */
    DependencyAnalysisReport getLatestAnalysisReport(Path repositoryPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT raw_report FROM analysis_reports
                        WHERE repository_path = ?
                        ORDER BY analysis_time DESC LIMIT 1
                        """)) {
            stmt.setString(1, repositoryPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String rawReportJson = rs.getString("raw_report");
                    if (rawReportJson != null && !rawReportJson.isEmpty()) {
                        return store.objectMapper.fromJson(rawReportJson, DependencyAnalysisReport.class);
                    }
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get latest analysis report", e);
        }
        return null;
    }

    // ==================== Dependency Operations ====================

    /**
     * Gets all dependencies for a repository.
     */
    List<CentralMigrationAnalysisStore.DependencyInfo> getDependencies(Path repositoryPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM dependencies WHERE repository_path = ? ORDER BY group_id, artifact_id
                        """)) {
            stmt.setString(1, repositoryPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                List<CentralMigrationAnalysisStore.DependencyInfo> deps = new ArrayList<>();
                while (rs.next()) {
                    String namespace = rs.getBoolean("is_org_dependency") ? "INTERNAL" : "EXTERNAL";
                    deps.add(new CentralMigrationAnalysisStore.DependencyInfo(
                            rs.getString("group_id"),
                            rs.getString("artifact_id"),
                            rs.getString("version"),
                            rs.getString("scope"),
                            namespace,
                            rs.getString("namespace"),
                            rs.getBoolean("is_jakarta_compatible"),
                            rs.getString("risk_level"),
                            rs.getString("migration_status")));
                }
                return deps;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get dependencies", e);
        }
    }

    /**
     * Gets all dependencies across all repositories.
     */
    List<CentralMigrationAnalysisStore.DependencyInfo> getAllDependencies() {
        try (Connection conn = store.getConnection();
                Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery("""
                        SELECT * FROM dependencies ORDER BY repository_path, group_id, artifact_id
                        """)) {
            List<CentralMigrationAnalysisStore.DependencyInfo> deps = new ArrayList<>();
            while (rs.next()) {
                String namespace = rs.getBoolean("is_org_dependency") ? "INTERNAL" : "EXTERNAL";
                deps.add(new CentralMigrationAnalysisStore.DependencyInfo(
                        rs.getString("group_id"),
                        rs.getString("artifact_id"),
                        rs.getString("version"),
                        rs.getString("scope"),
                        namespace,
                        rs.getString("namespace"),
                        rs.getBoolean("is_jakarta_compatible"),
                        rs.getString("risk_level"),
                        rs.getString("migration_status")));
            }
            return deps;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get all dependencies", e);
        }
    }

    // ==================== Utility Methods ====================

    private int countJakartaReady(Set<Artifact> artifacts, NamespaceCompatibilityMap namespaceMap) {
        return (int) artifacts.stream()
                .filter(a -> namespaceMap.get(a) == Namespace.JAKARTA)
                .count();
    }

    private int countNeedsMigration(Set<Artifact> artifacts, NamespaceCompatibilityMap namespaceMap) {
        return (int) artifacts.stream()
                .filter(a -> {
                    Namespace ns = namespaceMap.get(a);
                    return ns == Namespace.JAVAX || ns == Namespace.MIXED;
                })
                .count();
    }

    private String riskLevelFromScore(double score) {
        if (score < 0.3)
            return "LOW";
        if (score < 0.7)
            return "MEDIUM";
        return "HIGH";
    }
}
