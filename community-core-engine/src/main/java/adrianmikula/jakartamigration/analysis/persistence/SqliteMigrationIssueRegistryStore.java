package adrianmikula.jakartamigration.analysis.persistence;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Migration issues registry persistence for {@link SqliteMigrationAnalysisStore}.
 * Maps scanner types to UI tabs, namespaces, and refactor recipes. Extracted to
 * keep the store under the file-size limit.
 */
@Slf4j
final class SqliteMigrationIssueRegistryStore {

    private final SqliteMigrationAnalysisStore store;

    SqliteMigrationIssueRegistryStore(SqliteMigrationAnalysisStore store) {
        this.store = store;
    }

    // ==================== Migration Issues Registry Operations
    // ====================

    /**
     * Registers a new scanner type in the migration issues registry.
     * This maps scanner types to their UI tab, namespaces, and refactor recipe.
     */
    void registerMigrationIssueType(
            String scannerType,
            String uiTabName,
            String legacyNamespace,
            String targetNamespace,
            String refactorRecipe,
            String description,
            String anticipatedErrorMessages,
            String solutionHint,
            boolean isPremium) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement(
                    """
                            INSERT OR REPLACE INTO migration_issues_registry
                            (scanner_type, ui_tab_name, legacy_namespace, target_namespace, refactor_recipe, description, anticipated_error_messages, solution_hint, is_premium)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """)) {
                stmt.setString(1, scannerType);
                stmt.setString(2, uiTabName);
                stmt.setString(3, legacyNamespace);
                stmt.setString(4, targetNamespace);
                stmt.setString(5, refactorRecipe);
                stmt.setString(6, description);
                stmt.setString(7, anticipatedErrorMessages);
                stmt.setString(8, solutionHint);
                stmt.setBoolean(9, isPremium);
                stmt.executeUpdate();
                conn.commit();
                log.info("Registered migration issue type: {}", scannerType);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to register migration issue type: " + scannerType, e);
        }
    }

    /**
     * Gets all registered migration issue types.
     */
    List<SqliteMigrationAnalysisStore.MigrationIssueRegistry> getRegisteredIssueTypes() {
        List<SqliteMigrationAnalysisStore.MigrationIssueRegistry> results = new ArrayList<>();
        try (Connection conn = store.getConnection()) {
            try (Statement stmt = conn.createStatement();
                    ResultSet rs = stmt.executeQuery("SELECT * FROM migration_issues_registry")) {
                while (rs.next()) {
                    results.add(new SqliteMigrationAnalysisStore.MigrationIssueRegistry(
                            rs.getLong("id"),
                            rs.getString("scanner_type"),
                            rs.getString("ui_tab_name"),
                            rs.getString("legacy_namespace"),
                            rs.getString("target_namespace"),
                            rs.getString("refactor_recipe"),
                            rs.getString("description"),
                            rs.getString("anticipated_error_messages"),
                            rs.getString("solution_hint"),
                            rs.getBoolean("is_premium")));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get registered issue types", e);
        }
        return results;
    }

    /**
     * Gets a registered issue type by scanner type.
     */
    Optional<SqliteMigrationAnalysisStore.MigrationIssueRegistry> getRegistryByScannerType(String scannerType) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn
                    .prepareStatement("SELECT * FROM migration_issues_registry WHERE scanner_type = ?")) {
                stmt.setString(1, scannerType);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(new SqliteMigrationAnalysisStore.MigrationIssueRegistry(
                                rs.getLong("id"),
                                rs.getString("scanner_type"),
                                rs.getString("ui_tab_name"),
                                rs.getString("legacy_namespace"),
                                rs.getString("target_namespace"),
                                rs.getString("refactor_recipe"),
                                rs.getString("description"),
                                rs.getString("anticipated_error_messages"),
                                rs.getString("solution_hint"),
                                rs.getBoolean("is_premium")));
                    }
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to get registry by scanner type: " + scannerType, e);
        }
        return Optional.empty();
    }
}
