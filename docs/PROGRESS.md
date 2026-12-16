# Project Progress & Week-by-Week Handoff Ledger

> **Rule:** Update this file at every milestone and before closing a weekly conversation. Every new week's conversation MUST read this file first so completed work is never repeated and scope stays locked to the active week.

## Current State
- **Last Completed Week:** Week 2 — *Core Library Deep-Dives (Toy Prototypes)* (**Complete**); **Week 3 Partner A (`modernizer-scanner`, `modernizer-sandbox` Part 1) Complete on `feat/scanner-week3`**; **Week 3 Partner B (`modernizer-agents`) Pending**
- **Next Active Week:** **Week 3 (Partner B)** -> then **Week 4** — *Deterministic Refactoring (`OpenRewrite`) & Sandbox Verification*
- **Team Split:** Partner A (`scanner`, `sandbox`, OpenRewrite, `benchmark-repos`) | Partner B (`agents`, AI repair, `git`, `cli`)

---

## Week 3 Status (`Partner A Complete` on `feat/scanner-week3` | `Partner B Pending`)

### Completed & Verified (Partner A)
- **Day 1 — `modernizer-scanner` POM Analyzer:**
  - Added `org.apache.maven:maven-model:3.9.11` to `modernizer-scanner/pom.xml`.
  - Built `com.modernizer.scanner.PomAnalyzer` (`MavenXpp3Reader`) extracting `javaVersion` (`java.version` / `maven.compiler.*` fallback, normalizing `"1.8"` → `8`, guarding unresolved `${...}`) and `springBootVersion` (`spring-boot-starter-parent`), emitting `POM_DEPENDENCY` `CodeIssue`s (`PomAnalyzerTest`: `4/4` passing).
- **Day 2 — `modernizer-scanner` AST Issue Visitor:**
  - Built `com.modernizer.scanner.JavaSourceIssueAnalyzer` (`VoidVisitorAdapter`) scanning `src/main/java` and `src/test/java` for `javax.persistence`/`javax.servlet`/`javax.validation` imports & inline FQNs (`JAVAX_NAMESPACE`), `WebSecurityConfigurerAdapter` / `GlobalMethodSecurityConfiguration` / `@EnableGlobalMethodSecurity` (`SPRING_SECURITY_5`), and `sun.misc.BASE64Encoder`/`Decoder` + `javax.xml.bind.*` (`REMOVED_JDK_API`) (`JavaSourceIssueAnalyzerTest`: `3/3` passing).
- **Day 3 — Test Baseline Counter & `CodeScanner` Implementation:**
  - Extracted shared `JavaSourceSupport` helper (`JAVA_21` `JavaParser` config, deterministic file walking, Unix-normalized paths).
  - Built `com.modernizer.scanner.TestBaselineAnalyzer` counting `@Test` methods and `assert*` calls per test file under `src/test/java` (`TestBaselineAnalyzerTest`: `3/3` passing).
  - Implemented `com.modernizer.scanner.JavaParserCodeScanner` (`implements CodeScanner`) combining POM, AST source, and test baseline results into `MigrationManifest`.
- **Day 4 — `modernizer-sandbox` Part 1 (`docker-java` + OkHttp):**
  - Added `docker-java-core:3.4.2` and `docker-java-transport-okhttp:3.4.2` to `modernizer-sandbox/pom.xml`.
  - Built `com.modernizer.sandbox.DockerImageManager` (`OkDockerHttpClient`, Windows `npipe` / Unix socket support, `inspectImageCmd` exact-tag check + bounded pull) verifying `maven:3.9-eclipse-temurin-8` and `maven:3.9-eclipse-temurin-21` (`ADR-006`) live against Docker Engine (`DockerImageManagerTest`: `2/2` passing, `0` skipped).
- **Day 5 — Week 3 Partner A Checkpoint & Reactor Verification:**
  - Added `jackson-databind` and `com.modernizer.scanner.ScannerReportCli` (`toJson(MigrationManifest)` + CLI `main`) to `modernizer-scanner`; verified JSON `MigrationManifest` output on `benchmark-repos/legacy-employee-crud` (`1.8`, `2.7.18`, `13` issues, `5` baseline tests, `3` assertions in `EmployeeControllerTest.java`).
  - Full reactor `mvn clean test` passed (`8/8` modules `SUCCESS`: `modernizer-core` `7/7`, `modernizer-scanner` `17/17`, `modernizer-sandbox` `2/2`, `modernizer-git` `2/2`; `modernizer-agents` `2/2` skipped while Ollama offline).

### Pending (Partner B — Week 3)
- Build **Migration Planner** (`ChatClient` + `qwen2.5-coder:7b` + `.entity(MigrationPlan.class)` with markdown-fence JSON fallback) and `MigrationOrchestratorService` state loop (`SCAN -> BASELINE_TEST -> PLAN -> DETERMINISTIC_REFACTOR -> TEST_LOOP -> REVIEW -> PR`) wired against `MockCodeScanner` and `MockTestRunner`.

---

