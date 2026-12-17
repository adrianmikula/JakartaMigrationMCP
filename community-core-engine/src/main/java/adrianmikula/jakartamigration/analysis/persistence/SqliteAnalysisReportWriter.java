package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.dependencyanalysis.domain.*;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * Write-path helpers for analysis report persistence, extracted from
 * {@link SqliteAnalysisReportStore}. All methods operate on an existing
 * {@link Connection} and throw {@link SQLException} to the caller.
 */
final class SqliteAnalysisReportWriter {

    private SqliteAnalysisReportWriter() {
    }

    static void upsertProject(Connection conn, Path projectPath) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("""
                INSERT INTO projects (project_path, name, last_analyzed_at)
                VALUES (?, ?, datetime('now'))
                ON CONFLICT(project_path) DO UPDATE SET last_analyzed_at = datetime('now')
                """)) {
            stmt.setString(1, projectPath.toString());
            stmt.setString(2, projectPath.getFileName().toString());
            stmt.executeUpdate();
        }
    }

    static void saveDependencies(Connection conn, Path projectPath, DependencyAnalysisReport report,
            NamespaceCompatibilityMap namespaceMap) throws SQLException {
        String path = projectPath.toString();

        // Clear existing dependencies
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM dependencies WHERE project_path = '" + path + "'");
        }

        // Insert all artifacts from the graph
        for (Artifact artifact : report.dependencyGraph().getNodes()) {
            Namespace namespace = namespaceMap.get(artifact);
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO dependencies (
                        project_path, group_id, artifact_id, version, scope,
                        is_direct, namespace, is_jakarta_compatible, risk_level, migration_status
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                stmt.setString(1, path);
                stmt.setString(2, artifact.groupId());
                stmt.setString(3, artifact.artifactId());
                stmt.setString(4, artifact.version());
                stmt.setString(5, artifact.scope());
                stmt.setBoolean(6, !artifact.transitive());
                stmt.setString(7, namespace.name());
                stmt.setBoolean(8, namespace == Namespace.JAKARTA);
                stmt.setString(9, determineRiskLevel(namespace));
                stmt.setString(10, determineMigrationStatus(namespace));
                stmt.executeUpdate();
            }
        }
    }

    static void saveDependencyEdges(Connection conn, Path projectPath, DependencyAnalysisReport report)
            throws SQLException {
        String path = projectPath.toString();

        // Clear existing edges
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM dependency_edges WHERE project_path = '" + path + "'");
        }

        // Insert edges from the graph
        for (Dependency dep : report.dependencyGraph().getEdges()) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT INTO dependency_edges (project_path, from_group_id, from_artifact_id, to_group_id, to_artifact_id)
                            VALUES (?, ?, ?, ?, ?)
                            """)) {
                stmt.setString(1, path);
                stmt.setString(2, dep.from().groupId());
                stmt.setString(3, dep.from().artifactId());
                stmt.setString(4, dep.to().groupId());
                stmt.setString(5, dep.to().artifactId());
                stmt.executeUpdate();
            }
        }
    }

    static void saveBlockers(Connection conn, Path projectPath, long reportId, List<Blocker> blockers)
            throws SQLException {
        String path = projectPath.toString();

        // Clear existing blockers
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM blockers WHERE project_path = '" + path + "'");
        }

        for (Blocker blocker : blockers) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT INTO blockers (project_path, analysis_report_id, blocker_type, description, affected_artifact, confidence)
                            VALUES (?, ?, ?, ?, ?, ?)
                            """)) {
                stmt.setString(1, path);
                stmt.setLong(2, reportId);
                stmt.setString(3, blocker.type().name());
                stmt.setString(4, blocker.reason());
                stmt.setString(5, blocker.artifact().toCoordinate());
                stmt.setDouble(6, blocker.confidence());
                stmt.executeUpdate();
            }
        }
    }

    static void saveRecommendations(Connection conn, Path projectPath, long reportId,
            List<VersionRecommendation> recommendations) throws SQLException {
        String path = projectPath.toString();

        // Clear existing recommendations
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM recommendations WHERE project_path = '" + path + "'");
        }

        for (VersionRecommendation rec : recommendations) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT INTO recommendations (project_path, analysis_report_id, category, priority, description, action, estimated_effort)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """)) {
                stmt.setString(1, path);
                stmt.setLong(2, reportId);
                stmt.setString(3, rec.currentArtifact().groupId() + ":" + rec.currentArtifact().artifactId());
                stmt.setString(4, rec.compatibilityScore() > 0.8 ? "high" : "medium");
                stmt.setString(5,
                        "Upgrade " + rec.currentArtifact().groupId() + ":" + rec.currentArtifact().artifactId()
                                + " from " + rec.currentArtifact().version() + " to "
                                + (rec.recommendedArtifact() != null ? rec.recommendedArtifact().version() : "latest"));
                stmt.setString(6, "Update dependency version in pom.xml/build.gradle");
                stmt.setString(7, rec.compatibilityScore() > 0.8 ? "low" : "medium");
                stmt.executeUpdate();
            }
        }
    }

    static void updateMetadata(Connection conn, String key, String value) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("""
                INSERT OR REPLACE INTO metadata (key, value, updated_at) VALUES (?, ?, datetime('now'))
                """)) {
            stmt.setString(1, key);
            stmt.setString(2, value);
            stmt.executeUpdate();
        }
    }

    private static String determineRiskLevel(Namespace namespace) {
        return switch (namespace) {
            case JAKARTA -> "LOW";
            case JAVAX -> "HIGH";
            case MIXED -> "HIGH";
            case UNKNOWN -> "MEDIUM";
        };
    }

    private static String determineMigrationStatus(Namespace namespace) {
        return switch (namespace) {
            case JAKARTA -> "READY";
            case JAVAX, MIXED -> "NEEDS_MIGRATION";
            case UNKNOWN -> "UNKNOWN";
        };
    }
}
