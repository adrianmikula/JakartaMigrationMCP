package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.dependencyanalysis.domain.*;
import adrianmikula.jakartamigration.coderefactoring.domain.RecipeExecutionHistory;
import lombok.extern.slf4j.Slf4j;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * SQLite-based persistence service for Jakarta migration analysis data.
 * Provides efficient storage and retrieval for:
 * - Dependency analysis reports
 * - Dependency graphs (nodes and edges)
 * - Migration plans
 * - Blockers and recommendations
 *
 * Database is stored in the project's .jakarta-migration directory.
 *
 * Implementation is split across package-private collaborators to keep this
 * class focused on the public API:
 * - {@link SqliteStoreSchema}: schema creation and migration
 * - {@link SqliteAnalysisReportStore}: analysis report read/write operations
 * - {@link SqliteRecipeExecutionStore}: recipe execution history
 * - {@link SqliteMigrationIssueRegistryStore}: migration issues registry
 */
@Slf4j
public class SqliteMigrationAnalysisStore implements AutoCloseable {

    private static final String DB_FILE = "jakarta-migration.db";
    private static final int DB_VERSION = 2;

    private final Path dbPath;
    private final ThreadLocal<Connection> connectionHolder = new ThreadLocal<>();
    final ObjectMapperService objectMapper;
    private final MigrationIssuesRegistryPopulator registryPopulator;
    private final SqliteAnalysisReportStore analysisReportStore;
    private final SqliteRecipeExecutionStore recipeExecutionStore;
    private final SqliteMigrationIssueRegistryStore migrationIssueRegistryStore;

    public SqliteMigrationAnalysisStore(Path projectPath) {
        Path dbDir = projectPath.resolve(".jakarta-migration");
        try {
            Files.createDirectories(dbDir);
        } catch (IOException e) {
            throw new RuntimeException("Failed to create analysis directory: " + dbDir, e);
        }
        this.dbPath = dbDir.resolve(DB_FILE);
        this.objectMapper = new ObjectMapperService();
        this.registryPopulator = new MigrationIssuesRegistryPopulator();
        this.analysisReportStore = new SqliteAnalysisReportStore(this);
        this.recipeExecutionStore = new SqliteRecipeExecutionStore(this);
        this.migrationIssueRegistryStore = new SqliteMigrationIssueRegistryStore(this);
        log.info("Jakarta Migration Plugin - Local SQLite database initialized at: {}", dbPath);
        initializeDatabase();
    }

    Connection getConnection() throws SQLException {
        Connection conn = connectionHolder.get();
        if (conn == null || conn.isClosed()) {
            conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            conn.setAutoCommit(false);
            connectionHolder.set(conn);
        }
        return conn;
    }

    private void initializeDatabase() {
        try (Connection conn = getConnection()) {
            SqliteStoreSchema.createTables(conn, dbPath);
            SqliteStoreSchema.updateSchema(conn, DB_VERSION);
            registryPopulator.populateRegistry(conn);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to initialize database", e);
        }
    }

    // ==================== Analysis Report Operations ====================

    /**
     * Saves a complete dependency analysis report.
     */
    public void saveAnalysisReport(Path projectPath, DependencyAnalysisReport report) {
        analysisReportStore.saveAnalysisReport(projectPath, report);
    }

    /**
     * Loads the latest analysis report for a project.
     */
    public Optional<DependencyAnalysisReport> loadLatestAnalysisReport(Path projectPath) {
        return analysisReportStore.loadLatestAnalysisReport(projectPath);
    }

    /**
     * Gets analysis summary without full report.
     */
    public Optional<AnalysisSummary> getAnalysisSummary(Path projectPath) {
        return analysisReportStore.getAnalysisSummary(projectPath);
    }

    // ==================== Dependency Operations ====================

    /**
     * Gets all dependencies for a project.
     */
    public List<DependencyInfo> getDependencies(Path projectPath) {
        return analysisReportStore.getDependencies(projectPath);
    }

    /**
     * Gets dependencies that need migration (non-Jakarta compatible).
     */
    public List<DependencyInfo> getDependenciesNeedingMigration(Path projectPath) {
        return analysisReportStore.getDependenciesNeedingMigration(projectPath);
    }

    // ==================== Migration Plan Operations ====================

    // TODO: Re-enable when MigrationPlan domain class is reimplemented (see
    // REFACTOR.md)
    // saveMigrationPlan and loadLatestMigrationPlan methods removed because they
    // referenced deleted coderefactoring.domain.MigrationPlan and RefactoringPhase
    // types.

    // ==================== Blocker Operations ====================

    /**
     * Gets all blockers for a project.
     */
    public List<StoredBlocker> getBlockers(Path projectPath) {
        return analysisReportStore.getBlockers(projectPath);
    }

    // ==================== Recommendation Operations ====================

    /**
     * Gets all recommendations for a project.
     */
    public List<StoredRecommendation> getRecommendations(Path projectPath) {
        return analysisReportStore.getRecommendations(projectPath);
    }

