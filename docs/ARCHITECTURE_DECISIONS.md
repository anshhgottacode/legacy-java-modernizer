# Architecture Decisions Log

> Mandatory 5-line entries capturing key engineering trade-offs for both partners and interview defense.

## ADR-001: Maven Multi-Module DAG with `modernizer-core` at the Root
- **Date:** Week 1 (Day 4)
- **Context:** Two partners building 7 modules in parallel must avoid merge conflicts and circular dependencies.
- **Decision:** Put shared `record`s and interfaces in `modernizer-core` (zero internal dependencies), keep module-specific dependencies inside each child `pom.xml`, and exclude `benchmark-repos/` from `<modules>`.
- **Consequence:** Partner A and Partner B can build/test independently via mocks; `benchmark-repos/` stays isolated on Java 8 / Spring Boot 2.x without breaking the Java 21 reactor build.

## ADR-002: Omit `spring-boot-maven-plugin` From Root `<build><plugins>`
- **Date:** Week 1 (Day 4)
- **Context:** Inheriting `spring-boot-starter-parent` puts `spring-boot-maven-plugin` in pluginManagement; applying its `repackage` goal to library modules fails when no `main()` class exists.
- **Decision:** Keep root `pom.xml` as `<packaging>pom</packaging>` without `repackage`, and enable `spring-boot-maven-plugin` only in `modernizer-cli` when the executable CLI is built in Week 7.
- **Consequence:** `mvn clean compile` / `mvn package` succeeds cleanly across all library modules while `modernizer-cli` will produce the runnable fat JAR.

## ADR-003: Defensive Collection Copying in `modernizer-core` Record Compact Constructors
- **Date:** Week 1 (Day 5)
- **Context:** Java `record`s provide only shallow immutability, and local Ollama models deserialized via Spring AI `.entity(...)` may emit `null` for empty JSON arrays.
- **Decision:** Normalize `null` collections to `List.of()` / `Map.of()` and copy non-null collections with `List.copyOf()` / `Map.copyOf()` inside `modernizer-core` compact constructors.
- **Consequence:** Shared contracts are deeply immutable across Partner A/B module boundaries and downstream agents avoid `NullPointerException`s on empty lists.

## ADR-004: Align `spring-ai.version` to `1.0.3` for Spring Boot `3.4.1` Compatibility
- **Date:** Week 2 (Day 1)
- **Context:** Root `pom.xml` uses `spring-boot-starter-parent:3.4.1`, while `spring-ai-bom:2.0.1` pulls Spring Boot `4.1.1` / Spring Framework `7` / Jackson `3` transitives and fails context startup with `ClassNotFoundException: org.springframework.boot.EnvironmentPostProcessor`.
- **Decision:** Downgrade `<spring-ai.version>` in root `pom.xml` from `2.0.1` to `1.0.3`, keeping the entire reactor on Spring Boot `3.4.1` and Jackson `2.18.x`.
- **Consequence:** `spring-ai-starter-model-ollama` auto-configures cleanly with `qwen2.5-coder:7b` under Spring Boot `3.4.1` without forcing a premature Boot 4 upgrade across Partner A/B modules.

## ADR-005: Pin JGit `7.5.0` for Java 21 & Define `CodeScanner`/`TestRunner` Ports in `modernizer-core`
- **Date:** Week 2 (Days 2–4)
- **Context:** `org.eclipse.jgit` `8.0.x` requires Java 25, while Partner B needs to start Week 3 orchestration immediately without waiting for Partner A's `modernizer-scanner` and `modernizer-sandbox`.
- **Decision:** Pin `org.eclipse.jgit:7.5.0.202512021534-r` (Java 17+ / SLF4J 2.x), keep Week 2 prototype dependencies `<scope>test</scope>`, and add `CodeScanner` / `TestRunner` interfaces plus `MockCodeScanner` / `MockTestRunner` to `modernizer-core`.
- **Consequence:** Both partners stay on Java 21 with zero production dependency bloat in Week 2, and Week 3 agent orchestration can code directly against stable `modernizer-core` ports.

