package adrianmikula.jakartamigration.analysis.persistence;

import adrianmikula.jakartamigration.coderefactoring.domain.RecipeDefinition;
import adrianmikula.jakartamigration.dependencyanalysis.domain.*;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/**
 * Centralized SQLite-based persistence service for Jakarta migration analysis
 * data.
 * Stores data in user profile folder (~/.jakarta-migration/) to enable:
 * - Cross-repository dependency tracking
 * - Organization/internal dependency classification
 * - Analysis status tracking for org dependencies
 * - Combined view of all analyzed repositories
 *
 * Implementation is split across package-private collaborators to keep this
 * class focused on the public API:
 * - {@link CentralRepositoryStore}: repositories, org dependencies, plugin state
 * - {@link CentralAnalysisReportStore}: analysis report read/write operations
 * - {@link CentralRecipeStore}: recipe catalog, executions, upgrade recommendations
 */
@Slf4j
public class CentralMigrationAnalysisStore implements AutoCloseable {

    private static final String DB_FILE = "central-migration-analysis.db";

    private final Path dbPath;
    final ObjectMapperService objectMapper;
    private final OrgNamespacePatternMatcher orgNamespaceMatcher;
    final CentralRepositoryStore repositoryStore;
    private final CentralAnalysisReportStore analysisReportStore;
    private final CentralRecipeStore recipeStore;

    public CentralMigrationAnalysisStore() {
        this(getCentralDbPath());
    }

    public CentralMigrationAnalysisStore(Path dbPath) {
        this.dbPath = dbPath;
        this.objectMapper = new ObjectMapperService();
        this.orgNamespaceMatcher = new OrgNamespacePatternMatcher();
        this.repositoryStore = new CentralRepositoryStore(this);
        this.analysisReportStore = new CentralAnalysisReportStore(this);
        this.recipeStore = new CentralRecipeStore(this);
        initializeDatabase();
    }

    /**
     * Gets the central database path in user profile folder.
     */
    public static Path getCentralDbPath() {
        String userHome = System.getProperty("user.home");
        Path basePath;

        // Try to use a standard location based on OS
        String os = System.getProperty("os.name").toLowerCase();
        if (os.contains("windows")) {
            String appData = System.getenv("APPDATA");
            basePath = appData != null ? Paths.get(appData) : Paths.get(userHome, "AppData", "Roaming");
        } else if (os.contains("mac")) {
            basePath = Paths.get(userHome, "Library", "Application Support");
        } else {
            // Linux and others
            basePath = Paths.get(userHome, ".config");
        }

        Path dbDir = basePath.resolve("JakartaMigration");
        try {
            Files.createDirectories(dbDir);
        } catch (IOException e) {
            throw new RuntimeException("Failed to create analysis directory: " + dbDir, e);
        }
        return dbDir.resolve(DB_FILE);
    }

    /**
     * Sets organization namespace patterns for classifying internal dependencies.
     * Patterns are matched against groupId (supports wildcards like "com.myorg.*")
     */
    public void setOrgNamespacePatterns(Set<String> patterns) {
        orgNamespaceMatcher.setOrgNamespacePatterns(patterns);
    }

    /**
     * Checks if a dependency belongs to the organization.
     */
    public boolean isOrgDependency(String groupId) {
        return orgNamespaceMatcher.isOrgDependency(groupId);
    }