    // ==================== Utility Operations ====================

    /**
     * Checks if analysis data exists for a project.
     */
    public boolean hasAnalysisData(Path projectPath) {
        return analysisReportStore.hasAnalysisData(projectPath);
    }

    /**
     * Gets the last analysis timestamp.
     */
    public Optional<Instant> getLastAnalysisTime(Path projectPath) {
        return analysisReportStore.getLastAnalysisTime(projectPath);
    }

    /**
     * Clears all analysis data for a project.
     */
    public boolean clearAnalysisData(Path projectPath) {
        return analysisReportStore.clearAnalysisData(projectPath);
    }

    /**
     * Gets database file path for debugging.
     */
    public Path getDbPath() {
        return dbPath;
    }

    // ==================== Migration Issues Registry Operations
    // ====================

    /**
     * Registers a new scanner type in the migration issues registry.
     * This maps scanner types to their UI tab, namespaces, and refactor recipe.
     */
    public void registerMigrationIssueType(
            String scannerType,
            String uiTabName,
            String legacyNamespace,
            String targetNamespace,
            String refactorRecipe,
            String description,
            String anticipatedErrorMessages,
            String solutionHint,
            boolean isPremium) {
        migrationIssueRegistryStore.registerMigrationIssueType(
                scannerType, uiTabName, legacyNamespace, targetNamespace, refactorRecipe,
                description, anticipatedErrorMessages, solutionHint, isPremium);
    }

    /**
     * Gets all registered migration issue types.
     */
    public List<MigrationIssueRegistry> getRegisteredIssueTypes() {
        return migrationIssueRegistryStore.getRegisteredIssueTypes();
    }

    /**
     * Gets a registered issue type by scanner type.
     */
    public Optional<MigrationIssueRegistry> getRegistryByScannerType(String scannerType) {
        return migrationIssueRegistryStore.getRegistryByScannerType(scannerType);
    }

    // ==================== Recipe Execution Operations ====================

    /**
     * Saves a recipe execution history record.
     */
    public long saveRecipeExecution(Path projectPath,
            RecipeExecutionHistory history) {
        return recipeExecutionStore.saveRecipeExecution(projectPath, history);
    }

    /**
     * Updates an existing recipe execution history record.
     */
    public void updateRecipeExecution(
            RecipeExecutionHistory history) {
        recipeExecutionStore.updateRecipeExecution(history);
    }

    /**
     * Saves a record of a file changed by a recipe.
     */
    public void saveRecipeChangedFile(long executionId, String filePath, String originalContent) {
        recipeExecutionStore.saveRecipeChangedFile(executionId, filePath, originalContent);
    }

    /**
     * Links a historical record to its undo action record.
     */
    public void linkUndoExecution(long originalId, long undoId) {
        recipeExecutionStore.linkUndoExecution(originalId, undoId);
    }

    /**
     * Gets changed files for a specific execution.
     */
    public List<Map<String, String>> getChangedFiles(long executionId) {
        return recipeExecutionStore.getChangedFiles(executionId);
    }

    /**
     * Gets recipe execution history for a project.
     */
    public List<RecipeExecutionHistory> getRecipeHistory(
            Path projectPath) {
        return recipeExecutionStore.getRecipeHistory(projectPath);
    }

    /**
     * Gets the latest execution for a specific recipe in a project.
     */
    public Optional<RecipeExecutionHistory> getLatestExecutionForRecipe(
            Path projectPath, String recipeName) {
        return recipeExecutionStore.getLatestExecutionForRecipe(projectPath, recipeName);
    }

    @Override
    public void close() {
        Connection conn = connectionHolder.get();
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException e) {
                log.warn("Error closing database connection", e);
            }
            connectionHolder.remove();
        }
    }

    // ==================== Inner Classes ====================

    /**
     * Simple dependency info record for queries.
     */
    public record DependencyInfo(
            String groupId,
            String artifactId,
            String version,
            String scope,
            String namespace,
            boolean isJakartaCompatible,
            String riskLevel,
            String migrationStatus) {
    }

    /**
     * Analysis summary record.
     */
    public record AnalysisSummary(
            int totalDependencies,
            int directDependencies,
            int jakartaReady,
            int needsMigration,
            int blocked,
            double readinessScore,
            String riskLevel,
            Instant analysisTime) {
    }

    /**
     * Stored blocker record.
     */
    public record StoredBlocker(
            String type,
            String description,
            String affectedArtifact,
            double confidence) {
    }

    /**
     * Stored recommendation record.
     */
    public record StoredRecommendation(
            String category,
            String priority,
            String description,
            String action,
            String estimatedEffort) {
    }

    /**
     * Migration issue registry record - maps scanner types to UI tabs, namespaces,
     * and refactor recipes.
     */
    public record MigrationIssueRegistry(
            long id,
            String scannerType,
            String uiTabName,
            String legacyNamespace,
            String targetNamespace,
            String refactorRecipe,
            String description,
            String anticipatedErrorMessages,
            String solutionHint,
            boolean isPremium) {
    }
}