## ADR-006: Use `maven:3.9-eclipse-temurin-*` Container Images When Target Repos Lack `mvnw`
- **Date:** Week 2 (Day 3)
- **Context:** `eclipse-temurin:8-jdk` and `eclipse-temurin:21-jdk` include only the JDK (no `mvn` binary), and `benchmark-repos/legacy-employee-crud/` has no Maven Wrapper (`mvnw`).
- **Decision:** Use `maven:3.9-eclipse-temurin-8` and `maven:3.9-eclipse-temurin-21` (with `-v ~/.m2:/root/.m2` cache mounts) for containerized builds unless a target repo provides `./mvnw`.
- **Consequence:** Legacy Maven builds run deterministically in both JDK 8 and JDK 21 containers without requiring host Maven or modifying target repositories.

## ADR-007: Thread-Safe `JavaParser`, `MavenXpp3Reader`, and `docker-java` OkHttp Transport
- **Date:** Week 3 (Days 1–4)
- **Context:** `StaticJavaParser` relies on global mutable config, `ClassOrInterfaceType` nests intermediate package scopes (risking duplicate FQN hits), and Windows Docker Desktop exposes `npipe:////./pipe/docker_engine` instead of a Unix socket.
- **Decision:** Instantiate per-parse `JavaParser(JAVA_21)` via `JavaSourceSupport`, filter qualified `ClassOrInterfaceType` nodes to outermost parents only, normalize `"1.8"`/`${...}` in `PomAnalyzer`, and configure `docker-java-transport-okhttp` (`3.4.2`) with `inspectImageCmd` exact-tag checks.
- **Consequence:** `JavaParserCodeScanner` is thread-safe and free of duplicate FQN findings, while `DockerImageManager` connects cleanly to Windows named pipes and Linux sockets alike.

## ADR-008: Explicit `BeanOutputConverter` + Markdown-Fence Sanitizer & Bounded Retry in `MigrationPlannerAgent`
- **Date:** Week 3 (Day 2)
- **Context:** `ChatClient.call().entity(MigrationPlan.class)` discards the raw LLM response when local 7B models wrap JSON in prose or ```` ```json ... ``` ```` fences, forcing an expensive (~75s+) extra inference call.
- **Decision:** Pass `BeanOutputConverter<MigrationPlan>.getFormat()` explicitly, read raw `.content()`, attempt `outputConverter.convert(...)` first, fall back to regex fence/`{...}` extraction + `ObjectMapper`, and cap corrective retries at `MAX_PARSE_ATTEMPTS = 2` before sorting steps by `order`.
- **Consequence:** Noisy local model responses parse in a single LLM call without wasted latency, while genuinely malformed outputs fail fast after bounded retries.

## ADR-009: Explicit Orchestrator State Machine with `PipelineHooks` & `@ConditionalOnMissingBean` Port Defaults
- **Date:** Week 3 (Days 3–4)
- **Context:** Partner B must build and Spring-wire `MigrationOrchestratorService` before Partner A finishes `modernizer-scanner`, `modernizer-sandbox`, and OpenRewrite (`modernizer-refactor`).
- **Decision:** Encode `SCAN -> BASELINE_TEST -> PLAN -> DETERMINISTIC_REFACTOR -> TEST_LOOP -> REVIEW -> PR` in `MigrationOrchestratorService` using `PipelineHooks` callbacks for unbuilt stages and `AgentsDefaultConfig` (`@ConditionalOnMissingBean` for `MockCodeScanner`/`MockTestRunner`).
- **Consequence:** Week 3 runs end-to-end against mocks and live Ollama today, and Week 4 real implementations replace the mocks automatically via Spring DI with zero code changes to the orchestrator.

## ADR-010: Isolated `DockerTestRunner` with `~/.m2/repository` Cache, Secure DOM Parsing & Stale-Report Clearing
- **Date:** Week 4 (Days 1–2)
- **Context:** Multi-JDK verification requires isolating Java 8 and Java 21 builds without re-downloading dependencies, parsing `javac` diagnostics across Windows/container paths, and preventing stale `target/surefire-reports/TEST-*.xml` files from polluting failed compile iterations.
- **Decision:** Mount `<repo>` → `/workspace` and `~/.m2/repository` → `/root/.m2/repository` (avoiding host `settings.xml`), stream logs + enforce bounded `awaitStatusCode` timeouts with `finally` container force-removal, clear `TEST-*.xml` before runs and skip Surefire parsing when `!compiled`, and configure XXE-hardened `DocumentBuilderFactory` (`disallow-doctype-decl`).
- **Consequence:** `DockerTestRunner` safely isolates JDK 8/21 Maven builds, folds `symbol:`/`location:` lines into repo-relative `CompilerError`s, and never reports stale test counts on compile failures.

