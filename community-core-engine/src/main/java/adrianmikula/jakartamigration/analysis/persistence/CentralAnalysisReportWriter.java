package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.dependencyanalysis.domain.*;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * Write-path helpers for central analysis report persistence, extracted from
 * {@link CentralMigrationAnalysisStore}. All methods operate on an existing
 * {@link Connection} and throw {@link SQLException} to the caller.
 */
final class CentralAnalysisReportWriter {

    private CentralAnalysisReportWriter() {
    }

    static void saveDependencies(CentralMigrationAnalysisStore store, Connection conn, Path repositoryPath,
            DependencyAnalysisReport report, NamespaceCompatibilityMap namespaceMap) throws SQLException {
        String path = repositoryPath.toString();

        // Clear existing dependencies
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM dependencies WHERE repository_path = '" + path + "'");
        }

        // Insert all artifacts with org classification
        for (Artifact artifact : report.dependencyGraph().getNodes()) {
            Namespace namespace = namespaceMap.get(artifact);
            boolean isOrg = store.isOrgDependency(artifact.groupId());

            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT OR REPLACE INTO dependencies (
                        repository_path, group_id, artifact_id, version, scope,
                        is_direct, is_org_dependency, namespace, is_jakarta_compatible, risk_level, migration_status
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                stmt.setString(1, path);
                stmt.setString(2, artifact.groupId());
                stmt.setString(3, artifact.artifactId());
                stmt.setString(4, artifact.version());
                stmt.setString(5, artifact.scope());
                stmt.setBoolean(6, !artifact.transitive());
                stmt.setBoolean(7, isOrg);
                stmt.setString(8, namespace.name());
                stmt.setBoolean(9, namespace == Namespace.JAKARTA);
                stmt.setString(10, determineRiskLevel(namespace));
                stmt.setString(11, determineMigrationStatus(namespace));
                stmt.executeUpdate();
            }

            // If it's an organization dependency and this is an org repo, or if it's a
            // direct org dependency,
            // track it globally to enable cross-repository visibility.
            if (isOrg) {
                store.repositoryStore.upsertOrgDependencyInternal(conn,
                        artifact.groupId(),
                        artifact.artifactId(),
                        artifact.version(),
                        false, // isAnalyzed set to false until proven otherwise
                        path,
                        namespace == Namespace.JAKARTA,
                        determineMigrationStatus(namespace));
            }
        }
    }

    static void saveDependencyEdges(Connection conn, Path repositoryPath, DependencyAnalysisReport report)
            throws SQLException {
        String path = repositoryPath.toString();

        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM dependency_edges WHERE repository_path = '" + path + "'");
        }

        for (Dependency dep : report.dependencyGraph().getEdges()) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT INTO dependency_edges (repository_path, from_group_id, from_artifact_id, to_group_id, to_artifact_id)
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

    static void saveBlockers(Connection conn, Path repositoryPath, long reportId, List<Blocker> blockers)
            throws SQLException {
        String path = repositoryPath.toString();

        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM blockers WHERE repository_path = '" + path + "'");
        }

        for (Blocker blocker : blockers) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT INTO blockers (repository_path, analysis_report_id, blocker_type, description, affected_artifact, confidence)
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

    static void saveRecommendations(Connection conn, Path repositoryPath, long reportId,
            List<VersionRecommendation> recommendations) throws SQLException {
        String path = repositoryPath.toString();

        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DELETE FROM recommendations WHERE repository_path = '" + path + "'");
        }

        for (VersionRecommendation rec : recommendations) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT INTO recommendations (repository_path, analysis_report_id, category, priority, description, action, estimated_effort)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """)) {
                stmt.setString(1, path);
                stmt.setLong(2, reportId);
                stmt.setString(3, rec.currentArtifact().groupId() + ":" + rec.currentArtifact().artifactId());
                stmt.setString(4, rec.compatibilityScore() > 0.8 ? "high" : "medium");
                stmt.setString(5,
                        "Upgrade " + rec.currentArtifact().groupId() + ":" + rec.currentArtifact().artifactId() +
                                " from " + rec.currentArtifact().version() + " to " +
                                (rec.recommendedArtifact() != null ? rec.recommendedArtifact().version() : "latest"));
                stmt.setString(6, "Update dependency version in pom.xml/build.gradle");
                stmt.setString(7, rec.compatibilityScore() > 0.8 ? "low" : "medium");
                stmt.executeUpdate();
            }
        }
    }

    private static String determineRiskLevel(Namespace namespace) {
        return switch (namespace) {
            case JAKARTA -> "LOW";
            case JAVAX, MIXED -> "HIGH";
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
