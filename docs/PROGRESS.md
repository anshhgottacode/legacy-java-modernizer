# Project Progress & Week-by-Week Handoff Ledger

> **Rule:** Update this file at every milestone and before closing a weekly conversation. Every new week's conversation MUST read this file first so completed work is never repeated and scope stays locked to the active week.

## Current State
- **Last Completed Week:** Week 2 — *Core Library Deep-Dives (Toy Prototypes)* (**Partner B & Shared `modernizer-core` Checkpoint Complete**)
- **Next Active Week:** **Week 3** — *Build the Code Scanner, Docker Sandbox Setup & Planner/Orchestrator Skeleton*
- **Team Split:** Partner A (`scanner`, `sandbox`, OpenRewrite, `benchmark-repos`) | Partner B (`agents`, AI repair, `git`, `cli`)

---

## Week 2 Status (`Complete` — Partner B & Shared Checkpoint Verified on `feat/week2-prototypes`)

### Completed & Verified
- **Spring AI + Boot BOM Alignment (`ADR-004`):** Aligned `<spring-ai.version>` in root `pom.xml` from `2.0.1` (Spring Boot 4.1.x / Spring Framework 7) to `1.0.3` for `spring-boot-starter-parent:3.4.1` compatibility.
- **Day 1 & Day 3 — `modernizer-agents` Spring AI + Ollama Prototype (Test-Scoped):**
  - Added test-scoped `spring-ai-starter-model-ollama` and `spring-boot-starter-test` to `modernizer-agents/pom.xml`, plus `modernizer-agents/src/test/resources/application.properties` (`qwen2.5-coder:7b`, `temperature=0.15`).
  - Built `OllamaStructuredOutputPrototypeTest` (`fixesJavaxImportsIntoStructuredRecord`, `migratesSecurityConfigWithoutWebSecurityConfigurerAdapter`) deserializing fixes into `JavaFixResult` via `ChatClient.entity(...)` with TCP reachability guard (`Assumptions.assumeTrue`).
- **Day 2 & Day 3 — `modernizer-git` Eclipse JGit Prototype (Test-Scoped):**
  - Added test-scoped `org.eclipse.jgit:7.5.0.202512021534-r` (`ADR-005`) and `junit-jupiter` to `modernizer-git/pom.xml`.
  - Built `JGitBranchAndDiffPrototypeTest` (`createsFeatureBranchAndPrintsUnifiedDiff`, `capturesAddedModifiedAndDeletedFilesAsDiffEntries`) covering branch creation, working-tree vs commit diffs, `DiffEntry` (`ADD`/`MODIFY`/`DELETE`), and `setUpdate(true)` deletion staging.
- **Day 4 — Shared `modernizer-core` Port Interfaces & Mocks:**
  - Added `com.modernizer.core.port.CodeScanner` and `com.modernizer.core.port.TestRunner`.
  - Added `com.modernizer.core.mock.MockCodeScanner` (modeled on `benchmark-repos/legacy-employee-crud` issues) and `com.modernizer.core.mock.MockTestRunner`, verified by `MockContractsTest` (`2/2` tests passing).
- **Git & Verification Status:** Active branch `feat/week2-prototypes` (ready to commit & PR into `main`); Partner A's standalone Week 2 `JavaParser` / Docker CLI prototype was not part of this branch.

---

## Week 1 Status (`Complete` — Verified)