## ADR-011: Out-of-Process OpenRewrite via `maven-invoker` & `PartnerAPortsConfig` Spring DI Wiring
- **Date:** Week 4 (Days 3–4)
- **Context:** Embedding OpenRewrite recipe dependencies directly into Spring Boot `3.4.1` / Spring AI `1.0.3` risks Jackson/ASM/JDT classpath collisions, `maven-invoker:3.3.0` does not search `PATH` when `MAVEN_HOME` is unset on Windows, and library modules must remain Spring-free.
- **Decision:** Invoke `org.openrewrite.maven:rewrite-maven-plugin:run` out-of-process via `OpenRewriteRunner` (resolving `mvnw`/`MAVEN_HOME`/`M2_HOME`/`PATH` and mapping recipe prefixes to `rewrite-migrate-java`/`rewrite-spring` coordinates), and wire `JavaParserCodeScanner`, `DockerTestRunner`, and `OpenRewriteRunner` in `PartnerAPortsConfig` + `ObjectProvider<PipelineHooks>` in `modernizer-agents`.
- **Consequence:** OpenRewrite upgrades `pom.xml` and `javax.*` imports without classpath conflicts, and Partner A's production beans replace `AgentsDefaultConfig`'s mocks automatically via Spring DI.

## ADR-012: Isolated JGit Workspace Snapshots, String-Aware `CodePatch` Extraction & Unified `PipelineHooks`
- **Date:** Week 4 (Partner B, Days 1–5)
- **Context:** Benchmark subdirectories (e.g., `benchmark-repos/legacy-employee-crud/`) have no standalone `.git`, local 7B models embed ```` ```java ... ``` ```` fences inside JSON `updatedFullFileContent` strings (breaking naive non-greedy fence regexes), and `AgentsDefaultConfig` + `PartnerAPortsConfig` + `ModernizerPipelineConfig` must compose cleanly without duplicate `PipelineHooks` beans.
- **Decision:** Snapshot non-Git local directories with a baseline `main` commit before branching `ai-modernize/java21-sb3` in `GitWorkspaceService`; use a JSON-string-aware balanced-brace scanner + outer Java-fence stripper in `AiRefactorAgent`; register Partner B beans in `ModernizerPipelineConfig` and inject `ObjectProvider<AiRepairPipelineStep>` / `ObjectProvider<GitWorkspaceService>` alongside `ObjectProvider<OpenRewriteRunner>` in `AgentsDefaultConfig.defaultPipelineHooks(...)`.
- **Consequence:** Both Git repos and monorepo benchmarks share one diff/commit lifecycle without mutating `benchmark-repos/`, noisy 7B `CodePatch` payloads parse in one call, and Partner A + Partner B Spring configurations compose cleanly in any import order.

## ADR-013: Vendored Legacy Benchmarks, `andExpect` Assertion Counting, Non-Mutating `mvnw` Fallback & OpenRewrite `runNoFork` Retry
- **Date:** Week 5 (Partner A, Days 1–5)
- **Context:** Real legacy repos exposed three gaps missed by Benchmark #1: (1) MockMvc tests assert via `.andExpect(...)` so `TestBaselineAnalyzer` reported `0` assertions for controller tests; (2) Windows-checked-out `mvnw` scripts have CRLF endings causing `sh: 1: ./mvnw: not found` in Linux containers, while PetClinic's `spring-javaformat-maven-plugin:0.0.31` fails JDK 8 (`UnsupportedClassVersionError` 55 vs 52) and blocks post-OpenRewrite JDK 21 builds on 34 files; (3) `rewrite:run` forks `process-test-classes` on host JDK 21, failing pre-recipe on repos using JDK-8-only APIs (`sun.misc.BASE64*`, un-declared `javax.xml.bind.*`).
- **Decision:** Vendor pinned Spring PetClinic `2.7.3` (`276880e`, no nested `.git`) alongside `legacy-security-portal` and `legacy-jdk8-apis` in `benchmark-repos/`; count `andExpect` alongside `assert*` in `TestBaselineAnalyzer`; fall back to container `mvn` when `mvnw` contains `\r` and pass `-Dspring-javaformat.skip=true` in `DockerTestRunner` without mutating target repos; keep `rewrite:run` primary in `OpenRewriteRunner` and retry `rewrite:runNoFork` only when `exitCode != 0 && log.contains("COMPILATION ERROR") && !log.contains("Running recipe(s)...")`.
- **Consequence:** All 4 benchmarks are offline-reproducible with accurate MockMvc assertion baselines (`10`/`12`/`10`/`114`), clean non-mutating Docker execution, and working OpenRewrite execution even for JDK-8-only APIs without sacrificing type-attributed `:run` on normal repos.

