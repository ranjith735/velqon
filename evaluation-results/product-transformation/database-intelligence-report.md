# VELQON — Database Intelligence Report

## 1. Implementation
- **Service**: `backend/src/main/java/com/velqon/service/DatabaseIntelligenceService.java` inspects project configuration files (`pom.xml`, `build.gradle`, `package.json`, `.yml`, `.properties`), SQL migration files (`.sql`, `/migration/`, `db/migrate`), and entity/document classes (`@Entity`, `@Document`, `@Table`, `@ManyToOne`, `@OneToMany`, `@JoinColumn`).
- **Supported Detection**:
  - **SQL**: PostgreSQL, MySQL, H2, Spring Data JPA / Hibernate, Prisma ORM, Flyway, Liquibase, and SQL migration scripts.
  - **NoSQL**: MongoDB, Spring Data MongoDB, Mongoose ODM, and `@Document(collection = ...)` mappings.
- **Safety Boundary**: Reports `liveConnectionActive = false` and `"Configuration-level analysis only; live DB inspection requires explicit authorized credentials."` — never probes unauthorized or external databases.
- **API Endpoint**: `POST /api/tools/projects/{id}/analyze-database` in `ToolCenterController.java` (registered in `/api/tools/catalog` as `database-intelligence`).
- **Frontend UI**: Integrated into `ToolCenterPanel.jsx` (`Analyze Database` button and structured `DatabaseReport` display).

## 2. Verification Evidence
- Unit test `databaseIntelligenceDetectsSqlAndNoSqlWithoutLiveConnection` in `ConversationAndDatabaseTest.java` verified PostgreSQL + JPA + Flyway + FK detection, MongoDB + `@Document` detection, empty project fallback, and `liveConnectionActive == false` (`66/66` Maven tests passed).
- Live HTTP check `POST /api/tools/projects/{id}/analyze-database` returned `200` with `liveConnectionActive: false`.
