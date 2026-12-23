package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.coderefactoring.domain.RecipeExecutionHistory;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Recipe execution history persistence for {@link SqliteMigrationAnalysisStore}.
 * Handles the recipe_executions and recipe_changed_files tables. Extracted to
 * keep the store under the file-size limit.
 */
@Slf4j
final class SqliteRecipeExecutionStore {

    private final SqliteMigrationAnalysisStore store;

    SqliteRecipeExecutionStore(SqliteMigrationAnalysisStore store) {
        this.store = store;
    }

    /**
     * Saves a recipe execution history record.
     */
    long saveRecipeExecution(Path projectPath,
            RecipeExecutionHistory history) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO recipe_executions (
                        project_path, recipe_name, executed_at, success, message,
                        undo_execution_id, is_undo
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """)) {
                stmt.setString(1, projectPath.toString());
                stmt.setString(2, history.getRecipeName());
                stmt.setString(3, history.getExecutedAt() != null ? history.getExecutedAt().toString()
                        : Instant.now().toString());
                stmt.setBoolean(4, history.isSuccess());
                stmt.setString(5, history.getMessage());
                if (history.getUndoExecutionId() != null) {
                    stmt.setLong(6, history.getUndoExecutionId());
                } else {
                    stmt.setNull(6, Types.INTEGER);
                }
                stmt.setBoolean(7, history.isUndo());
                stmt.executeUpdate();

                try (Statement idStmt = conn.createStatement();
                        ResultSet rs = idStmt.executeQuery("SELECT last_insert_rowid()")) {
                    if (rs.next()) {
                        long id = rs.getLong(1);
                        history.setId(id);
                        conn.commit();
                        return id;
                    }
                }
            }
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to save recipe execution: " + history.getRecipeName(), e);
        }
        return -1;
    }

    /**
     * Updates an existing recipe execution history record.
     */
    void updateRecipeExecution(
            RecipeExecutionHistory history) {
        if (history.getId() == null) {
            return;
        }
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    UPDATE recipe_executions SET
                        success = ?, message = ?, undo_execution_id = ?
                    WHERE id = ?
                    """)) {
                stmt.setBoolean(1, history.isSuccess());
                stmt.setString(2, history.getMessage());
                if (history.getUndoExecutionId() != null) {
                    stmt.setLong(3, history.getUndoExecutionId());
                } else {
                    stmt.setNull(3, Types.INTEGER);
                }
                stmt.setLong(4, history.getId());
                stmt.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to update recipe execution: " + history.getId(), e);
        }
    }

    /**
     * Saves a record of a file changed by a recipe.
     */
    void saveRecipeChangedFile(long executionId, String filePath, String originalContent) {
        log.debug("Saving changed file for execution {}: {}", executionId, filePath);
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    INSERT INTO recipe_changed_files (execution_id, file_path, original_content)
                    VALUES (?, ?, ?)
                    """)) {
                stmt.setLong(1, executionId);
                stmt.setString(2, filePath);
                stmt.setString(3, originalContent);
                int rowsAffected = stmt.executeUpdate();
                conn.commit();
                log.debug("Saved changed file: {} rows affected for execution {}", rowsAffected, executionId);
            }
        } catch (SQLException e) {
            log.error("Failed to save recipe changed file for execution: " + executionId, e);
        }
    }

    /**
     * Links a historical record to its undo action record.
     */
    void linkUndoExecution(long originalId, long undoId) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    UPDATE recipe_executions SET undo_execution_id = ? WHERE id = ?
                    """)) {
                stmt.setLong(1, undoId);
                stmt.setLong(2, originalId);
                stmt.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            log.error("Failed to link undo execution: " + originalId + " -> " + undoId, e);
        }
    }

    /**
     * Gets changed files for a specific execution.
     */
    List<Map<String, String>> getChangedFiles(long executionId) {
        List<Map<String, String>> files = new ArrayList<>();
        log.debug("Getting changed files for execution: {}", executionId);
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    SELECT file_path, original_content FROM recipe_changed_files WHERE execution_id = ?
                    """)) {
                stmt.setLong(1, executionId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        Map<String, String> fileInfo = new HashMap<>();
                        fileInfo.put("filePath", rs.getString("file_path"));
                        fileInfo.put("originalContent", rs.getString("original_content"));
                        files.add(fileInfo);
                    }
                }
            }
            log.debug("Found {} changed files for execution {}", files.size(), executionId);
        } catch (SQLException e) {
            log.error("Failed to get changed files for execution: " + executionId, e);
        }
        return files;
    }

    /**
     * Gets recipe execution history for a project.
     */
    List<RecipeExecutionHistory> getRecipeHistory(
            Path projectPath) {
        log.info("Querying recipe history for project: {}", projectPath);
        List<RecipeExecutionHistory> historyList = new ArrayList<>();
        try (Connection conn = store.getConnection()) {
            // First get executions
            Map<Long, RecipeExecutionHistory> historyMap = new LinkedHashMap<>();
            try (PreparedStatement stmt = conn.prepareStatement("""
                    SELECT * FROM recipe_executions WHERE project_path = ? ORDER BY executed_at DESC
                    """)) {
                stmt.setString(1, projectPath.toString());
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        long id = rs.getLong("id");
                        RecipeExecutionHistory h = RecipeExecutionHistory
                                .builder()
                                .id(id)
                                .recipeName(rs.getString("recipe_name"))
                                .executedAt(Instant.parse(rs.getString("executed_at")))
                                .success(rs.getBoolean("success"))
                                .message(rs.getString("message"))
                                .undoExecutionId(rs.getObject("undo_execution_id") != null
                                        ? rs.getLong("undo_execution_id")
                                        : null)
                                .isUndo(rs.getBoolean("is_undo"))
                                .affectedFiles(new ArrayList<>())
                                .build();
                        historyMap.put(id, h);
                        historyList.add(h);
                    }
                }
            }

            // Then get all changed files for these executions in one go
            if (!historyList.isEmpty()) {
                String ids = historyMap.keySet().stream().map(String::valueOf).collect(Collectors.joining(","));
                try (Statement stmt = conn.createStatement();
                        ResultSet rs = stmt.executeQuery(
                                "SELECT execution_id, file_path FROM recipe_changed_files WHERE execution_id IN (" + ids
                                        + ")")) {
                    while (rs.next()) {
                        long execId = rs.getLong("execution_id");
                        String path = rs.getString("file_path");
                        if (historyMap.containsKey(execId)) {
                            historyMap.get(execId).getAffectedFiles().add(path);
                        }
                    }
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get recipe history for project: " + projectPath, e);
        } catch (Exception e) {
            log.error("Unexpected error getting history: " + e.getMessage(), e);
        }
        log.info("Found {} history records", historyList.size());
        return historyList;
    }

    private List<String> getAffectedFilePaths(long executionId) {
        List<String> paths = new ArrayList<>();
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn
                    .prepareStatement("SELECT file_path FROM recipe_changed_files WHERE execution_id = ?")) {
                stmt.setLong(1, executionId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        paths.add(rs.getString("file_path"));
                    }
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get affected file paths for execution: " + executionId, e);
        }
        return paths;
    }

    /**
     * Gets the latest execution for a specific recipe in a project.
     */
    Optional<RecipeExecutionHistory> getLatestExecutionForRecipe(
            Path projectPath, String recipeName) {
        try (Connection conn = store.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("""
                    SELECT * FROM recipe_executions WHERE project_path = ? AND recipe_name = ?
                    ORDER BY executed_at DESC LIMIT 1;
                    """)) {
                stmt.setString(1, projectPath.toString());
                stmt.setString(2, recipeName);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        long id = rs.getLong("id");
                        return Optional.of(
                                RecipeExecutionHistory.builder()
                                        .id(id)
                                        .recipeName(rs.getString("recipe_name"))
                                        .executedAt(Instant.parse(rs.getString("executed_at")))
                                        .success(rs.getBoolean("success"))
                                        .message(rs.getString("message"))
                                        .undoExecutionId(rs.getObject("undo_execution_id") != null
                                                ? rs.getLong("undo_execution_id")
                                                : null)
                                        .isUndo(rs.getBoolean("is_undo"))
                                        .affectedFiles(getAffectedFilePaths(id))
                                        .build());
                    }
                }
            }
        } catch (SQLException e) {
            log.error("Failed to get latest execution for recipe: " + recipeName, e);
        }
        return Optional.empty();
    }
}
