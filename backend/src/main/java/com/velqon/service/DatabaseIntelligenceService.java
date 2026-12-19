package com.velqon.service;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.velqon.model.GeneratedFile;
import org.bson.Document;
import org.springframework.stereotype.Component;

import java.sql.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class DatabaseIntelligenceService {

    private static final Pattern ENTITY_PATTERN = Pattern.compile("@(Entity|Document|Table)\\b");
    private static final Pattern TABLE_NAME_PATTERN = Pattern.compile("@Table\\(\\s*name\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern DOC_NAME_PATTERN = Pattern.compile("@Document\\(\\s*collection\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern CLASS_NAME_PATTERN = Pattern.compile("class\\s+([A-Za-z0-9_]+)");
    private static final Pattern FK_PATTERN = Pattern.compile("@(ManyToOne|OneToMany|JoinColumn)\\b");

    public DatabaseReport inspectProject(List<GeneratedFile> files) {
        return inspectProject(files, resolveEnvTargets());
    }

    public DatabaseReport inspectProject(List<GeneratedFile> files, LiveTargets targets) {
        List<GeneratedFile> safeFiles = files == null ? List.of() : files;
        Set<String> technologies = new LinkedHashSet<>();
        Set<String> orms = new LinkedHashSet<>();
        List<String> configFiles = new ArrayList<>();
        List<String> migrations = new ArrayList<>();
        List<String> entities = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();

        for (GeneratedFile file : safeFiles) {
            String path = file.getPath() == null ? "" : file.getPath();
            String content = file.getContent() == null ? "" : file.getContent();
            String lower = content.toLowerCase(Locale.ROOT);
            String lowerPath = path.toLowerCase(Locale.ROOT);

            if (lowerPath.endsWith("pom.xml") || lowerPath.endsWith("build.gradle")
                    || lowerPath.endsWith("package.json") || lowerPath.endsWith(".yml")
                    || lowerPath.endsWith(".properties")) {
                configFiles.add(path);
                if (lower.contains("postgresql") || lower.contains("jdbc:postgresql") || lower.contains("pg\"")) {
                    technologies.add("PostgreSQL (SQL)");
                }
                if (lower.contains("mysql") || lower.contains("jdbc:mysql")) {
                    technologies.add("MySQL (SQL)");
                }
                if (lower.contains("mongodb") || lower.contains("spring-boot-starter-data-mongodb")) {
                    technologies.add("MongoDB (NoSQL)");
                }
                if (lower.contains("h2database") || lower.contains("jdbc:h2")) {
                    technologies.add("H2 (SQL)");
                }
                if (lower.contains("spring-boot-starter-data-jpa") || lower.contains("hibernate") || lower.contains("prisma")) {
                    orms.add(lower.contains("prisma") ? "Prisma ORM" : "Spring Data JPA / Hibernate");
                }
                if (lower.contains("spring-boot-starter-data-mongodb") || lower.contains("mongoose")) {
                    orms.add(lower.contains("mongoose") ? "Mongoose ODM" : "Spring Data MongoDB");
                }
                if (lower.contains("flyway") || lower.contains("liquibase")) {
                    orms.add(lower.contains("flyway") ? "Flyway" : "Liquibase");
                }
            }

            if (lowerPath.endsWith(".sql") || lowerPath.contains("/migration/") || lowerPath.contains("db/migrate")) {
                migrations.add(path);
            }

            if (ENTITY_PATTERN.matcher(content).find()) {
                String cls = extractGroup(CLASS_NAME_PATTERN, content, path);
                String table = extractGroup(TABLE_NAME_PATTERN, content, null);
                String coll = extractGroup(DOC_NAME_PATTERN, content, null);
                boolean hasFk = FK_PATTERN.matcher(content).find();
                String detail = cls
                        + (table != null ? " -> table:" + table : "")
                        + (coll != null ? " -> collection:" + coll : "")
                        + (hasFk ? " (relational FK)" : "");
                entities.add(detail);
            }
        }

        List<LiveDatabaseSchema> liveSchemas = new ArrayList<>();
        boolean anyConfigured = targets != null && (targets.hasPostgres() || targets.hasMySql() || targets.hasMongo());
        boolean anyConnected = false;
        boolean anyFailed = false;
        StringBuilder note = new StringBuilder();

        if (targets != null) {
            if (targets.hasPostgres()) {
                LiveDatabaseSchema pg = inspectJdbc("PostgreSQL", targets.postgresUrl(), targets.postgresUser(), targets.postgresPassword());
                liveSchemas.add(pg);
                if (pg.connected()) {
                    anyConnected = true;
                    technologies.add(pg.databaseProduct() + " (Live)");
                } else {
                    anyFailed = true;
                }
            }
            if (targets.hasMySql()) {
                LiveDatabaseSchema my = inspectJdbc("MySQL", targets.mysqlUrl(), targets.mysqlUser(), targets.mysqlPassword());
                liveSchemas.add(my);
                if (my.connected()) {
                    anyConnected = true;
                    technologies.add(my.databaseProduct() + " (Live)");
                } else {
                    anyFailed = true;
                }
            }
            if (targets.hasMongo()) {
                LiveDatabaseSchema mg = inspectMongo(targets.mongoUri(), targets.mongoDatabase());
                liveSchemas.add(mg);
                if (mg.connected()) {
                    anyConnected = true;
                    technologies.add("MongoDB (Live)");
                } else {
                    anyFailed = true;
                }
            }
        }

        String connectionStatus;
        if (!anyConfigured) {
            connectionStatus = "NOT_CONFIGURED";
            note.append("Live database inspection is NOT_CONFIGURED (set VELQON_INSPECT_POSTGRES_URL, VELQON_INSPECT_MYSQL_URL, or VELQON_INSPECT_MONGO_URI with least-privilege read-only credentials).");
        } else if (anyConnected && !anyFailed) {
            connectionStatus = "CONNECTED";
            note.append("Live read-only database inspection succeeded across ").append(liveSchemas.size()).append(" configured target(s).");
        } else if (anyConnected) {
            connectionStatus = "PARTIAL";
            note.append("Live read-only inspection succeeded for some targets; others failed.");
        } else {
            connectionStatus = "CONNECTION_FAILED";
            note.append("Configured live database target(s) could not be reached.");
        }

        if (technologies.isEmpty()) {
            recommendations.add("No SQL or NoSQL database driver detected in project files.");
        } else {
            if (technologies.stream().anyMatch(t -> t.contains("SQL")) && migrations.isEmpty()) {
                recommendations.add("Add versioned Flyway/Liquibase SQL migrations before production deployment.");
            }
            if (liveSchemas.stream().anyMatch(s -> s.connected() && s.tablesOrCollections().isEmpty())) {
                recommendations.add("Connected database currently has no user tables or collections.");
            }
            if (technologies.stream().anyMatch(t -> t.contains("MongoDB"))) {
                recommendations.add("Ensure compound indexes match primary query filters in MongoDB repositories.");
            }
        }

        return new DatabaseReport(
                new ArrayList<>(technologies),
                new ArrayList<>(orms),
                configFiles,
                migrations,
                entities,
                recommendations,
                anyConnected,
                connectionStatus,
                note.toString(),
                liveSchemas
        );
    }

    private LiveDatabaseSchema inspectJdbc(String label, String url, String user, String password) {
        DriverManager.setLoginTimeout(3);
        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            conn.setReadOnly(true);
            DatabaseMetaData meta = conn.getMetaData();
            String product = meta.getDatabaseProductName() + " " + meta.getDatabaseProductVersion();
            String catalog = conn.getCatalog();
            List<TableMetadata> tables = new ArrayList<>();

            try (ResultSet rs = meta.getTables(catalog, null, "%", new String[]{"TABLE"})) {
                int count = 0;
                while (rs.next() && count < 40) {
                    String schema = rs.getString("TABLE_SCHEM");
                    String tableName = rs.getString("TABLE_NAME");
                    List<String> columns = new ArrayList<>();
                    try (ResultSet cols = meta.getColumns(catalog, schema, tableName, "%")) {
                        while (cols.next() && columns.size() < 30) {
                            columns.add(cols.getString("COLUMN_NAME") + ":" + cols.getString("TYPE_NAME"));
                        }
                    }
                    Set<String> indexes = new LinkedHashSet<>();
                    try (ResultSet idx = meta.getIndexInfo(catalog, schema, tableName, false, true)) {
                        while (idx.next() && indexes.size() < 20) {
                            String idxName = idx.getString("INDEX_NAME");
                            if (idxName != null) indexes.add(idxName);
                        }
                    }
                    List<String> foreignKeys = new ArrayList<>();
                    try (ResultSet fk = meta.getImportedKeys(catalog, schema, tableName)) {
                        while (fk.next() && foreignKeys.size() < 20) {
                            foreignKeys.add(fk.getString("FKCOLUMN_NAME") + "->"
                                    + fk.getString("PKTABLE_NAME") + "." + fk.getString("PKCOLUMN_NAME"));
                        }
                    }
                    tables.add(new TableMetadata(
                            schema != null ? schema + "." + tableName : tableName,
                            columns,
                            new ArrayList<>(indexes),
                            foreignKeys
                    ));
                    count++;
                }
            }
            return new LiveDatabaseSchema(label, product, catalog != null ? catalog : "default", true, "CONNECTED", tables);
        } catch (Exception e) {
            return new LiveDatabaseSchema(label, label, "unknown", false, "ERROR: " + sanitizeError(e.getMessage()), List.of());
        }
    }

    private LiveDatabaseSchema inspectMongo(String uri, String dbName) {
        String effectiveDb = (dbName == null || dbName.isBlank()) ? "test" : dbName.trim();
        try (MongoClient client = MongoClients.create(uri)) {
            MongoDatabase db = client.getDatabase(effectiveDb);
            db.runCommand(new Document("ping", 1));
            List<TableMetadata> collections = new ArrayList<>();
            for (String collName : db.listCollectionNames()) {
                if (collections.size() >= 40) break;
                List<String> indexes = new ArrayList<>();
                for (Document idx : db.getCollection(collName).listIndexes()) {
                    Object name = idx.get("name");
                    if (name != null) indexes.add(String.valueOf(name));
                }
                collections.add(new TableMetadata(collName, List.of(), indexes, List.of()));
            }
            return new LiveDatabaseSchema("MongoDB", "MongoDB", effectiveDb, true, "CONNECTED", collections);
        } catch (Exception e) {
            return new LiveDatabaseSchema("MongoDB", "MongoDB", effectiveDb, false, "ERROR: " + sanitizeError(e.getMessage()), List.of());
        }
    }

    private LiveTargets resolveEnvTargets() {
        return new LiveTargets(
                System.getenv("VELQON_INSPECT_POSTGRES_URL"),
                System.getenv("VELQON_INSPECT_POSTGRES_USER"),
                System.getenv("VELQON_INSPECT_POSTGRES_PASSWORD"),
                System.getenv("VELQON_INSPECT_MYSQL_URL"),
                System.getenv("VELQON_INSPECT_MYSQL_USER"),
                System.getenv("VELQON_INSPECT_MYSQL_PASSWORD"),
                System.getenv("VELQON_INSPECT_MONGO_URI"),
                System.getenv("VELQON_INSPECT_MONGO_DB")
        );
    }

    private String sanitizeError(String msg) {
        if (msg == null) return "Connection failed";
        return msg.replaceAll("://[^@\\s]+@", "://***@");
    }

    private String extractGroup(Pattern p, String text, String fallback) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : fallback;
    }

    public record LiveTargets(
            String postgresUrl,
            String postgresUser,
            String postgresPassword,
            String mysqlUrl,
            String mysqlUser,
            String mysqlPassword,
            String mongoUri,
            String mongoDatabase
    ) {
        public boolean hasPostgres() { return postgresUrl != null && !postgresUrl.isBlank(); }
        public boolean hasMySql() { return mysqlUrl != null && !mysqlUrl.isBlank(); }
        public boolean hasMongo() { return mongoUri != null && !mongoUri.isBlank(); }
    }

    public record TableMetadata(
            String name,
            List<String> columns,
            List<String> indexes,
            List<String> foreignKeys
    ) {}

    public record LiveDatabaseSchema(
            String targetType,
            String databaseProduct,
            String schemaOrDatabase,
            boolean connected,
            String statusMessage,
            List<TableMetadata> tablesOrCollections
    ) {}

    public record DatabaseReport(
            List<String> detectedTechnologies,
            List<String> ormAndMigrationTools,
            List<String> configFilesInspected,
            List<String> migrationFiles,
            List<String> detectedEntitiesOrCollections,
            List<String> recommendations,
            boolean liveConnectionActive,
            String connectionStatus,
            String connectionNote,
            List<LiveDatabaseSchema> liveSchemas
    ) {}
}
