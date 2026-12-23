package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.coderefactoring.domain.RecipeCategory;
import adrianmikula.jakartamigration.coderefactoring.domain.RecipeDefinition;
import adrianmikula.jakartamigration.coderefactoring.domain.RecipeType;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Recipe catalog and execution persistence for {@link CentralMigrationAnalysisStore}.
 * Handles the recipe_executions, recipes, and upgrade_recommendations tables.
 * Extracted to keep the store under the file-size limit.
 */
@Slf4j
final class CentralRecipeStore {

    private final CentralMigrationAnalysisStore store;

    CentralRecipeStore(CentralMigrationAnalysisStore store) {
        this.store = store;
    }

    // ==================== Recipe Execution Operations ====================

    /**
     * Saves a recipe execution result.
     */
    void saveRecipeExecution(String repositoryPath, String recipeName, boolean success, String message,
            List<String> affectedFiles) {
        String sql = """
                    INSERT INTO recipe_executions (repository_path, recipe_name, success, message, affected_files)
                    VALUES (?, ?, ?, ?, ?)
                """;

        try (Connection conn = store.getConnection();
                PreparedStatement pstmt = conn.prepareStatement(sql)) {

            store.registerRepository(Paths.get(repositoryPath), false); // Ensure repo exists

            pstmt.setString(1, repositoryPath);
            pstmt.setString(2, recipeName);
            pstmt.setBoolean(3, success);
            pstmt.setString(4, message);
            pstmt.setString(5, affectedFiles != null ? String.join(",", affectedFiles) : "");

            pstmt.executeUpdate();
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to save recipe execution", e);
        }
    }