    Connection getConnection() throws SQLException {
        try {
            // Ensure the driver is loaded by the plugin classloader
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            log.error("SQLite JDBC driver not found on classpath", e);
            throw new SQLException("SQLite JDBC driver not found", e);
        }
        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON;");
        }
        conn.setAutoCommit(false);
        return conn;
    }

    private void initializeDatabase() {
        // Check if database needs to be rebuilt (only for legacy non-SchemaManager databases)
        boolean needsRebuild = false;
        if (Files.exists(dbPath)) {
            try (Connection conn = getConnection()) {
                // Check if metadata table exists (SchemaManager marker)
                // This replaces the old Liquibase DATABASECHANGELOG check
                DatabaseMetaData metaData = conn.getMetaData();
                ResultSet tables = metaData.getTables(null, null, "metadata", null);
                if (!tables.next()) {
                    // Check if it's a Liquibase database (legacy)
                    ResultSet liquibaseTables = metaData.getTables(null, null, "DATABASECHANGELOG", null);
                    if (liquibaseTables.next()) {
                        log.info("Detected legacy Liquibase database, will migrate to SchemaManager");
                        // Don't rebuild - SchemaManager will handle migration
                    } else {
                        log.warn("Database exists but has no metadata table (neither SchemaManager nor Liquibase). Rebuilding...");
                        needsRebuild = true;
                    }
                }
                // metadata table exists - SchemaManager is managing this database, no rebuild needed
            } catch (SQLException e) {
                log.warn("Failed to check database version, will attempt rebuild: {}", e.getMessage());
                needsRebuild = true;
            }
        }

        // If rebuild needed, delete old database file
        if (needsRebuild) {
            try {
                Files.deleteIfExists(dbPath);
                log.info("Deleted old database file for rebuild");
            } catch (IOException e) {
                throw new RuntimeException("Failed to delete old database file", e);
            }
        }

        // Initialize database schema using custom JDBC-based migration (SchemaManager)
        // This replaces Liquibase to avoid ClassLoader issues in IntelliJ plugin environments
        try (Connection conn = getConnection()) {
            SchemaManager schemaManager = new SchemaManager(conn);
            schemaManager.initializeSchema();
            log.info("Database schema initialized successfully");

            // Note: Recipes are now loaded by RecipeSeeder from recipes.json
            // This ensures single source of truth and proper versioning
        } catch (SQLException e) {
            throw new RuntimeException("Failed to initialize database schema", e);
        }
    }

    // ==================== Repository Operations ====================

    /**
     * Registers a repository for tracking.
     */
    public void registerRepository(Path repositoryPath, boolean isOrgRepo) {
        repositoryStore.registerRepository(repositoryPath, isOrgRepo);
    }

    /**
     * Gets all registered repositories.
     */
    public List<RepositoryInfo> getRepositories() {
        return repositoryStore.getRepositories();
    }

    // ==================== Org Dependency Operations ====================

    /**
     * Saves an organization dependency that needs to be tracked across
     * repositories.
     */
    public void saveOrgDependency(String groupId, String artifactId, String version,
            boolean isAnalyzed, String sourceRepositoryPath) {
        repositoryStore.saveOrgDependency(groupId, artifactId, version, isAnalyzed, sourceRepositoryPath);
    }

    /**
     * Gets all organization dependencies.
     */
    public List<OrgDependencyInfo> getOrgDependencies() {
        return repositoryStore.getOrgDependencies();
    }

    /**
     * Gets organization dependencies that haven't been analyzed yet.
     */
    public List<OrgDependencyInfo> getUnanalyzedOrgDependencies() {
        return repositoryStore.getUnanalyzedOrgDependencies();
    }

    /**
     * Marks an organization dependency as analyzed.
     */
    public void markOrgDependencyAnalyzed(String groupId, String artifactId, String version,
            boolean isAnalyzed, String migrationStatus) {
        repositoryStore.markOrgDependencyAnalyzed(groupId, artifactId, version, isAnalyzed, migrationStatus);
    }

    // ==================== Analysis Report Operations ====================

    /**
     * Saves a complete dependency analysis report.
     */
    public void saveAnalysisReport(Path repositoryPath, DependencyAnalysisReport report, boolean isOrgRepo) {
        analysisReportStore.saveAnalysisReport(repositoryPath, report, isOrgRepo);
    }

    /**
     * Gets the latest dependency analysis report for a repository.
     */
    public DependencyAnalysisReport getLatestAnalysisReport(Path repositoryPath) {
        return analysisReportStore.getLatestAnalysisReport(repositoryPath);
    }

    // ==================== Plugin State Operations ====================

    /**
     * Saves arbitrary JSON state for the plugin.
     */
    public void savePluginState(Path repositoryPath, String stateKey, String stateJson) {
        repositoryStore.savePluginState(repositoryPath, stateKey, stateJson);
    }

    /**
     * Retrieves arbitrary JSON state for the plugin.
     */
    public String getPluginState(Path repositoryPath, String stateKey) {
        return repositoryStore.getPluginState(repositoryPath, stateKey);
    }

    // ==================== Dependency Operations ====================

    /**
     * Gets all dependencies for a repository.
     */
    public List<DependencyInfo> getDependencies(Path repositoryPath) {
        return analysisReportStore.getDependencies(repositoryPath);
    }

    /**
     * Gets all dependencies across all repositories.
     */
    public List<DependencyInfo> getAllDependencies() {
        return analysisReportStore.getAllDependencies();
    }

    @Override
    public void close() {
        // No persistent connection to close
    }

    public Path getDbPath() {
        return dbPath;
    }

    // ==================== Recipe Execution Operations ====================

    /**
     * Saves a recipe execution result.
     */
    public void saveRecipeExecution(String repositoryPath, String recipeName, boolean success, String message,
            List<String> affectedFiles) {
        recipeStore.saveRecipeExecution(repositoryPath, recipeName, success, message, affectedFiles);
    }

    /**
     * Gets execution history for a specific recipe in a repository.
     */
    public List<Map<String, Object>> getRecipeExecutions(String repositoryPath, String recipeName) {
        return recipeStore.getRecipeExecutions(repositoryPath, recipeName);
    }

    /**
     * Gets all available (non-archived) migration recipes from the catalog.
     */
    public List<RecipeDefinition> getRecipes() {
        return recipeStore.getRecipes();
    }

    /**
     * Gets all migration recipes including archived ones.
     */
    public List<RecipeDefinition> getAllRecipes() {
        return recipeStore.getAllRecipes();
    }

    /**
     * Gets non-archived recipes by category.
     */
    public List<RecipeDefinition> getRecipesByCategory(
            String category) {
        return recipeStore.getRecipesByCategory(category);
    }

    /**
     * Inserts a new recipe without updating existing (INSERT OR IGNORE semantics).
     * Used by RecipeSeeder to ensure immutable recipes - once added, never modified.
     */
    public void insertRecipe(RecipeDefinition recipe) {
        recipeStore.insertRecipe(recipe);
    }

    /**
     * Saves or updates a recipe in the catalog.
     * Note: This updates existing recipes, prefer insertRecipe() for immutable semantics.
     */
    public void saveRecipe(RecipeDefinition recipe) {
        recipeStore.saveRecipe(recipe);
    }

    /**
     * Marks a recipe as archived (soft delete).
     * Used when a recipe is removed from the config file but has historical executions.
     */
    public void markRecipeArchived(String recipeName) {
        recipeStore.markRecipeArchived(recipeName);
    }

    /**
     * Checks if a recipe is archived.
     * Used by History tab to determine if undo is available.
     */
    public boolean isRecipeArchived(String recipeName) {
        return recipeStore.isRecipeArchived(recipeName);
    }

    /**
     * @deprecated Use soft-delete via markRecipeArchived() instead. Never delete recipes
     * to preserve historical execution integrity.
     */
    @Deprecated
    public void deleteAllRecipes() {
        recipeStore.deleteAllRecipes();
    }

    /**
     * Gets all recipe executions for a repository, ordered by most recent first.
     */
    public List<Map<String, Object>> getAllRecipeExecutions(String repositoryPath) {
        return recipeStore.getAllRecipeExecutions(repositoryPath);
    }

    // ==================== Upgrade Recommendation Operations ====================

    /**
     * Saves an upgrade recommendation mapping javax artifact to jakarta equivalent.
     */
    public void saveUpgradeRecommendation(String currentGroupId, String currentArtifactId,
            String recommendedGroupId, String recommendedArtifactId, String recommendedVersion,
            String associatedRecipeName) {
        recipeStore.saveUpgradeRecommendation(currentGroupId, currentArtifactId, recommendedGroupId,
                recommendedArtifactId, recommendedVersion, associatedRecipeName);
    }

    /**
     * Gets an upgrade recommendation for a specific javax artifact.
     */
    public UpgradeRecommendation getUpgradeRecommendation(String groupId, String artifactId) {
        return recipeStore.getUpgradeRecommendation(groupId, artifactId);
    }

    /**
     * Gets all upgrade recommendations.
     */
    public List<UpgradeRecommendation> getAllUpgradeRecommendations() {
        return recipeStore.getAllUpgradeRecommendations();
    }

    // ==================== Inner Classes ====================

    /**
     * Upgrade recommendation mapping javax artifact to jakarta equivalent.
     */
    public record UpgradeRecommendation(
            String currentGroupId,
            String currentArtifactId,
            String recommendedGroupId,
            String recommendedArtifactId,
            String recommendedVersion,
            String associatedRecipeName) {
    }

    /**
     * Dependency info with classification (INTERNAL/EXTERNAL).
     */
    public record DependencyInfo(
            String groupId,
            String artifactId,
            String version,
            String scope,
            String classification, // "INTERNAL" or "EXTERNAL"
            String namespace,
            boolean isJakartaCompatible,
            String riskLevel,
            String migrationStatus) {
    }

    /**
     * Organization dependency info with analysis status.
     */
    public record OrgDependencyInfo(
            String groupId,
            String artifactId,
            String version,
            String sourceRepository,
            boolean isAnalyzed,
            Instant analyzedAt,
            boolean jakartaReady,
            String migrationStatus) {
    }

    /**
     * Repository info.
     */
    public record RepositoryInfo(
            String repositoryPath,
            String repositoryName,
            boolean isOrgRepo,
            Instant lastAnalyzedAt) {
    }
}
