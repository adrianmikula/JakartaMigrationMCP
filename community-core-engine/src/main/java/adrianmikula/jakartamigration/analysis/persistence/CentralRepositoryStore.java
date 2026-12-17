package adrianmikula.jakartamigration.analysis.persistence;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Repository-scoped persistence for {@link CentralMigrationAnalysisStore}.
 * Handles the repositories, org_dependencies, and plugin_state tables.
 * Extracted to keep the store under the file-size limit.
 */
@Slf4j
final class CentralRepositoryStore {

    private final CentralMigrationAnalysisStore store;

    CentralRepositoryStore(CentralMigrationAnalysisStore store) {
        this.store = store;
    }

    // ==================== Repository Operations ====================

    /**
     * Registers a repository for tracking.
     */
    void registerRepository(Path repositoryPath, boolean isOrgRepo) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO repositories (repository_path, repository_name, is_org_repo, last_analyzed_at)
                    VALUES (?, ?, ?, datetime('now'))
                    ON CONFLICT(repository_path) DO UPDATE SET
                        repository_name = excluded.repository_name,
                        is_org_repo = excluded.is_org_repo,
                        last_analyzed_at = datetime('now')
                    """)) {
                stmt.setString(1, repositoryPath.toString());
                stmt.setString(2, repositoryPath.getFileName().toString());
                stmt.setBoolean(3, isOrgRepo);
                stmt.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to register repository", e);
        }
    }

    /**
     * Gets all registered repositories.
     */
    List<CentralMigrationAnalysisStore.RepositoryInfo> getRepositories() {
        try (Connection conn = store.getConnection();
                Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery("""
                        SELECT * FROM repositories ORDER BY last_analyzed_at DESC
                        """)) {
            List<CentralMigrationAnalysisStore.RepositoryInfo> repos = new ArrayList<>();
            while (rs.next()) {
                String lastAnalyzed = rs.getString("last_analyzed_at");
                repos.add(new CentralMigrationAnalysisStore.RepositoryInfo(
                        rs.getString("repository_path"),
                        rs.getString("repository_name"),
                        rs.getBoolean("is_org_repo"),
                        lastAnalyzed != null
                                ? Instant
                                        .parse(lastAnalyzed.replace(" ", "T") + (lastAnalyzed.contains("T") ? "" : "Z"))
                                : null));
            }
            return repos;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get repositories", e);
        }
    }

    // ==================== Org Dependency Operations ====================

    /**
     * Saves an organization dependency that needs to be tracked across
     * repositories.
     */
    void saveOrgDependency(String groupId, String artifactId, String version,
            boolean isAnalyzed, String sourceRepositoryPath) {
        try (Connection conn = store.getConnection()) {
            upsertOrgDependencyInternal(conn, groupId, artifactId, version, isAnalyzed, sourceRepositoryPath, false,
                    "PENDING");
            conn.commit();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to save org dependency", e);
        }
    }

    void upsertOrgDependencyInternal(Connection conn, String groupId, String artifactId, String version,
            boolean isAnalyzed, String sourceRepositoryPath, boolean jakartaReady, String migrationStatus)
            throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(
                """
                        INSERT INTO org_dependencies (
                            group_id, artifact_id, version, source_repository_id,
                            is_analyzed, analyzed_at, jakarta_ready, migration_status
                        )
                        VALUES (?, ?, ?, (SELECT id FROM repositories WHERE repository_path = ?), ?, datetime('now'), ?, ?)
                        ON CONFLICT(group_id, artifact_id, version) DO UPDATE SET
                            is_analyzed = excluded.is_analyzed,
                            jakarta_ready = excluded.jakarta_ready,
                            migration_status = excluded.migration_status,
                            updated_at = datetime('now')
                        """)) {
            stmt.setString(1, groupId);
            stmt.setString(2, artifactId);
            stmt.setString(3, version);
            stmt.setString(4, sourceRepositoryPath);
            stmt.setBoolean(5, isAnalyzed);
            stmt.setBoolean(6, jakartaReady);
            stmt.setString(7, migrationStatus);
            stmt.executeUpdate();
        }
    }

    /**
     * Gets all organization dependencies.
     */
    List<CentralMigrationAnalysisStore.OrgDependencyInfo> getOrgDependencies() {
        try (Connection conn = store.getConnection();
                Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery("""
                        SELECT od.*, r.repository_path as source_repo
                        FROM org_dependencies od
                        LEFT JOIN repositories r ON od.source_repository_id = r.id
                        ORDER BY od.group_id, od.artifact_id
                        """)) {
            List<CentralMigrationAnalysisStore.OrgDependencyInfo> deps = new ArrayList<>();
            while (rs.next()) {
                String analyzedAtStr = rs.getString("analyzed_at");
                deps.add(new CentralMigrationAnalysisStore.OrgDependencyInfo(
                        rs.getString("group_id"),
                        rs.getString("artifact_id"),
                        rs.getString("version"),
                        rs.getString("source_repo"),
                        rs.getBoolean("is_analyzed"),
                        analyzedAtStr != null
                                ? Instant.parse(
                                        analyzedAtStr.replace(" ", "T") + (analyzedAtStr.contains("T") ? "" : "Z"))
                                : null,
                        rs.getBoolean("jakarta_ready"),
                        rs.getString("migration_status")));
            }
            return deps;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get org dependencies", e);
        }
    }

    /**
     * Gets organization dependencies that haven't been analyzed yet.
     */
    List<CentralMigrationAnalysisStore.OrgDependencyInfo> getUnanalyzedOrgDependencies() {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT od.*, r.repository_path as source_repo
                        FROM org_dependencies od
                        LEFT JOIN repositories r ON od.source_repository_id = r.id
                        WHERE od.is_analyzed = FALSE
                        ORDER BY od.group_id, od.artifact_id
                        """)) {
            try (ResultSet rs = stmt.executeQuery()) {
                List<CentralMigrationAnalysisStore.OrgDependencyInfo> deps = new ArrayList<>();
                while (rs.next()) {
                    deps.add(new CentralMigrationAnalysisStore.OrgDependencyInfo(
                            rs.getString("group_id"),
                            rs.getString("artifact_id"),
                            rs.getString("version"),
                            rs.getString("source_repo"),
                            rs.getBoolean("is_analyzed"),
                            null,
                            rs.getBoolean("jakarta_ready"),
                            rs.getString("migration_status")));
                }
                return deps;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get unanalyzed org dependencies", e);
        }
    }

    /**
     * Marks an organization dependency as analyzed.
     */
    void markOrgDependencyAnalyzed(String groupId, String artifactId, String version,
            boolean isAnalyzed, String migrationStatus) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    UPDATE org_dependencies
                    SET is_analyzed = ?,
                        analyzed_at = datetime('now'),
                        migration_status = ?,
                        updated_at = datetime('now')
                    WHERE group_id = ? AND artifact_id = ? AND version = ?
                    """)) {
                stmt.setBoolean(1, isAnalyzed);
                stmt.setString(2, migrationStatus);
                stmt.setString(3, groupId);
                stmt.setString(4, artifactId);
                stmt.setString(5, version);
                stmt.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to mark org dependency analyzed", e);
        }
    }

    // ==================== Plugin State Operations ====================

    /**
     * Saves arbitrary JSON state for the plugin.
     */
    void savePluginState(Path repositoryPath, String stateKey, String stateJson) {
        // Ensure repository exists before referencing it
        store.registerRepository(repositoryPath, false);

        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        INSERT INTO plugin_state (repository_path, state_key, state_json, updated_at)
                        VALUES (?, ?, ?, datetime('now'))
                        ON CONFLICT(repository_path, state_key) DO UPDATE SET
                            state_json = excluded.state_json,
                            updated_at = datetime('now')
                        """)) {
            stmt.setString(1, repositoryPath.toString());
            stmt.setString(2, stateKey);
            stmt.setString(3, stateJson);
            stmt.executeUpdate();
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to save plugin state", e);
        }
    }

    /**
     * Retrieves arbitrary JSON state for the plugin.
     */
    String getPluginState(Path repositoryPath, String stateKey) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT state_json FROM plugin_state
                        WHERE repository_path = ? AND state_key = ?
                        """)) {
            stmt.setString(1, repositoryPath.toString());
            stmt.setString(2, stateKey);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("state_json");
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get plugin state", e);
        }
        return null;
    }
}