## ADR-014: Phase-First Regression Rollback, Stack-Trace Failure Routing & Baseline Diff Context
- **Date:** Week 5 (Partner B, Days 1–5)
- **Context:** Live `OpenRewriteRunner` + `DockerTestRunner` + Ollama execution exposed five real failure modes: (1) `OkDockerHttpClient.readTimeout(120s)` aborted 10-min builds; (2) naive total-error counts misclassify fixing compilation (`compiled: false→true`, `failedTests: 0→3`) as a regression; (3) repos lacking `.gitignore` polluted commits with `target/`; (4) `UpgradeSpringBoot_3_4` dropped `User.builder().password(...)`, crashing tests where stack traces named `SecurityConfig.class` rather than the test class; and (5) `qwen2.5-coder:7b` hallucinated non-existent OpenRewrite recipe IDs.
- **Decision:** Raise `DockerImageManager.READ_TIMEOUT_MILLIS` to `660_000` ms; track `RepairIterationMetric` with phase-first `isRegression(...)` and `ResetType.HARD` + `git clean -fd` rollback to the pre-streak checkpoint after 2 consecutive regressions; ignore `target/` via `.git/info/exclude`; route `TestFailure` stack traces to implicated `src/main/java` files with per-file `diffFromBaseline(repo, path)` context (2500-char cap); and restrict planner recipes plus fall back to `runDefaultRecipes` on `Recipe(s) not found:`.
- **Consequence:** Self-healing loops recover original credentials/annotations without inventing passwords, keep diffs free of build artifacts, and fail closed to `NEEDS_HUMAN_REVIEW` cleanly on both regressions and model plateaus without corrupting the last stable commit.

## ADR-015: `AstIntegrityChecker` Contract, Pre-Existing `@Disabled` Snapshot & `CompilerError` Deduplication
- **Date:** Week 6 (Partner A)
- **Context:** `ReviewerAgent` needs a deterministic anti-cheat gate without coupling `modernizer-scanner` to Spring or breaking `modernizer-core`'s `MigrationManifest` record; meanwhile `spring-petclinic` has a pre-existing `@Disabled` class (`CrashControllerTests`), and Maven echoed duplicate `CompilerError` lines in Week 5 live runs.
- **Decision:** Build `AstIntegrityChecker` in `modernizer-scanner` reusing package-private `TestBaselineAnalyzer.isTestMethod`/`isAssertionCall`, reporting immutable `IntegrityReport`/`IntegrityViolation` (including `PARSE_ERROR` for broken test syntax, and avoiding double-flagging missing/unparseable files as assertion drops), exposing `countDisabledPerFile(Path)` plus a 3-arg `check(..., baselineDisabledPerFile)` overload while keeping the 2-arg `check(Path, MigrationManifest)` fail-safe, and switch `CompilerErrorLogParser` to `LinkedHashSet`.
- **Consequence:** Partner B's `ReviewerAgent` gets a clean `RiskLevel.HIGH` gate with zero `modernizer-core` churn, legitimate JUnit 4→5 `@Ignore`→`@Disabled` and PetClinic migrations avoid false positives when a disabled snapshot is passed, and self-healing error counts stay accurate.