    /**
     * Gets execution history for a specific recipe in a repository.
     */
    List<Map<String, Object>> getRecipeExecutions(String repositoryPath, String recipeName) {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = "SELECT * FROM recipe_executions WHERE repository_path = ? AND recipe_name = ? ORDER BY executed_at DESC";

        try (Connection conn = store.getConnection();
                PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, repositoryPath);
            pstmt.setString(2, recipeName);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    results.add(mapExecutionRow(rs));
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get recipe executions", e);
        }
        return results;
    }

    private Map<String, Object> mapExecutionRow(ResultSet rs) throws SQLException {
        Map<String, Object> map = new HashMap<>();
        map.put("id", rs.getInt("id"));
        map.put("recipe_name", rs.getString("recipe_name"));
        map.put("executed_at", rs.getString("executed_at"));
        map.put("success", rs.getBoolean("success"));
        map.put("message", rs.getString("message"));
        String affectedFiles = rs.getString("affected_files");
        map.put("affected_files", (affectedFiles == null || affectedFiles.isEmpty())
                ? Collections.emptyList()
                : Arrays.asList(affectedFiles.split(",")));
        return map;
    }

    /**
     * Gets all available (non-archived) migration recipes from the catalog.
     */
    List<RecipeDefinition> getRecipes() {
        return getRecipesByQuery("SELECT * FROM recipes WHERE archived = FALSE ORDER BY category, name");
    }

    /**
     * Gets all migration recipes including archived ones.
     */
    List<RecipeDefinition> getAllRecipes() {
        return getRecipesByQuery("SELECT * FROM recipes ORDER BY category, name");
    }

    /**
     * Gets non-archived recipes by category.
     */
    List<RecipeDefinition> getRecipesByCategory(
            String category) {
        return getRecipesByQuery("SELECT * FROM recipes WHERE category = ? AND archived = FALSE ORDER BY name", category);
    }

    private List<RecipeDefinition> getRecipesByQuery(String sql,
            String... params) {
        List<RecipeDefinition> recipes = new ArrayList<>();
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                stmt.setString(i + 1, params[i]);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    recipes.add(mapRecipe(rs));
                }
            }
        } catch (SQLException e) {
            log.error("Failed to query recipes: " + sql, e);
        }
        return recipes;
    }

    private RecipeDefinition mapRecipe(ResultSet rs)
            throws SQLException {
        String addedInVersion = rs.getString("added_in_plugin_version");
        if (rs.wasNull()) {
            addedInVersion = "unknown";
        }
        return RecipeDefinition.builder()
                .id(rs.getLong("id"))
                .name(rs.getString("name"))
                .description(rs.getString("description"))
                .category(RecipeCategory
                        .valueOf(rs.getString("category")))
                .recipeType(RecipeType
                        .valueOf(rs.getString("recipe_type")))
                .openRewriteRecipeName(rs.getString("openrewrite_recipe_name"))
                .pattern(rs.getString("pattern"))
                .replacement(rs.getString("replacement"))
                .filePattern(rs.getString("file_pattern"))
                .reversible(rs.getBoolean("reversible"))
                .createdAt(Instant.parse(rs.getString("created_at").replace(" ", "T") + "Z"))
                .status(RecipeDefinition.RecipeStatus.NEVER_RUN)
                .addedInPluginVersion(addedInVersion)
                .archived(rs.getBoolean("archived"))
                .build();
    }

    /**
     * Inserts a new recipe without updating existing (INSERT OR IGNORE semantics).
     * Used by RecipeSeeder to ensure immutable recipes - once added, never modified.
     */
    void insertRecipe(RecipeDefinition recipe) {
        log.info("Inserting new recipe: name={}, addedInVersion={}",
                recipe.getName(), recipe.getAddedInPluginVersion());
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO recipes (
                        name, description, category, recipe_type, openrewrite_recipe_name,
                        pattern, safety, replacement, file_pattern, reversible, created_at,
                        added_in_plugin_version, archived
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, datetime('now'), ?, ?)
                    ON CONFLICT(name) DO NOTHING
                    """)) {
                stmt.setString(1, recipe.getName());
                stmt.setString(2, recipe.getDescription());
                stmt.setString(3, recipe.getCategory().name());
                stmt.setString(4, recipe.getRecipeType().name());
                stmt.setString(5, recipe.getOpenRewriteRecipeName());
                stmt.setString(6, recipe.getPattern());
                stmt.setString(7, recipe.getSafety());
                stmt.setString(8, recipe.getReplacement());
                stmt.setString(9, recipe.getFilePattern());
                stmt.setBoolean(10, recipe.isReversible());
                stmt.setString(11, recipe.getAddedInPluginVersion() != null ? recipe.getAddedInPluginVersion() : "unknown");
                stmt.setBoolean(12, recipe.isArchived());
                stmt.executeUpdate();
            }
            conn.commit();
            log.info("Successfully inserted recipe: {}", recipe.getName());
        } catch (SQLException e) {
            log.error("Failed to insert recipe: " + recipe.getName(), e);
        }
    }

    /**
     * Saves or updates a recipe in the catalog.
     * Note: This updates existing recipes, prefer insertRecipe() for immutable semantics.
     */
    void saveRecipe(RecipeDefinition recipe) {
        log.info("saveRecipe called: name={}, type={}, openRewriteRecipeName={}",
                recipe.getName(), recipe.getRecipeType(), recipe.getOpenRewriteRecipeName());
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO recipes (
                        name, description, category, recipe_type, openrewrite_recipe_name,
                        pattern, safety, replacement, file_pattern, reversible, created_at,
                        added_in_plugin_version, archived
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, datetime('now'), ?, ?)
                    ON CONFLICT(name) DO UPDATE SET
                        description = excluded.description,
                        category = excluded.category,
                        recipe_type = excluded.recipe_type,
                        openrewrite_recipe_name = excluded.openrewrite_recipe_name,
                        pattern = excluded.pattern,
                        safety = excluded.safety,
                        replacement = excluded.replacement,
                        file_pattern = excluded.file_pattern,
                        reversible = excluded.reversible,
                        added_in_plugin_version = excluded.added_in_plugin_version,
                        archived = excluded.archived
                    """)) {
                stmt.setString(1, recipe.getName());
                stmt.setString(2, recipe.getDescription());
                stmt.setString(3, recipe.getCategory().name());
                stmt.setString(4, recipe.getRecipeType().name());
                stmt.setString(5, recipe.getOpenRewriteRecipeName());
                stmt.setString(6, recipe.getPattern());
                stmt.setString(7, recipe.getSafety());
                stmt.setString(8, recipe.getReplacement());
                stmt.setString(9, recipe.getFilePattern());
                stmt.setBoolean(10, recipe.isReversible());
                stmt.setString(11, recipe.getAddedInPluginVersion() != null ? recipe.getAddedInPluginVersion() : "unknown");
                stmt.setBoolean(12, recipe.isArchived());
                stmt.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to save recipe: " + recipe.getName(), e);
        }
    }

    /**
     * Marks a recipe as archived (soft delete).
     * Used when a recipe is removed from the config file but has historical executions.
     */
    void markRecipeArchived(String recipeName) {
        log.info("Marking recipe as archived: {}", recipeName);
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    UPDATE recipes SET archived = TRUE WHERE name = ?
                    """)) {
                stmt.setString(1, recipeName);
                int updated = stmt.executeUpdate();
                if (updated > 0) {
                    log.info("Recipe '{}' marked as archived", recipeName);
                } else {
                    log.warn("Recipe '{}' not found for archiving", recipeName);
                }
            }
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to archive recipe: " + recipeName, e);
        }
    }

    /**
     * Checks if a recipe is archived.
     * Used by History tab to determine if undo is available.
     */
    boolean isRecipeArchived(String recipeName) {
        try (Connection conn = store.getConnection();
             PreparedStatement stmt = conn.prepareStatement("""
                     SELECT archived FROM recipes WHERE name = ?
                     """)) {
            stmt.setString(1, recipeName);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getBoolean("archived");
                }
            }
        } catch (SQLException e) {
            log.error("Failed to check if recipe is archived: " + recipeName, e);
        }
        // If recipe doesn't exist in DB, consider it not archived
        return false;
    }

    /**
     * @deprecated Use soft-delete via markRecipeArchived() instead. Never delete recipes
     * to preserve historical execution integrity.
     */
    @Deprecated
    void deleteAllRecipes() {
        log.warn("deleteAllRecipes() is deprecated. Use markRecipeArchived() for soft-delete.");
        // No-op to prevent accidental data loss
    }

    /**
     * Gets all recipe executions for a repository, ordered by most recent first.
     */
    List<Map<String, Object>> getAllRecipeExecutions(String repositoryPath) {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = "SELECT * FROM recipe_executions WHERE repository_path = ? ORDER BY executed_at DESC LIMIT 100";

        try (Connection conn = store.getConnection();
                PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, repositoryPath);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    results.add(mapExecutionRow(rs));
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get all recipe executions", e);
        }
        return results;
    }

    // ==================== Upgrade Recommendation Operations ====================

    /**
     * Saves an upgrade recommendation mapping javax artifact to jakarta equivalent.
     */
    void saveUpgradeRecommendation(String currentGroupId, String currentArtifactId,
            String recommendedGroupId, String recommendedArtifactId, String recommendedVersion,
            String associatedRecipeName) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO upgrade_recommendations (
                        current_group_id, current_artifact_id, recommended_group_id,
                        recommended_artifact_id, recommended_version, associated_recipe_name
                    ) VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT(current_group_id, current_artifact_id) DO UPDATE SET
                        recommended_group_id = excluded.recommended_group_id,
                        recommended_artifact_id = excluded.recommended_artifact_id,
                        recommended_version = excluded.recommended_version,
                        associated_recipe_name = excluded.associated_recipe_name
                    """)) {
                stmt.setString(1, currentGroupId);
                stmt.setString(2, currentArtifactId);
                stmt.setString(3, recommendedGroupId);
                stmt.setString(4, recommendedArtifactId);
                stmt.setString(5, recommendedVersion);
                stmt.setString(6, associatedRecipeName);
                stmt.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to save upgrade recommendation for {}:{}", currentGroupId, currentArtifactId, e);
        }
    }

    /**
     * Gets an upgrade recommendation for a specific javax artifact.
     */
    CentralMigrationAnalysisStore.UpgradeRecommendation getUpgradeRecommendation(String groupId, String artifactId) {
        try (Connection conn = store.getConnection();
                PreparedStatement stmt = conn.prepareStatement("""
                        SELECT * FROM upgrade_recommendations
                        WHERE current_group_id = ? AND current_artifact_id = ?
                        """)) {
            stmt.setString(1, groupId);
            stmt.setString(2, artifactId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return new CentralMigrationAnalysisStore.UpgradeRecommendation(
                            rs.getString("current_group_id"),
                            rs.getString("current_artifact_id"),
                            rs.getString("recommended_group_id"),
                            rs.getString("recommended_artifact_id"),
                            rs.getString("recommended_version"),
                            rs.getString("associated_recipe_name"));
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get upgrade recommendation for {}:{}", groupId, artifactId, e);
        }
        return null;
    }

    /**
     * Gets all upgrade recommendations.
     */
    List<CentralMigrationAnalysisStore.UpgradeRecommendation> getAllUpgradeRecommendations() {
        List<CentralMigrationAnalysisStore.UpgradeRecommendation> recommendations = new ArrayList<>();
        try (Connection conn = store.getConnection();
                Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery("""
                        SELECT * FROM upgrade_recommendations ORDER BY current_group_id, current_artifact_id
                        """)) {
            while (rs.next()) {
                recommendations.add(new CentralMigrationAnalysisStore.UpgradeRecommendation(
                        rs.getString("current_group_id"),
                        rs.getString("current_artifact_id"),
                        rs.getString("recommended_group_id"),
                        rs.getString("recommended_artifact_id"),
                        rs.getString("recommended_version"),
                        rs.getString("associated_recipe_name")));
            }
        } catch (SQLException e) {
            log.error("Failed to get all upgrade recommendations", e);
        }
        return recommendations;
    }
}
