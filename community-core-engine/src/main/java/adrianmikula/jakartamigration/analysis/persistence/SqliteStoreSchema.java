package adrianmikula.jakartamigration.analysis.persistence;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Schema creation and migration helpers for the SQLite analysis store.
 * Extracted from {@link SqliteMigrationAnalysisStore} to keep the store focused
 * on data operations.
 */
@Slf4j
final class SqliteStoreSchema {

    private SqliteStoreSchema() {
    }

    static void createTables(Connection conn, Path dbPath) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            // Metadata table
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS metadata (
                            key TEXT PRIMARY KEY,
                            value TEXT,
                            updated_at TEXT DEFAULT (datetime('now'))
                        )
                    """);

            // Projects table - supports multiple projects
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS projects (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT UNIQUE NOT NULL,
                            name TEXT,
                            created_at TEXT DEFAULT (datetime('now')),
                            last_analyzed_at TEXT
                        )
                    """);

            // Dependencies table - stores all discovered dependencies
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS dependencies (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            group_id TEXT NOT NULL,
                            artifact_id TEXT NOT NULL,
                            version TEXT,
                            scope TEXT,
                            is_direct BOOLEAN DEFAULT TRUE,
                            namespace TEXT,
                            is_jakarta_compatible BOOLEAN,
                            risk_level TEXT,
                            migration_status TEXT,
                            created_at TEXT DEFAULT (datetime('now')),
                            UNIQUE(project_path, group_id, artifact_id, version)
                        )
                    """);

            // Dependency graph edges
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS dependency_edges (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            from_group_id TEXT NOT NULL,
                            from_artifact_id TEXT NOT NULL,
                            to_group_id TEXT NOT NULL,
                            to_artifact_id TEXT NOT NULL,
                            edge_type TEXT DEFAULT 'dependency',
                            created_at TEXT DEFAULT (datetime('now'))
                        )
                    """);

            // Analysis reports table
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS analysis_reports (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            analysis_time TEXT DEFAULT (datetime('now')),
                            total_dependencies INTEGER,
                            direct_dependencies INTEGER,
                            transitive_dependencies INTEGER,
                            jakarta_ready_count INTEGER,
                            needs_migration_count INTEGER,
                            blocked_count INTEGER,
                            readiness_score REAL,
                            risk_level TEXT,
                            raw_report TEXT,
                            UNIQUE(project_path, analysis_time)
                        )
                    """);

            // Blockers table
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS blockers (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            analysis_report_id INTEGER,
                            blocker_type TEXT NOT NULL,
                            description TEXT,
                            affected_artifact TEXT,
                            confidence REAL,
                            created_at TEXT DEFAULT (datetime('now'))
                        )
                    """);

            // Recommendations table
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS recommendations (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            analysis_report_id INTEGER,
                            category TEXT,
                            priority TEXT,
                            description TEXT,
                            action TEXT,
                            estimated_effort TEXT,
                            created_at TEXT DEFAULT (datetime('now'))
                        )
                    """);

            // Migration plans table
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS migration_plans (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            created_at TEXT DEFAULT (datetime('now')),
                            total_phases INTEGER,
                            total_files INTEGER,
                            estimated_duration TEXT,
                            overall_risk_score REAL,
                            raw_plan TEXT,
                            UNIQUE(project_path, created_at)
                        )
                    """);

            // Migration phases table
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS migration_phases (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            plan_id INTEGER NOT NULL,
                            phase_number INTEGER NOT NULL,
                            description TEXT,
                            file_count INTEGER,
                            estimated_duration TEXT,
                            status TEXT DEFAULT 'pending',
                            raw_phase TEXT
                        )
                    """);

            // Migration Issues Registry - maps scanner types to namespaces and refactor
            // recipes
            // This enables looking up what scanner handles which issue type
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS migration_issues_registry (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            scanner_type TEXT NOT NULL UNIQUE,
                            ui_tab_name TEXT NOT NULL,
                            legacy_namespace TEXT NOT NULL,
                            target_namespace TEXT NOT NULL,
                            refactor_recipe TEXT,
                            description TEXT,
                            anticipated_error_messages TEXT,
                            solution_hint TEXT,
                            is_premium BOOLEAN DEFAULT FALSE,
                            created_at TEXT DEFAULT (datetime('now'))
                        )
                    """);

            // Migration Issues - stores found issues from scans
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS migration_issues (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            registry_id INTEGER NOT NULL,
                            file_path TEXT,
                            line_number INTEGER,
                            column_number INTEGER,
                            code_snippet TEXT,
                            issue_severity TEXT DEFAULT 'medium',
                            is_resolved BOOLEAN DEFAULT FALSE,
                            resolved_at TEXT,
                            created_at TEXT DEFAULT (datetime('now')),
                            FOREIGN KEY (registry_id) REFERENCES migration_issues_registry(id)
                        )
                    """);

            // Indexes for efficient querying
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_deps_project ON dependencies(project_path)");
            stmt.execute(
                    "CREATE INDEX IF NOT EXISTS idx_edges_from ON dependency_edges(project_path, from_group_id, from_artifact_id)");
            stmt.execute(
                    "CREATE INDEX IF NOT EXISTS idx_edges_to ON dependency_edges(project_path, to_group_id, to_artifact_id)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_blockers_project ON blockers(project_path)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_recommendations_project ON recommendations(project_path)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_phases_plan ON migration_phases(plan_id)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_issues_project ON migration_issues(project_path)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_issues_registry ON migration_issues(registry_id)");

            // Recipe executions table (Req: "New record is added to the history DB every
            // time a refactor recipe is started")
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS recipe_executions (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            project_path TEXT NOT NULL,
                            recipe_name TEXT NOT NULL,
                            executed_at TEXT DEFAULT (datetime('now')),
                            success BOOLEAN,
                            message TEXT,
                            undo_execution_id INTEGER,
                            is_undo BOOLEAN DEFAULT FALSE,
                            FOREIGN KEY (undo_execution_id) REFERENCES recipe_executions(id)
                        )
                    """);
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_recipe_exec_project ON recipe_executions(project_path)");

            // Changed files join table (Req: "stored in a separate DB table with a join key
            // to the main history table")
            stmt.execute("""
                        CREATE TABLE IF NOT EXISTS recipe_changed_files (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            execution_id INTEGER NOT NULL,
                            file_path TEXT NOT NULL,
                            original_content TEXT,
                            FOREIGN KEY(execution_id) REFERENCES recipe_executions(id) ON DELETE CASCADE
                        )
                    """);
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_changed_files_exec ON recipe_changed_files(execution_id)");

            conn.commit();
            log.info("Database tables created/verified at {}", dbPath);
        }
    }

    static void updateSchema(Connection conn, int dbVersion) throws SQLException {
        // Check and apply schema updates for future versions
        try (Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery("PRAGMA user_version")) {
            int version = rs.getInt(1);
            if (version < dbVersion) {
                if (version < 2) {
                    // Only delete scan data tables if upgrading from version 1 (not fresh install)
                    if (version == 1) {
                        deleteScanDataTables(stmt);
                    }

                    // Upgrade to version 2: add refactoring history tables
                    stmt.execute("""
                                CREATE TABLE IF NOT EXISTS recipe_executions (
                                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                                    project_path TEXT NOT NULL,
                                    recipe_name TEXT NOT NULL,
                                    executed_at TEXT DEFAULT (datetime('now')),
                                    success BOOLEAN,
                                    message TEXT,
                                    undo_execution_id INTEGER,
                                    is_undo BOOLEAN DEFAULT FALSE,
                                    FOREIGN KEY (undo_execution_id) REFERENCES recipe_executions(id)
                                )
                            """);
                    stmt.execute(
                            "CREATE INDEX IF NOT EXISTS idx_recipe_exec_project ON recipe_executions(project_path)");

                    stmt.execute("""
                                CREATE TABLE IF NOT EXISTS recipe_changed_files (
                                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                                    execution_id INTEGER NOT NULL,
                                    file_path TEXT NOT NULL,
                                    original_content TEXT,
                                    FOREIGN KEY(execution_id) REFERENCES recipe_executions(id) ON DELETE CASCADE
                                )
                            """);
                    stmt.execute(
                            "CREATE INDEX IF NOT EXISTS idx_changed_files_exec ON recipe_changed_files(execution_id)");
                }
                stmt.execute("PRAGMA user_version = " + dbVersion);
                log.info("Database schema updated to version {}", dbVersion);
            }
        }
    }

    /**
     * Deletes scan data tables while preserving recipe history.
     * This is called on schema upgrade to simplify migration logic.
     */
    private static void deleteScanDataTables(Statement stmt) throws SQLException {
        // Delete scan-related tables (order matters due to foreign keys)
        String[] scanDataTables = {
            "migration_phases",
            "migration_plans",
            "migration_issues",
            "blockers",
            "recommendations",
            "dependency_edges",
            "dependencies",
            "analysis_reports"
        };

        for (String tableName : scanDataTables) {
            try {
                stmt.execute("DROP TABLE IF EXISTS " + tableName);
                log.info("Dropped scan data table: {}", tableName);
            } catch (SQLException e) {
                log.warn("Could not drop table {} (may not exist): {}", tableName, e.getMessage());
            }
        }

        // Note: We preserve these tables:
        // - projects (project metadata)
        // - recipe_executions (history of recipe runs)
        // - recipe_changed_files (file content for undo/rollback)
        // - migration_issues_registry (scanner type mappings)
        // - metadata (schema version tracking)
    }
}