## ADR-016: Hybrid 3-Layer `ReviewerAgent`, `AstIntegrityChecker` Integration & Baseline-Fact CSRF Reconciliation
- **Date:** Week 6 (Partner B, Days 1–5)
- **Context:** Local 7B models both "cheat" tests and produce two live review failure modes: (1) echoing parenthetical `(e.g., ...)` checklist text from system prompts, and (2) falsely blocking clean Security 6 upgrades with `"CSRF protection was disabled on '+'"` when the baseline already called `.csrf().disable()` on `-` or unchanged ` ` unified-diff context lines.
- **Decision:** Keep a lightweight `TestIntegrityChecker` / `TestIntegrityReport` seam inside `modernizer-agents` and wire Partner A's merged `com.modernizer.scanner.AstIntegrityChecker` directly via `@ConditionalOnMissingBean(TestIntegrityChecker.class)` in `ModernizerPipelineConfig` (keeping `ReviewerAgent` fail-closed on a `null` report). Short-circuit Layer 1 deterministic checks before Layer 2 out-of-plan warnings and Layer 3 `SemanticDiffReviewer` (`2,500`/`8,000`-char budgets, `diff.stripTrailing()` to preserve leading context spaces, no copy-pasteable prompt examples). Reconcile CSRF-disablement blocks against `-` and ` ` baseline lines, downgrading only pre-existing disables to `MEDIUM` warnings while keeping newly disabled CSRF `HIGH`.
- **Consequence:** Structural anti-cheat invariants run deterministically via Partner A's real `AstIntegrityChecker` with zero `modernizer-core` churn, `ReviewerAgent` remains fail-closed if no report is returned, and live `qwen2.5-coder:7b` review blocks real `permitAll()` / `ADMIN→USER` regressions (`4/4` `ReviewerAgentLiveTest`) while approving clean Security 6 migrations (`AiRepairOrchestratorLiveTest` `1/1`).

## ADR-017: Non-Web Picocli CLI, Deferred PR Creation, `@ComponentScan` Mock Exclusion & Secret-Safe JGit Push
- **Date:** Week 7 (Partner B, Days 1–5)
- **Context:** Packaging the full pipeline into `modernizer-cli` surfaced three constraints: (1) `spring-boot-starter-parent:3.4.1` already defines a `repackage` execution, and `PipelineHooks.PrStep` lacks `baselineResult`/`repairAttempts`/`rolledBack` needed for the PR metrics table; (2) `@SpringBootApplication(scanBasePackages = "com.modernizer")` scans `AgentsDefaultConfig` alphabetically *before* `PartnerAPortsConfig`, causing `@ConditionalOnMissingBean` mocks to shadow real `JavaParserCodeScanner`/`DockerTestRunner` beans; and (3) JGit's `git.push().call()` returns ref-level rejection statuses (`REJECTED_NONFASTFORWARD`) instead of throwing, and secrets must never enter remote URLs or exception messages.
- **Decision:** Keep `spring-boot-maven-plugin` solely in `modernizer-cli` (no duplicate `<executions>`) using plain `picocli:4.7.6` + `CommandLineRunner`/`ExitCodeGenerator`; exclude `AgentsDefaultConfig` via `@ComponentScan` filter in `ModernizerCliApplication` and log active port classes at startup; construct per-run `MigrationOrchestratorService(..., maxRetries)` and `ReviewerAgent` (with `AstIntegrityChecker.countDisabledPerFile`) inside `UpgradeExecutionService`; fail fast on missing `GITHUB_TOKEN`/remote and defer `pushBranch` (`x-access-token`, checking every `RemoteRefUpdate.Status`) + `GitHubPrService` (`RestClient`, `spring-web` without Tomcat) until after `COMPLETED`.
- **Consequence:** One runnable fat JAR executes the real Partner A + B stack with deterministic exit codes (`0`/`1`/`2`), preserves pre-existing `@Disabled` tests without `modernizer-core` changes, keeps offline tests fast (`MockRestServiceServer` + bare-repo JGit), and prevents mock-shadowing or unreviewed PR pushes.