## Week 2 Status (`Complete` — Partner B merged on `main`; Partner A verified on `feat/scanner-week2`)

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
- **Days 1–3 (Partner A) — `modernizer-scanner` JavaParser Prototypes & Docker CLI Sandboxing:**
  - Added `com.github.javaparser:javaparser-core:3.28.2` and `junit-jupiter` (`test` scope) to `modernizer-scanner/pom.xml`.
  - Built `AstParsePrototype` (`StaticJavaParser.parse(Path)`) + `AstParsePrototypeTest` (`2/2` tests) and `ToyAstVisitorPrototype` (`VoidVisitorAdapter<Collector>` extracting `javax.*` imports with line numbers and `@Test` method names) + `ToyAstVisitorPrototypeTest` (`2/2` tests), verified against `benchmark-repos/legacy-employee-crud/`.
  - Verified Docker `29.10.2` and ran `mvn clean test -B` with `-v ~/.m2:/root/.m2` on an isolated copy of `legacy-employee-crud` inside `maven:3.9-eclipse-temurin-8` (`5/5` passed, `01:32 min`) and `maven:3.9-eclipse-temurin-21` (`5/5` passed, `01:09 min`) (`ADR-006`).
- **Git & Verification Status:** Partner B's `feat/week2-prototypes` merged into `main` (`6587aa2`); `feat/scanner-week2` fast-forwarded onto `main` with Partner A's scanner prototypes and `ADR-006` ready for PR.

---

## Week 1 Status (`Complete` — Verified)

### Completed & Verified
- **Day 1 — Baseline Legacy App:** Created `benchmark-repos/legacy-employee-crud/` (5-class Java 8 / Spring Boot `2.7.18` CRUD app with JPA, Spring Security 5 `WebSecurityConfigurerAdapter`, `javax.*`, and 5 JUnit 4 tests including `deleteEmployeeRemovesRecordAndReturnsNoContent`). Keep this directory **unmodified** as Benchmark #1 for Weeks 4–5.
- **Days 2–3 — Manual Migration & Error Log:** Created `manual-migration-lab/` (saved on Git branch `week1/manual-migration`), upgraded to Java 21 + Spring Boot `3.4.1`, migrated `javax.*` → `jakarta.*`, migrated `SecurityConfig` to Spring Security 6 (`SecurityFilterChain` + `UserDetailsService`), migrated tests to JUnit 5 Jupiter (`5/5` passing), and documented all breaking errors in `docs/WEEK1_BREAKING_ERRORS.md`.
- **Day 4 — Maven Multi-Module Skeleton:** Created root `pom.xml` (`com.modernizer:legacy-java-modernizer:0.1.0-SNAPSHOT`, Java 21, `spring-boot-starter-parent:3.4.1`, `spring-ai-bom:2.0.1`) and 7 submodule POMs (`modernizer-core`, `modernizer-scanner`, `modernizer-sandbox`, `modernizer-refactor`, `modernizer-git`, `modernizer-agents`, `modernizer-cli`). Verified reactor build (`8/8 SUCCESS`).
- **Day 5 — `modernizer-core` Shared Contracts:** Implemented 11 types in `com.modernizer.core.model` (`MigrationManifest`, `CodeIssue`, `IssueCategory`, `MigrationPlan`, `MigrationStep`, `StepStrategy`, `TestRunResult`, `CompilerError`, `TestFailure`, `ReviewDecision`, `RiskLevel`) with defensive immutable compact constructors, plus `CoreContractsTest` (`3/3` tests passing, full reactor `mvn clean test` `8/8 SUCCESS`).
- **Workspace Continuity & Governance:** Created `RULES.md`, `AGENTS.md`, `.gitignore`, `docs/PROGRESS.md`, `docs/ARCHITECTURE_DECISIONS.md` (`ADR-001` to `ADR-003`), and `.agents/skills/weekly-build-learn/SKILL.md`.

---

## Next Week Entry Scope: Week 4 (Partner A) & Remaining Week 3 (Partner B)
- **Shared Interface Handoff (`modernizer-core`):**
  - Partner A's `JavaParserCodeScanner` (`CodeScanner`) is ready on `feat/scanner-week3` for PR review and merge to `main`.
  - Partner B still needs to complete Week 3 (`MigrationPlannerAgent` + `MigrationOrchestratorService` using `MockCodeScanner` / `MockTestRunner`) before the Week 4 Integration Milestone replaces mocks with Partner A's real implementations.
- **Partner A Focus — Week 4 (`modernizer-sandbox` Part 2 & `modernizer-refactor` OpenRewrite):**
  - Implement `DockerTestRunner` (`implements TestRunner`) mounting target repos and `~/.m2` into `maven:3.9-eclipse-temurin-21` / `-8`, running `mvn test -B`, parsing `target/surefire-reports/TEST-*.xml` via `DocumentBuilderFactory` into `TestFailure`s, and regex-parsing `[ERROR]` lines into `CompilerError`s.
  - Integrate OpenRewrite (`UpgradeToJava21`, `UpgradeSpringBoot_3_4`) in `modernizer-refactor` via `maven-invoker` (`rewrite-maven-plugin:run`) to avoid Spring Boot classpath collisions.
- **Partner B Focus — After Week 3 Completion → Week 4 (`modernizer-git` + AI Refactor):**
  - Build `GitWorkspaceService` with JGit (temp clone, `ai-modernize/java21-sb3` branch, commit per phase, `DiffFormatter` unified diffs) and `AiRefactorAgent` (Spring AI + Ollama targeted repair prompts).
