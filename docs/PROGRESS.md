# Project Progress & Week-by-Week Handoff Ledger

> **Rule:** Update this file at every milestone and before closing a weekly conversation. Every new week's conversation MUST read this file first so completed work is never repeated and scope stays locked to the active week.

## Current State
- **Last Completed Week:** Week 3 (`Complete` — merged on `main`: Partner A PR #3 `6f9fdbd`, Partner B PR #4 `f45c56e`)
- **Active Week:** **Week 4** — *Deterministic Refactoring (`OpenRewrite`), Docker Verification, `JGit` Workspace & `AiRefactorAgent`* (**Partner A `Complete` — ready for PR; Partner B pending**)
- **Team Split:** Partner A (`scanner`, `sandbox`, OpenRewrite, `benchmark-repos`) | Partner B (`agents`, AI repair, `git`, `cli`)

---

## Week 4 Status (`Partner A Complete` — Pending Partner B & Live Docker/OpenRewrite/Ollama Run)

### Completed & Verified (Partner A)
- **Day 1 — `modernizer-sandbox` Container Runner & `javac` Error Parser:**
  - Built `com.modernizer.sandbox.CompilerErrorLogParser` regex-parsing `[ERROR] <path>:[line,col] <msg>` with optional columns, `symbol:`/`location:` continuation line folding, `/workspace/` and Windows `/C:/...` path normalization, and compile-vs-Surefire failure disambiguation (`CompilerErrorLogParserTest`: `3/3` passing).
  - Built `com.modernizer.sandbox.DockerTestRunner` (`implements TestRunner, AutoCloseable`) mounting `<repo>` → `/workspace` and `~/.m2/repository` → `/root/.m2/repository` into `maven:3.9-eclipse-temurin-8`/`21`, supporting `./mvnw` vs `mvn test -B`, streaming stdout/stderr logs, enforcing `awaitStatusCode` timeouts, and force-removing containers in `finally`.
- **Day 2 — `modernizer-sandbox` Surefire XML DOM Parser:**
  - Built `com.modernizer.sandbox.SurefireReportParser` using XXE-hardened `DocumentBuilderFactory` (`FEATURE_SECURE_PROCESSING` + `disallow-doctype-decl`) to parse `target/surefire-reports/TEST-*.xml` (`<failure>` + `<error>` elements) into `TestFailure`s and clear stale reports prior to each container run (`SurefireReportParserTest`: `3/3` passing; `DockerTestRunnerTest`: `3` offline passing, `1` live Docker test skipped while Docker Desktop is stopped).
- **Day 3 — `modernizer-refactor` OpenRewrite Runner (`maven-invoker`):**
  - Added `org.apache.maven.shared:maven-invoker:3.3.0` and `junit-jupiter` to `modernizer-refactor/pom.xml`.
  - Built `OpenRewriteResult` and `com.modernizer.refactor.openrewrite.OpenRewriteRunner` (`ADR-011`) extracting `StepStrategy.OPENREWRITE_RECIPE` steps from `MigrationPlan` (with fallback to `UpgradeToJava21` + `UpgradeSpringBoot_3_4`), mapping recipe prefixes to `rewrite-migrate-java`/`rewrite-spring`/`rewrite-testing-frameworks` coordinates, and resolving `mvnw`/`MAVEN_HOME`/`M2_HOME`/`PATH` (`OpenRewriteRunnerTest`: `4` offline passing, `1` gated live test `-Dmodernizer.live.openrewrite=true`).
- **Day 4 — Spring DI Real Port Wiring (`modernizer-agents`):**
  - Added `com.modernizer.agents.orchestrator.PartnerAPortsConfig` registering `JavaParserCodeScanner`, `DockerTestRunner` (`destroyMethod = "close"`), and `OpenRewriteRunner` (`ADR-011`).
  - Updated `AgentsDefaultConfig` with `@Bean @ConditionalOnMissingBean(PipelineHooks.class) defaultPipelineHooks(ObjectProvider<OpenRewriteRunner>)` and `MigrationOrchestratorService` with an `@Autowired` 4-arg constructor accepting `ObjectProvider<PipelineHooks>`, verified by `PartnerAPortsWiringTest` (`2` offline passing, `1` gated live checkpoint test `-Dmodernizer.live.checkpoint=true`).
- **Day 5 — Week 4 Partner A Checkpoint & Closeout:**
  - Verified full 8-module reactor `mvn clean test -B` (`0` failures/errors; live Docker/Ollama/OpenRewrite tests guarded cleanly by `Assumptions`) and documented `ADR-010` & `ADR-011`.

### Remaining for Week 4 (Partner B)
- **`modernizer-git`:** Promote `org.eclipse.jgit` from `test` to `compile` scope in `modernizer-git/pom.xml` and implement `GitWorkspaceService` (clone/copy to temp workspace, `ai-modernize/java21-sb3` branch, stage/commit per phase, unified `git diff` via `DiffFormatter`).
- **`modernizer-refactor` (AI Repair):** Add Spring AI `ChatClient` + `CodePatch(filePath, updatedFullFileContent, explanation)` `AiRefactorAgent` with tight single-file prompts (`CompilerError`/`TestFailure` + Spring Boot 3 cheat-sheet), then wire `AiRefactorAgent` + `GitWorkspaceService` into `PipelineHooks` alongside Partner A's `PartnerAPortsConfig`.

---

## Week 3 Status (`Complete` — Merged on `main`: PR #3 `6f9fdbd` & PR #4 `f45c56e`)

### Completed & Verified (Partner A)
- **Day 1 — `modernizer-scanner` POM Analyzer:**
  - Added `org.apache.maven:maven-model:3.9.11` to `modernizer-scanner/pom.xml`.
  - Built `com.modernizer.scanner.PomAnalyzer` (`MavenXpp3Reader`) extracting `javaVersion` (`java.version` / `maven.compiler.*` fallback, normalizing `"1.8"` → `8`, guarding unresolved `${...}`) and `springBootVersion` (`spring-boot-starter-parent`), emitting `POM_DEPENDENCY` `CodeIssue`s (`PomAnalyzerTest`: `4/4` passing).
- **Day 2 — `modernizer-scanner` AST Issue Visitor:**
  - Built `com.modernizer.scanner.JavaSourceIssueAnalyzer` (`VoidVisitorAdapter`) scanning `src/main/java` and `src/test/java` for `javax.persistence`/`javax.servlet`/`javax.validation` imports & inline FQNs (`JAVAX_NAMESPACE`), `WebSecurityConfigurerAdapter` / `GlobalMethodSecurityConfiguration` / `@EnableGlobalMethodSecurity` (`SPRING_SECURITY_5`), and `sun.misc.BASE64Encoder`/`Decoder` + `javax.xml.bind.*` (`REMOVED_JDK_API`) (`JavaSourceIssueAnalyzerTest`: `3/3` passing).
- **Day 3 — Test Baseline Counter & `CodeScanner` Implementation:**
  - Extracted shared `JavaSourceSupport` helper (`JAVA_21` `JavaParser` config, deterministic file walking, Unix-normalized paths).
  - Built `com.modernizer.scanner.TestBaselineAnalyzer` counting `@Test` methods and `assert*` calls per test file under `src/test/java` (`TestBaselineAnalyzerTest`: `3/3` passing).
  - Implemented `com.modernizer.scanner.JavaParserCodeScanner` (`implements CodeScanner`) combining POM, AST source, and test baseline results into `MigrationManifest` (`ADR-007`).
- **Day 4 — `modernizer-sandbox` Part 1 (`docker-java` + OkHttp):**
  - Added `docker-java-core:3.4.2` and `docker-java-transport-okhttp:3.4.2` to `modernizer-sandbox/pom.xml`.
  - Built `com.modernizer.sandbox.DockerImageManager` (`OkDockerHttpClient`, Windows `npipe` / Unix socket support, `inspectImageCmd` exact-tag check + bounded pull) verifying `maven:3.9-eclipse-temurin-8` and `maven:3.9-eclipse-temurin-21` (`ADR-006`, `ADR-007`) live against Docker Engine (`DockerImageManagerTest`: `2/2` passing, `0` skipped).
- **Day 5 — Week 3 Partner A Checkpoint:**
  - Added `jackson-databind` and `com.modernizer.scanner.ScannerReportCli` (`toJson(MigrationManifest)` + CLI `main`) to `modernizer-scanner`; verified JSON `MigrationManifest` output on `benchmark-repos/legacy-employee-crud` (`1.8`, `2.7.18`, `13` issues, `5` baseline tests, `3` assertions in `EmployeeControllerTest.java`).

### Completed & Verified (Partner B)
- **Day 1 — `modernizer-agents` Compile-Scope Spring AI & `MigrationPlannerAgent`:**
  - Promoted `spring-ai-starter-model-ollama` to compile scope in `modernizer-agents/pom.xml` while keeping `application.properties` test-scoped to avoid colliding with `modernizer-cli` (`ADR-002`).
  - Built `com.modernizer.agents.planner.MigrationPlannerAgent` serializing `MigrationManifest` to JSON and calling `ChatClient` + `qwen2.5-coder:7b` to produce a dependency-ordered `MigrationPlan`.
- **Day 2 — Planner JSON Sanitizer, Bounded Retry & Order Normalization:**
  - Switched `MigrationPlannerAgent` to explicit `BeanOutputConverter<MigrationPlan>` + `.call().content()` (`ADR-008`) so noisy local model outputs wrapped in prose or ```` ```json ... ``` ```` fences are extracted via `extractJsonObject(...)` in a single LLM call, with `MAX_PARSE_ATTEMPTS = 2` corrective retry and ascending `order` normalization.
  - Verified with `MigrationPlannerAgentTest` (`6/6` offline unit tests) and `MigrationPlannerLiveTest` (`1/1` live Ollama test against `MockCodeScanner`).
- **Day 3 — Core Orchestrator State Machine:**
  - Built `OrchestratorState` (`SCAN -> BASELINE_TEST -> PLAN -> DETERMINISTIC_REFACTOR -> TEST_LOOP -> REVIEW -> PR -> COMPLETED | NEEDS_HUMAN_REVIEW`), immutable `MigrationRunReport`, and `MigrationOrchestratorService` with `DEFAULT_MAX_REPAIR_RETRIES = 3`, fail-closed human-review escalation, and pluggable `PipelineHooks`.
  - Verified all transition paths and retry bounds in `MigrationOrchestratorServiceTest` (`5/5` tests).
- **Day 4 — Spring DI Mock Port Defaults & End-to-End Live Verification:**
  - Added `AgentsDefaultConfig` (`@ConditionalOnMissingBean` for `MockCodeScanner` and `MockTestRunner`, `ADR-009`), verified override precedence via `ApplicationContextRunner` in `MigrationOrchestratorSpringWiringTest` (`2/2` tests), and verified full end-to-end orchestration against `MockCodeScanner`, `MockTestRunner`, and live Ollama in `MigrationOrchestratorLiveTest` (`1/1` test).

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

## Next Week Entry Scope: Partner B Week 4 Completion -> Week 5 Self-Healing Loop
- **Immediate Handoff (Partner B Week 4):**
  - Partner A's `PartnerAPortsConfig` (`JavaParserCodeScanner`, `DockerTestRunner`, `OpenRewriteRunner`) and `ObjectProvider<PipelineHooks>` wiring are ready to merge via Partner A's Week 4 PR (`feat/sandbox-refactor-week4`).
  - Partner B finishes `GitWorkspaceService` (`modernizer-git`) and `AiRefactorAgent` (`modernizer-refactor`), then plugs `aiRepair` into `PipelineHooks` to complete the shared Week 4 integration milestone on `benchmark-repos/legacy-employee-crud` (with Docker Desktop + Ollama running).
- **Week 5 Entry Scope (After Partner B Completes Week 4):**
  - **Partner A:** Run live containerized benchmarks + harden OpenRewrite/Docker edge cases across additional Java 8 / Spring Boot 2 benchmark repos without modifying `benchmark-repos/legacy-employee-crud`.
  - **Partner B:** Complete the closed-loop `AI Refactor <-> Docker Test Runner` self-healing loop and implement the `AstIntegrityChecker` / `ReviewerAgent` guardrail (`@Test` and assertion count regression gates).