## ADR-018: Zero-Dependency `LlmUsageTracker`, Standalone Thymeleaf (OGNL) & `finally` HTML Report Flushing
- **Date:** Week 7 (Partner A, Days 1–5)
- **Context:** `modernizer-refactor` depends only on `modernizer-core` (not `modernizer-agents`), all 3 LLM agents called `.call().content()` (discarding Spring AI `ChatResponse` `Usage` metadata), `modernizer-cli` is non-web (`spring.main.web-application-type=none`), and standalone Thymeleaf uses OGNL rather than SpringEL (rejecting `?.` and expecting JavaBean getters unless Java `record` accessors are called explicitly).
- **Decision:** Add thread-safe, zero-dependency `LlmUsageTracker` in `modernizer-core`; switch `AiRefactorAgent`, `MigrationPlannerAgent`, and `SemanticDiffReviewer` to `.call().chatResponse()` (keeping old constructors and using `@Autowired ObjectProvider<LlmUsageTracker>` on `@Service` classes); render an offline self-contained `templates/migration-report.html` using plain `org.thymeleaf:thymeleaf` (`3.1.3.RELEASE`), explicit record method calls, and strict `th:text` escaping; reset usage pre-run and write `migration-report.html` in `UpgradeExecutionService`'s `finally` block (logging I/O errors as warnings).
- **Consequence:** Exact retry-inclusive Ollama token/latency telemetry (`$0.00` cost) flows across all 3 agents without breaking the module DAG or existing tests, `migration-report.html` renders safely offline (even on `NEEDS_HUMAN_REVIEW` escalations and with the real PR URL on `--open-pr`), and the repackaged CLI JAR bundles both Thymeleaf and the template cleanly.

