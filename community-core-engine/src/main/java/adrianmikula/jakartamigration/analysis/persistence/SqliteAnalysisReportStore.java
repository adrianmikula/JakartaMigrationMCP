package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.dependencyanalysis.domain.*;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Analysis report persistence operations for {@link SqliteMigrationAnalysisStore}.
 * Handles saving/loading analysis reports and querying dependencies, blockers,
 * and recommendations. Extracted to keep the store under the file-size limit.
 * Write-path helpers live in {@link SqliteAnalysisReportWriter}.
 */
@Slf4j
final class SqliteAnalysisReportStore {

    private final SqliteMigrationAnalysisStore store;

    SqliteAnalysisReportStore(SqliteMigrationAnalysisStore store) {
        this.store = store;
    }

    // ==================== Analysis Report Operations ====================

    /**
     * Saves a complete dependency analysis report.
     */
    void saveAnalysisReport(Path projectPath, DependencyAnalysisReport report) {
        try (Connection conn = store.getConnection()) {
            conn.setAutoCommit(false);

            // Upsert project
            SqliteAnalysisReportWriter.upsertProject(conn, projectPath);

            // Save raw report as JSON for full state recovery
            String rawReportJson = store.objectMapper.toJson(report);

            // Get namespace info from map
            NamespaceCompatibilityMap namespaceMap = report.namespaceMap();

            // Insert analysis report
            long reportId;
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO analysis_reports (
                        project_path, total_dependencies, direct_dependencies,
                        transitive_dependencies, jakarta_ready_count, needs_migration_count,
                        blocked_count, readiness_score, risk_level, raw_report
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {

                Set<Artifact> allArtifacts = report.dependencyGraph().getNodes();
                stmt.setString(1, projectPath.toString());
                stmt.setInt(2, allArtifacts.size());
                stmt.setInt(3, allArtifacts.size()); // Simplified - count all as direct
                stmt.setInt(4, allArtifacts.size());
                stmt.setInt(5, countJakartaReady(allArtifacts, namespaceMap));
                stmt.setInt(6, countNeedsMigration(allArtifacts, namespaceMap));
                stmt.setInt(7, report.blockers().size());
                stmt.setDouble(8, report.readinessScore().score());
                stmt.setString(9, riskLevelFromScore(report.riskAssessment().riskScore()));
                stmt.setString(10, rawReportJson);
                stmt.executeUpdate();
            }

            // Get the last inserted row id for SQLite
            try (Statement stmt = conn.createStatement();
                    ResultSet rs = stmt.executeQuery("SELECT last_insert_rowid()")) {
                reportId = rs.next() ? rs.getLong(1) : -1;
            }

            // Save dependencies
            SqliteAnalysisReportWriter.saveDependencies(conn, projectPath, report, namespaceMap);

            // Save dependency edges
            SqliteAnalysisReportWriter.saveDependencyEdges(conn, projectPath, report);

            // Save blockers
            SqliteAnalysisReportWriter.saveBlockers(conn, projectPath, reportId, report.blockers());

            // Save recommendations
            SqliteAnalysisReportWriter.saveRecommendations(conn, projectPath, reportId, report.recommendations());

            // Update last analyzed timestamp
            SqliteAnalysisReportWriter.updateMetadata(conn, "last_analyzed_" + projectPath.toString(),
                    Instant.now().toString());

            conn.commit();
            log.info("Saved analysis report for project: {}", projectPath);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to save analysis report", e);
        }
    }

    /**
     * Loads the latest analysis report for a project.
     */
    Optional<DependencyAnalysisReport> loadLatestAnalysisReport(Path projectPath) {
        try (Connection conn = store.getConnection()) {
            // Try to load from raw JSON first
            try (PreparedStatement stmt = conn.prepareStatement("""
                    SELECT raw_report FROM analysis_reports
                    WHERE project_path = ?
                    ORDER BY analysis_time DESC LIMIT 1
                    """)) {
                stmt.setString(1, projectPath.toString());
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        String rawJson = rs.getString("raw_report");
                        return Optional.of(store.objectMapper.fromJson(rawJson, DependencyAnalysisReport.class));
                    }
                }
            }
            return Optional.empty();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to load analysis report", e);
        }
    }

    /**
     * Gets analysis summary without full report.
     */
    Optional<SqliteMigrationAnalysisStore.AnalysisSummary> getAnalysisSummary(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM analysis_reports
                        WHERE project_path = ?
                        ORDER BY analysis_time DESC LIMIT 1
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String lastTime = rs.getString("analysis_time");
                    return Optional.of(new SqliteMigrationAnalysisStore.AnalysisSummary(
                            rs.getInt("total_dependencies"),
                            rs.getInt("direct_dependencies"),
                            rs.getInt("jakarta_ready_count"),
                            rs.getInt("needs_migration_count"),
                            rs.getInt("blocked_count"),
                            rs.getDouble("readiness_score"),
                            rs.getString("risk_level"),
                            lastTime != null
                                    ? Instant.parse(lastTime.replace(" ", "T") + (lastTime.contains("T") ? "" : "Z"))
                                    : Instant.now()));
                }
            }
            return Optional.empty();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get analysis summary", e);
        }
    }

    // ==================== Dependency Operations ====================

    /**
     * Gets all dependencies for a project.
     */
    List<SqliteMigrationAnalysisStore.DependencyInfo> getDependencies(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM dependencies WHERE project_path = ? ORDER BY group_id, artifact_id
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                List<SqliteMigrationAnalysisStore.DependencyInfo> deps = new ArrayList<>();
                while (rs.next()) {
                    deps.add(new SqliteMigrationAnalysisStore.DependencyInfo(
                            rs.getString("group_id"),
                            rs.getString("artifact_id"),
                            rs.getString("version"),
                            rs.getString("scope"),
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
     * Gets dependencies that need migration (non-Jakarta compatible).
     */
    List<SqliteMigrationAnalysisStore.DependencyInfo> getDependenciesNeedingMigration(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM dependencies
                        WHERE project_path = ? AND (is_jakarta_compatible = FALSE OR is_jakarta_compatible IS NULL)
                        ORDER BY risk_level, group_id, artifact_id
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                List<SqliteMigrationAnalysisStore.DependencyInfo> deps = new ArrayList<>();
                while (rs.next()) {
                    deps.add(new SqliteMigrationAnalysisStore.DependencyInfo(
                            rs.getString("group_id"),
                            rs.getString("artifact_id"),
                            rs.getString("version"),
                            rs.getString("scope"),
                            rs.getString("namespace"),
                            rs.getBoolean("is_jakarta_compatible"),
                            rs.getString("risk_level"),
                            rs.getString("migration_status")));
                }
                return deps;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get dependencies needing migration", e);
        }
    }

    // ==================== Blocker Operations ====================

    /**
     * Gets all blockers for a project.
     */
    List<SqliteMigrationAnalysisStore.StoredBlocker> getBlockers(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM blockers WHERE project_path = ? ORDER BY confidence DESC
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                List<SqliteMigrationAnalysisStore.StoredBlocker> blockers = new ArrayList<>();
                while (rs.next()) {
                    blockers.add(new SqliteMigrationAnalysisStore.StoredBlocker(
                            rs.getString("blocker_type"),
                            rs.getString("description"),
                            rs.getString("affected_artifact"),
                            rs.getDouble("confidence")));
                }
                return blockers;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get blockers", e);
        }
    }

    // ==================== Recommendation Operations ====================

    /**
     * Gets all recommendations for a project.
     */
    List<SqliteMigrationAnalysisStore.StoredRecommendation> getRecommendations(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM recommendations WHERE project_path = ? ORDER BY priority, created_at DESC
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                List<SqliteMigrationAnalysisStore.StoredRecommendation> recs = new ArrayList<>();
                while (rs.next()) {
                    recs.add(new SqliteMigrationAnalysisStore.StoredRecommendation(
                            rs.getString("category"),
                            rs.getString("priority"),
                            rs.getString("description"),
                            rs.getString("action"),
                            rs.getString("estimated_effort")));
                }
                return recs;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get recommendations", e);
        }
    }

    // ==================== Utility Operations ====================

    /**
     * Checks if analysis data exists for a project.
     */
    boolean hasAnalysisData(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT 1 FROM analysis_reports WHERE project_path = ? LIMIT 1
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to check analysis data", e);
        }
    }

    /**
     * Gets the last analysis timestamp.
     */
    Optional<Instant> getLastAnalysisTime(Path projectPath) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT MAX(analysis_time) as last_time FROM analysis_reports WHERE project_path = ?
                        """)) {
            stmt.setString(1, projectPath.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String lastTime = rs.getString("last_time");
                    if (lastTime != null) {
                        return Optional
                                .of(Instant.parse(lastTime.replace(" ", "T") + (lastTime.contains("T") ? "" : "Z")));
                    }
                }
            }
            return Optional.empty();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get last analysis time", e);
        }
    }

    /**
     * Clears all analysis data for a project.
     */
    boolean clearAnalysisData(Path projectPath) {
        try (Connection conn = store.getConnection()) {
            conn.setAutoCommit(false);
            String path = projectPath.toString();

            try (Statement stmt = conn.createStatement()) {
                stmt.execute("DELETE FROM migration_phases WHERE plan_id IN " +
                        "(SELECT id FROM migration_plans WHERE project_path = '" + path + "')");
                stmt.execute("DELETE FROM migration_plans WHERE project_path = '" + path + "'");
                stmt.execute("DELETE FROM blockers WHERE project_path = '" + path + "'");
                stmt.execute("DELETE FROM recommendations WHERE project_path = '" + path + "'");
                stmt.execute("DELETE FROM dependency_edges WHERE project_path = '" + path + "'");
                stmt.execute("DELETE FROM dependencies WHERE project_path = '" + path + "'");
                stmt.execute("DELETE FROM analysis_reports WHERE project_path = '" + path + "'");
                stmt.execute("DELETE FROM projects WHERE project_path = '" + path + "'");
            }

            conn.commit();
            log.info("Cleared all analysis data for project: {}", projectPath);
            return true;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to clear analysis data", e);
        }
    }

    // ==================== Private Helper Methods ====================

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