### Completed & Verified
- **Day 1 — Baseline Legacy App:** Created `benchmark-repos/legacy-employee-crud/` (5-class Java 8 / Spring Boot `2.7.18` CRUD app with JPA, Spring Security 5 `WebSecurityConfigurerAdapter`, `javax.*`, and 5 JUnit 4 tests including `deleteEmployeeRemovesRecordAndReturnsNoContent`). Keep this directory **unmodified** as Benchmark #1 for Weeks 4–5.
- **Days 2–3 — Manual Migration & Error Log:** Created `manual-migration-lab/` (saved on Git branch `week1/manual-migration`), upgraded to Java 21 + Spring Boot `3.4.1`, migrated `javax.*` → `jakarta.*`, migrated `SecurityConfig` to Spring Security 6 (`SecurityFilterChain` + `UserDetailsService`), migrated tests to JUnit 5 Jupiter (`5/5` passing), and documented all breaking errors in `docs/WEEK1_BREAKING_ERRORS.md`.
- **Day 4 — Maven Multi-Module Skeleton:** Created root `pom.xml` (`com.modernizer:legacy-java-modernizer:0.1.0-SNAPSHOT`, Java 21, `spring-boot-starter-parent:3.4.1`, `spring-ai-bom:2.0.1`) and 7 submodule POMs (`modernizer-core`, `modernizer-scanner`, `modernizer-sandbox`, `modernizer-refactor`, `modernizer-git`, `modernizer-agents`, `modernizer-cli`). Verified reactor build (`8/8 SUCCESS`).
- **Day 5 — `modernizer-core` Shared Contracts:** Implemented 11 types in `com.modernizer.core.model` (`MigrationManifest`, `CodeIssue`, `IssueCategory`, `MigrationPlan`, `MigrationStep`, `StepStrategy`, `TestRunResult`, `CompilerError`, `TestFailure`, `ReviewDecision`, `RiskLevel`) with defensive immutable compact constructors, plus `CoreContractsTest` (`3/3` tests passing, full reactor `mvn clean test` `8/8 SUCCESS`).
- **Workspace Continuity & Governance:** Created `RULES.md`, `AGENTS.md`, `.gitignore`, `docs/PROGRESS.md`, `docs/ARCHITECTURE_DECISIONS.md` (`ADR-001` to `ADR-003`), and `.agents/skills/weekly-build-learn/SKILL.md`.

---

## Next Week Entry Scope: Week 3 (Do Not Re-Do Weeks 1–2)
- **Shared Interface Handoff (`modernizer-core`):**
  - Partner A implements `com.modernizer.core.port.CodeScanner` (`MigrationManifest scan(Path repoPath)`) in `modernizer-scanner` and `com.modernizer.core.port.TestRunner` (`TestRunResult runTests(Path repoPath, int javaVersion)`) in `modernizer-sandbox`.
  - Partner B consumes `CodeScanner` and `TestRunner` in `modernizer-agents` using `MockCodeScanner` and `MockTestRunner` until Partner A's real implementations land.
- **Partner A Focus (`modernizer-scanner`, `modernizer-sandbox` Part 1):**
  - Parse `pom.xml` with `MavenXpp3Reader` (`maven-model`) for `<java.version>` and `<spring-boot-starter-parent>`.
  - Walk `src/main/java` and `src/test/java` with `JavaParser` (`VoidVisitorAdapter`) to detect `javax.*`, `WebSecurityConfigurerAdapter`, removed JDK 8 APIs, and `@Test` + `assert*` counts into `MigrationManifest`.
  - Set up `docker-java` (`docker-java-core` + `docker-java-transport-okhttp`) to pull `eclipse-temurin:8-jdk` and `eclipse-temurin:21-jdk`.
- **Partner B Focus (`modernizer-agents` — Planner + Orchestrator State Loop Skeleton):**
  - Build **Migration Planner** (`ChatClient` + `qwen2.5-coder:7b` + `.entity(MigrationPlan.class)` with markdown-fence JSON fallback) consuming `MigrationManifest`.
  - Build `MigrationOrchestratorService` state machine (`SCAN -> BASELINE_TEST -> PLAN -> DETERMINISTIC_REFACTOR -> TEST_LOOP (max 3-4 retries) -> REVIEW -> PR`) wired against `MockCodeScanner` and `MockTestRunner`.
- **Shared Week 3 Checkpoint:**
  - Partner A scans real legacy repos into JSON `MigrationManifest`; Partner B runs the orchestrator state machine end-to-end against mocks using local Ollama.