## ADR-019: CLI Ablation `--mode` Flag, Real `llm-only` Pass & `JAVA_HOME` Fallback for `mvnw.cmd`
- **Date:** Week 8 (Days 1–3)
- **Context:** Controlled 4×3 benchmarking surfaced three issues: (1) `modernizer-cli` had no toggle to isolate OpenRewrite-only vs Ollama-only vs Hybrid execution; (2) naively skipping OpenRewrite in `llm-only` mode left `pom.xml` at Java `1.8` / Boot `2.7.18` (producing a vacuous JDK 21 cross-compile pass); and (3) `spring-petclinic`'s `mvnw.cmd` failed with `Error: JAVA_HOME not found in your environment` on Windows when `JAVA_HOME` was unset.
- **Decision:** Add `--mode hybrid|openrewrite-only|llm-only` (default `hybrid`) to `UpgradeCommand` / `UpgradeExecutionService`, run a real LLM initial migration pass (`pom.xml` first, then each file flagged in `MigrationManifest`) in `llm-only` mode, and fall back to `System.getProperty("java.home")` inside `OpenRewriteRunner.buildInvocationRequest(...)` whenever `JAVA_HOME` is unset.
- **Consequence:** All 4 benchmarks run reproducibly across 3 modes with verified `pom.xml` upgrades (proving Hybrid uses `23–25%` fewer tokens and up to `2.6×` faster inference than LLM-only, while completing `spring-petclinic` `41/41` in 2 Ollama calls vs LLM-only's `26+` min timeout on the `376`-line `pom.xml`), and repos using `mvnw.cmd` work out of the box without manual `JAVA_HOME` setup.

## ADR-020: Narrow Invalid-Patch Escalation & `appliedAny` Commit Guard in `AiRepairPipelineStep`
- **Date:** Week 8 (Partner B, Final Closeout)
- **Context:** In Week 8 ablation benchmarking (`legacy-security-portal`, Mode 3 attempt 1), `qwen2.5-coder:7b` returned blank `updatedFullFileContent` twice in a row on `MethodSecurityConfig.java`. `AiRefactorAgent` threw `IllegalStateException`, aborting the CLI run before `UpgradeExecutionService` could emit `NEEDS_HUMAN_REVIEW` or write `migration-report.html`.
- **Decision:** Catch strictly `IllegalStateException | IllegalArgumentException` around `aiRefactorAgent.repairFile(...)` inside `AiRepairPipelineStep` (logging a warning and skipping the bad file rather than catching broad `RuntimeException`), and guard `gitWorkspaceService.commitPhase(...)` behind `appliedAny`.
- **Consequence:** Repeated blank/malformed model patches no longer crash runs or drop HTML reports — the orchestrator continues remaining files or escalates cleanly to `NEEDS_HUMAN_REVIEW` with an unchanged baseline SHA — while true infrastructure failures (e.g., unreachable Ollama `RestClientException`) still fail loudly.

## ADR-021: Independent static frontend and isolated CLI job runner
- **Context:** A long-running non-web CLI needs a responsive showcase and optional real execution without idle VM compute costs.
- **Decision:** Host the static archive independently, wrap the unchanged CLI lifecycle in a separate Spring Boot API with one bounded job at a time, use authenticated REST polling, and restrict live execution to bundled repositories.
- **Consequence:** Job logs and reports cannot be publicly retrieved without the demo key, archive mode works offline from the runner, and hosting can be deallocated. A dedicated VM is still required for trusted Maven and Docker execution.
- **Validation:** Frontend production build, browser checks, direct API compilation and all four isolated JUnit tests passed; Maven reactor and live Docker/Ollama acceptance remain pending. Optional cloud provider configuration is not yet runtime-verified.

## ADR-022: Owner-controlled, quota-bound delegated demonstration access
- **Context:** A reusable demo bearer key allowed repeated runs while the owner-funded compute backend was online. A co-author needs independent demonstrations without Azure account access.
- **Decision:** Keep the static archive and existing CLI runner. Use independent 256-bit owner/co-admin credentials; an owner-only window (1–480 minutes, 1–20 accepted runs); time-bound co-admin quota reserved from the global allowance; and 15-minute-or-shorter one-use grants scoped to the exact benchmark, strategy and retry count. Validate, enqueue and consume grants under one lock. Conflicts and other enqueue failures do not consume a grant. Use separate job-scoped two-hour read credentials. Keep only token digests and bounded in-memory state; log authorization events and job outcomes with IDs, not secrets.
- **Consequence:** Restart fails closed and invalidates outstanding grants and job access. Owner disable or delegation revocation invalidates unused affected grants, not an already accepted job. Existing timeouts, repository allowlist and one-job concurrency remain. The private PowerShell admin client requires no database or paid service; administrator credentials never belong in the public frontend. This policy controls authorization, not Azure billing or VM power. Arbitrary repositories remain out of scope until stronger isolation is implemented in Phase 3.
- **Verification:** Local acceptance passed: 10/10 Maven tests, frontend build, authorization lifecycle, CORS preflight and live PetClinic migration verified. Cloud deployment pending.


## ADR-023: Pinned public repository acquisition and offline external execution

- **Context:** Interviewers need to demonstrate compatible repositories beyond the four trusted benchmarks without granting access to the host, administrator secrets, other job data or paid cloud/model services.
- **Decision:** Extend existing grants to exact canonical GitHub URL and full commit SHA. Acquire only anonymous public source from fixed HTTPS hosts, verify Git blobs, impose conservative compatibility and size limits, reject unsafe archive paths and metadata. Execute external jobs only in an explicitly enabled, inspected, immutable local Docker image with offline Maven, no network or host mounts, non-root UID, capability drop, read-only root and bounded resources. Preserve the original benchmark runner. Permit only OpenRewrite-only, zero AI retries, with deterministic JAXB remediation. Return a sanitized report, validated source ZIP and SHA-256 change manifest behind job-scoped read credentials; never push external changes.
- **Consequences:** No need for Azure or paid APIs; no access to host Ollama from the external worker. A finite trusted seed limits compatible dependencies; unsupported projects fail offline. A separately verified restricted inference broker is required for hybrid and LLM-only external jobs. Docker isolation is defense in depth, not proof of production-grade containment; malicious builds may falsify their own output. Base-image/dependency reproducibility, broader compatibility and target-environment hardening remain future work.
- **Validation:** Local Windows 30 ordinary web tests passed (5 opt-in skipped); Docker 2/2, acquisition 1/1, worker 1/1 and external API 1/1 live checks passed separately; frontend build succeeded. External PetClinic exact revision completed with 41/41 tests, Java 21 and Boot 3.4.13; browser source ZIP and 19 changed-file hashes verified. Accepted image was incrementally built; fresh consolidated build and cloud deployment not verified. No Azure resources created.
