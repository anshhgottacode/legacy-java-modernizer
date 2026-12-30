# Project Progress & Week-by-Week Handoff Ledger

> **Rule:** Update this file at every milestone and before closing a weekly conversation. Every new week's conversation MUST read this file first so completed work is never repeated and scope stays locked to the active week.

## Current State
- **Last Completed Week:** Week 8 — *Benchmarking, Documentation & Interview Defense* (**Partner A merged on `main` #13 `c2238f4`; Partner B merged on `main` #14 `705a1ef`**)
- **Project Status:** **All 8 weeks complete** — both partners signed off (cross-PR review, ablation benchmarks, live GitHub PR, HTML report, docs, ADRs `ADR-001`–`ADR-020`, and dual-partner interview defense packet complete)
- **Team Split:** Partner A (`scanner`, `sandbox`, OpenRewrite, `benchmark-repos`) | Partner B (`agents`, AI repair, `git`, `cli`)

---

## Deployment Phase 4 — Azure on-demand hosting (remote API and archive acceptance passed; final source PR pending)

- Partner A independent extension; `feat/azure-deployment` based on merged `7c4fe16`.
- Owner verified active Azure for Students, ₹9,291 unused through 2027-12-30, spending limit On. Quota/SKU discovery confirmed East US D4as_v4 candidate; owner authorized this SKU, a 64 GiB Standard SSD and initial 10-hour runtime target. East US NSG creation was denied by the system region policy; resource group inventory was empty. Policy permits Central India; D4s_v4 (4 vCPU/16 GiB) has available SKU/quota. Revised first-month retail estimate $10.95 plus variable costs; owner confirmed revised provisioning with CREATE. Central India provisioning reached automatic shutdown schedule creation, which was denied by regional policy. Recovery explicitly selected Central India, and owner CLI confirmed the seven expected resources (NSG, VNet, public IP, NIC, VM, OS disk, shutdown schedule) succeeded. VM deallocated; schedule enabled at 15:30 UTC. Provisioning script now explicitly selects Central India for the schedule.
- Owner provisioning, NSG SSH /32, immutable worker verification, private service configuration, TLS proxy, budget and lifecycle helpers prepared. Existing Phase 2 and Phase 3 boundaries preserved; external hybrid/LLM-only remain future scope.
- Public Pages responded HTTP 200; frontend production build passed; four Python helper tests passed and shell syntax checks passed. Maven Central DNS inaccessible in assistant workspace; Docker/Ollama/Azure runtime unavailable. Owner CLI confirmed creation of the monthly budget (amount 1200, currency to be checked in portal). VM start action returned an error only on the final status query; corrected lifecycle helper to use a simple powerState selection. VM running confirmed; private SSH host fingerprint matched. Owner recovered Maven check from an inaccessible operator working directory (prepare-host now changes to /opt/modernizer before service-user commands). On Azure Java 21/Maven 3.9.11 verified; reactor build passed; 30 ordinary tests passed (5 separately opt-in); fresh no-cache worker build completed, live isolation 2/2, acquisition 1/1, worker 1/1, external API 1/1 all passed. External PetClinic OpenRewrite-only 41/41 tests, deterministic JAXB remediation succeeded. Accepted immutable image sha256:cdcae33e9cd986a547371d86dc1e5ba2a7647393613633398a6681fb03323d88; disk 46 GiB available after build. The final remote API acceptance below supersedes the initial pending status.
- Azure infrastructure created and deallocation confirmed; private service started, Caddy config validated, loopback health reports externalReady=true and ready=false (admission closed by design). Owner reported private authorization acceptance passed (owner-only window, delegation, revocation, CORS, external hybrid denial, admission closed). Replacement of previously disclosed credentials is a publication prerequisite; do not include keys in evidence. Caddy started and remote HTTPS authorization/CORS/status polling passed; bundled Hybrid failed at deterministic refactoring when the host Maven cache could not create a dependency directory. Root-running bundled Docker tests sharing the service cache are the likely cause. Linux UID/GID mapping and writable container home/cache fix prepared, with targeted cache recovery and regression tests; Azure cache repair found 4,356 root-owned entries; new DockerTestRunnerTest 5/5 passed (including live JDK8 benchmark and ownership check). Core tests 9/9 passed. Sandbox suite exposed one pre-existing Windows-path compiler diagnostic normalization failure on Linux; parser corrected to preserve Windows drive-root paths, Azure rerun passed core 9/9, sandbox 14/14 (all five DockerTestRunner tests), reactor rebuild, 30/30 web regression tests (5 opt-in previously verified). Cache root ownership check clean; service restarted closed, externalReady=true. Additional backslash-path test prepared and equivalent standalone Java 21 checks passed; Final owner-run HTTPS acceptance passed on 30 December 2026: bundled Hybrid PetClinic and external OpenRewrite-only PetClinic both COMPLETED with 41/41 test evidence required by verifier; live log/status transitions, owner/co-admin authorization, revocation, quota, single-use grants, cross-job credential rejection, report downloads, external source ZIP CRC and Java 21/Boot 3.4.x plus 19 original/output file hashes verified. Admission closed at end. External worker remains unchanged; Ollama Qwen2.5-Coder 7B (4.7 GB) responded locally: 10.46 s cold total, 7.09 s load, 12.27 prompt tokens/s, 5.00 output tokens/s for a short 3-token response; not a workload benchmark. Listener output verified Ollama 11434, Spring Boot 8080 and Caddy admin 2019 loopback only, 80/443 public listener and SSH NSG restricted to owner. Pages workflow #5 succeeded; assistant browser independently observed archive metrics/report link, prefilled Azure endpoint, live health returning the expected closed-window message with run disabled. Owner reported final VM deallocation. Independent browser verification after deallocation displayed all 12 archived runs across four repositories and three migration strategies, including historical failures. Browser live-job/download clicks not separately repeated; remote HTTPS API verification passed. Actual remaining credit, budget currency and alert delivery not independently checked. Monthly budget is an alert, not a fee; idle disk/IP retention alone may exceed initial credit over a year, and owner deferred cost optimization. Accepted worker remains the Azure-tested image; a fresh image made from final sources must be reverified. The added backslash-path JUnit case was not rerun on Azure; equivalent standalone Java checks passed. See `docs/AZURE_DEPLOYMENT.md` for execution and verification. Final source package prepared; owner commit/push/PR pending.

---

## Deployment Phase 3 — External repository support (local acceptance passed; PR #18 merged 7c4fe16)

- Baseline: Phase 2 PR #17, commit `1e100ef`; branch `feat/external-repository-isolation`, led by Partner A. Original eight-week scope remains complete.
- Exact public GitHub URL + immutable commit grants, conservative eligibility, anonymous fixed-host acquisition, Git blob verification, bounded downloads, path/link/submodule/LFS rejection and temporary workspace cleanup integrated.
- Separate network-disabled, non-root, resource-bounded Docker worker with offline Maven seed and immutable image ID; no host binds, socket or secrets. Existing benchmark modes, archives, Ollama and authorization policies preserved.
- OpenRewrite-only external execution, zero AI retries; deterministic JAXB dependency remediation and offline dependency indexing resolved PetClinic migration failures. Hybrid/LLM-only external execution remains gated pending a verified model boundary. Missing cached dependencies fail; not arbitrary repository compatibility.
- Job-scoped downloads: sanitized report, validated source ZIP and file-level SHA-256 changes manifest. No upstream write. Cleanup and access isolation checked.
- Windows default web suite: 30 passed, 5 opt-in skipped, 0 failed. Live Docker isolation 2/2, acquisition 1/1, worker 1/1, external HTTP API integration 1/1 (80.02 s). Frontend production build passed.
- Browser end-to-end acceptance: external PetClinic commit `276880edef4c3d1029865d19d6d28e982b9d4d01`, COMPLETED, 41/41 tests before and after, Java 8 → 21, Boot 2.7.3 → 3.4.13, zero compile errors, zero AI calls. Downloaded ZIP passed CRC (108 entries); 19 modified file hashes matched downloaded bytes and the original bundled baseline after line-ending normalization.
- Local acceptance used the incrementally built worker image; fresh consolidated build, broader repository matrix, hostile-code and cloud runtime certification remain unverified. External execution is off by default; no Azure resources provisioned, no paid service required. Consolidated Phase 3 PR #18 merged at `7c4fe16`.

---

## Deployment Phase 2 — Owner/co-admin authorization (implementation checkpoint; local acceptance passed)

- Local Maven tests: 10/10 passed.
- Frontend production build: successful.
- Owner and co-admin authorization verified.
- Single-use keys, quotas, delegation revocation
  and execution disable verified.
- Live PetClinic hybrid migration: COMPLETED.
- Benchmark tests preserved: 41/41.
- Ollama retained with zero paid LLM API usage.
- CORS runtime preflight: HTTP 200.
- Reviewer approved with MEDIUM risk and 16 scope warnings.
- Azure provisioning remains pending.

---

## Week 8 Status (`Complete` — Partner A merged #13 `c2238f4`; Partner B merged #14 `705a1ef`)

### Completed & Verified (Partner B — `feat/partner-b-week8`)
- **Cross-Review of Partner A's PR #13 (`c2238f4`):** Verified `UpgradeCommand` (`--mode` + backward-compatible 3-arg `UpgradeRequest`), `UpgradeExecutionService` (`openrewrite-only` isolation + `llm-only` `pom.xml`-first initial pass), and `OpenRewriteRunner`'s `JAVA_HOME` fallback; noted `defaultOpenRewritePlan()` listing only `["pom.xml"]` explains benign Layer 2 scope warnings on `spring-petclinic`.
- **Blank-`CodePatch` Hardening (`ADR-020`):**
  - Updated `AiRepairPipelineStep` to catch `IllegalStateException | IllegalArgumentException` from `aiRefactorAgent.repairFile(...)`, log `WARN`, and guard `gitWorkspaceService.commitPhase(...)` behind `appliedAny` so invalid model patches escalate cleanly to `NEEDS_HUMAN_REVIEW` (with `migration-report.html` intact) without masking infrastructure failures.
  - Added regression test `AiRepairPipelineStepTest#skipsRepeatedBlankCodePatchAndEscalatesCleanlyWithoutCrashing` (`AiRepairPipelineStepTest`: `6/6` pass).
- **Documentation & ADR Alignment:** Updated `README.md` and `docs/DEMO_SCRIPT.md` ADR references through `ADR-020`, updated the blank-`CodePatch` limitation note (leaving historical `docs/BENCHMARK_RESULTS.md` evidence untouched), and documented `ADR-020` in `docs/ARCHITECTURE_DECISIONS.md`.
- **Role-Swap & Section 8 Closeout:** Completed full dual-partner defense packet (Partner B defending `JavaParser`/`AstIntegrityChecker`/`DockerTestRunner`/`SurefireReportParser`/`OpenRewriteRunner`, Partner A defending `Spring AI`/`Ollama`/`ReviewerAgent`/`JGit`/`Picocli CLI`, plus all 6 Section 8 Placement-Ready answers).
- **Verified Build (`feat/partner-b-week8`):** `mvn -pl modernizer-agents,modernizer-cli -am test -B "-Dtest=!*LiveTest,!*PrototypeTest" "-Dsurefire.failIfNoSpecifiedTests=false"`: **`BUILD SUCCESS` (`04:49 min`, `143` run, `0` failures, `0` errors, `2` flag-gated skips)**: `core`: `9/9`, `scanner`: `22/22`, `sandbox`: `13/13` (**live Docker passed**), `refactor`: `11` (`1` skipped), `git`: `16/16`, `agents`: `47` (`1` skipped), `cli`: `25/25`.

### Completed & Verified (Partner A — Merged PR #13 `c2238f4`)
- **Day 1 — Hygiene, CLI Ablation Flag & Mode 1 (*OpenRewrite Only*) (`ADR-019`):**
  - Created `feat/benchmark-week8`, untracked `benchmark-repos/legacy-employee-crud/target/` via `git rm -r --cached`, and synced Week 7 merged status (`#11 62c29fe` & `#12 7c7c2b8`) in `docs/PROGRESS.md`.
  - Added `--mode hybrid|openrewrite-only|llm-only` (default `hybrid`) to `UpgradeCommand` / `UpgradeExecutionService` with unit tests in `ModernizerCommandTest` and `UpgradeExecutionServiceTest`.
  - Fixed Windows `mvnw.cmd` failure (`Error: JAVA_HOME not found in your environment.`) by falling back to `System.getProperty("java.home")` inside `OpenRewriteRunner.buildInvocationRequest(...)` (`OpenRewriteRunnerTest` updated).
  - Ran Mode 1 live across all 4 benchmarks: `spring-petclinic` **`COMPLETED (41/41, MEDIUM, 0 tokens)`**; `legacy-employee-crud` (`0/5` runtime crash), `legacy-security-portal` (`0/7` runtime crash), `legacy-jdk8-apis` (`COMPILE_FAIL`, `48` errors).
- **Day 2 — Mode 2 (*Ollama Only*) & Mode 3 (*Hybrid*) Live Runs:**
  - Caught & fixed vacuous Mode 2 false pass (skipping OpenRewrite left `pom.xml` at `1.8 / 2.7.18`): added real LLM-only initial refactor pass (`pom.xml` first, then each flagged file) in `UpgradeExecutionService`.
  - Completed full **4-repo × 3-mode ablation matrix** in `docs/BENCHMARK_RESULTS.md`:
    - `legacy-employee-crud`: Hybrid cut tokens **`25%`** (`9,738` vs `12,989`), completion tokens **`60%`**, calls **`50%`**, and LLM inference **`2.6×` faster** (`63.94 s` vs `165.77 s`).
    - `legacy-jdk8-apis`: Hybrid cut tokens **`23%`** (`13,305` vs `17,213`), calls **`27%`**, and LLM inference **`1.4×` faster** (`124.85 s` vs `178.48 s`), dropping compile errors `48 → 36`.
    - `spring-petclinic`: Mode 2 timed out `26+ min` on file 1/15 (`376`-line `pom.xml`, default `4096`-token context); Mode 3 **`COMPLETED (41/41)` in `13:05` using just `2` Ollama calls / `4,292` tokens / `70.13 s` / `$0.00`**.
    - Recorded honest local-7B limits: blank `CodePatch` abort on `legacy-security-portal` Mode 3 attempt 1, missing `jakarta.xml.bind` dependency repair, hallucinated recipe IDs caught by fallback, and Layer 2 scope warnings on OpenRewrite edits.
- **Day 3 — Live GitHub Demo PR & Archived HTML Report:**
  - Ran `modernizer-cli` against `https://github.com/anshhgottacode/petclinic-modernizer-demo.git` (`COMPLETED`, `41/41 → 41/41`, `230.39 s → 132.58 s` = **`42%` faster** Maven build on JDK 21, `approved=true, risk=MEDIUM`, `2` calls / `4,292` tokens / `69.78 s` / `$0.00`).
  - Verified JGit `RemoteRefUpdate.Status` cleanly caught GitHub's PAT `workflow`-scope rejection (OpenRewrite updated `.github/workflows/maven-build.yml` JDK `11 → 21`). Pushed finished commit `5c116b3` to open live PR: **https://github.com/anshhgottacode/petclinic-modernizer-demo/pull/1**.
  - Archived report at `docs/reports/spring-petclinic-hybrid-report.html` (`13,873` bytes, secret-scanned clean).
- **Day 4 — Repository Documentation & Demo Script:**
  - Authored root `README.md` (Mermaid architecture flowchart, module table, verified 4×3 ablation matrix, PowerShell quickstart, honest known limitations, team split) and `docs/DEMO_SCRIPT.md` (120-second beat-by-beat screen-recording script).
- **Day 5 — Clean Reactor Build & Closeout:**
  - `mvn clean package -B "-Dtest=!*LiveTest,!*PrototypeTest" "-Dsurefire.failIfNoSpecifiedTests=false"`: **`BUILD SUCCESS` (`03:26 min`, `142` run, `0` failures, `0` errors, `2` flag-gated skips)**: `core`: `9/9`, `scanner`: `22/22`, `sandbox`: `13/13` (**live Docker passed**), `refactor`: `11` (`1` skipped), `git`: `16/16`, `agents`: `46` (`1` skipped), `cli`: `25/25`.
  - Documented `ADR-019` in `docs/ARCHITECTURE_DECISIONS.md`.

---

## Week 7 Status (`Complete` — Both Partners Merged on `main`: #11 `62c29fe` & #12 `7c7c2b8`)

### Completed & Verified (Partner A)
- **Day 1 — `modernizer-core` `LlmUsageTracker` & Agent Telemetry (`ADR-018`):**
  - Added zero-dependency, thread-safe `com.modernizer.core.metrics.LlmUsageTracker` (`record`, `snapshot`, `reset`, immutable `LlmCallMetric` and `LlmUsageSnapshot` records) clamping negative values and defaulting `totalTokens` to `prompt + completion`.
  - Updated `AiRefactorAgent`, `MigrationPlannerAgent`, and `SemanticDiffReviewer` to call `.call().chatResponse()` instead of `.call().content()`, timing every inference call (including parse retries) with `System.nanoTime()` and extracting nullable Spring AI `1.0.3` `Usage` / `model` safely.
  - Added `@Autowired` `ObjectProvider<LlmUsageTracker>` constructors to `@Service` classes (`AiRefactorAgent`, `MigrationPlannerAgent`) so component scanning cannot bypass the shared tracker bean while preserving all existing constructors.
  - Registered `@Bean @ConditionalOnMissingBean(LlmUsageTracker.class)` in `ModernizerPipelineConfig` and injected it into `aiRefactorAgent(...)` and `semanticDiffReviewer(...)`.
  - Added `LlmUsageTrackerTest` (`2/2`) + usage-recording tests in `AiRefactorAgentTest`, `MigrationPlannerAgentTest`, and `SemanticDiffReviewerTest` (`131/131` run passing across the reactor).
- **Day 2 — `modernizer-cli` `MigrationMetrics` & `MetricsCollector`:**
  - Built `com.modernizer.cli.report.MigrationMetrics` (immutable view model with defensive copies, `PhaseMetrics`, `PlanStepSummary`, `AgentUsageSummary`, `riskBadgeLabel()` returning `"NOT_RUN"` when review is absent, and `LOCAL_MODEL_COST = "$0.00"`).
  - Built `MetricsCollector` (with injectable `Clock`) mapping `MigrationRunReport` + `LlmUsageSnapshot` using `manifest.currentJavaVersion()`/`currentSpringBootVersion()`, `Math.max(0, totalTests - failedTests)` (matching `GitHubPrService`), OpenRewrite vs AI partitioning, and `LinkedHashMap` per-agent rollups (`MetricsCollectorTest`: `3/3`).
- **Day 3 — Standalone Thymeleaf `HtmlReportGenerator` & `migration-report.html` (`ADR-018`):**
  - Added BOM-managed `org.thymeleaf:thymeleaf` (`3.1.3.RELEASE`, standalone `TemplateEngine` + `ClassLoaderTemplateResolver`, zero web server) to `modernizer-cli/pom.xml`.
  - Created offline self-contained `templates/migration-report.html` (embedded CSS, 4 KPI cards, Before vs After table, `LOW`/`MEDIUM`/`HIGH`/`NOT_RUN` badges, OpenRewrite vs AI steps, repair-loop telemetry, Ollama per-agent token/latency breakdown, `$0.00` cost) using OGNL-compatible Java `record` accessor calls (`metrics.foo()`) and strict `th:text` escaping.
  - Built `HtmlReportGenerator` (`render`, `writeReport`) verified by `HtmlReportGeneratorTest` (`3/3`, incl. `<script>`/`<img onerror=...>` XSS escaping and nested directory creation).
- **Day 4 — `UpgradeExecutionService` Integration:**
  - Injected `ObjectProvider<LlmUsageTracker>` into `UpgradeExecutionService`'s `@Autowired` constructor (defaulting `reportOutputPath` to `migration-report.html`; legacy 12-arg test constructor skips writing to avoid polluting the repo root).
  - Calls `usageTracker.reset()` pre-run, writes `migration-report.html` on escalation, dry-run, and `--open-pr` (`finally`, after PR creation so the PR URL appears in the report), and catches report I/O errors as `WARNING:` logs so primary outcomes are never masked.
  - Updated `UpgradeExecutionServiceTest` (`7/7`, incl. PR URL + stale-metric reset + escalated report) and `CliSpringWiringTest` (`1/1`, asserting single `LlmUsageTracker` bean).
- **Day 5 — Clean Reactor Packaging & Closeout:**
  - `mvn clean package -B "-Dtest=!*LiveTest,!*PrototypeTest" "-Dsurefire.failIfNoSpecifiedTests=false"`: **`BUILD SUCCESS` (`02:29 min`, `139` run, `0` failures, `0` errors, `4` skipped)**: `core`: `9/9`, `scanner`: `22/22`, `sandbox`: `13` (`2` Docker skipped), `refactor`: `11` (`1` flag-gated skipped), `git`: `16/16`, `agents`: `46` (`1` flag-gated skipped), `cli`: `22/22`.
  - Confirmed `BOOT-INF/classes/templates/migration-report.html` and `BOOT-INF/lib/thymeleaf-3.1.3.RELEASE.jar` inside `modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar`.
  - Documented `ADR-018` in `docs/ARCHITECTURE_DECISIONS.md`.

### Completed & Verified (Partner B — Merged PR #11 `62c29fe`)
- **Day 1 — `modernizer-cli` Picocli & Non-Web Boot Fat JAR (`ADR-017`):**
  - Enabled `spring-boot-maven-plugin` (`mainClass = com.modernizer.cli.ModernizerCliApplication`, single parent-managed `repackage` execution) strictly in `modernizer-cli/pom.xml` (`ADR-002`).
  - Added `info.picocli:picocli:4.7.6`, `spring-boot-starter`, test-scoped `spring-boot-starter-test`, and `modernizer-cli/src/main/resources/application.properties` (`spring.main.web-application-type=none`, `spring.main.banner-mode=off`, Ollama `qwen2.5-coder:7b` defaults).
  - Built `ModernizerCommand` (root usage exit `2`), `UpgradeCommand` (`--repo`, `--open-pr`, `--max-retries` default `3`, validated non-blank/`>= 0`), and `ModernizerCliApplication` (`CommandLineRunner` + `ExitCodeGenerator`), verified by `ModernizerCommandTest` (`8/8` pass).
- **Day 2 — `modernizer-git` Branch Push & `GitHubPrService` (`ADR-017`):**
  - Added `spring-web`, `jackson-databind`, and test-scoped `spring-test` to `modernizer-git/pom.xml` (no Tomcat).
  - Added 1-arg `GitWorkspaceException(String)` and `GitWorkspaceService.pushBranch(...)` (HTTPS `x-access-token` auth, strict `RemoteRefUpdate.Status` verification treating `OK`/`UP_TO_DATE` as success), `remoteUrl(...)`, and `baselineBranch(...)` (`GitWorkspaceServiceTest`: `11/11` pass incl. bare-repo push + `REJECTED_NONFASTFORWARD`).
  - Built `GitHubPrService` using Spring `RestClient` (`POST /repos/{owner}/{repo}/pulls`, `X-GitHub-Api-Version: 2022-11-28`, HTTPS/SSH URL parsing, blank-token guard, secret-safe HTTP error wrapping) and `formatPullRequestBody(...)` summarizing OpenRewrite vs AI steps, `ReviewDecision`, and Before vs After metrics (`GitHubPrServiceTest`: `5/5` pass via `MockRestServiceServer`).
- **Day 3 — End-to-End Orchestrator, `@Disabled` Baseline & Conditional PR Wiring:**
  - Extracted `AgentsDefaultConfig.deterministicRefactorHook(OpenRewriteRunner, GitWorkspaceService)` (zero behavior change) to share the `Recipe(s) not found:` fallback + phase commit hook without duplication.
  - Built `UpgradeExecutionService` with fail-fast `--open-pr` checks (`GITHUB_TOKEN` + GitHub remote before Docker/Ollama), URL vs local workspace isolation, `AstIntegrityChecker.countDisabledPerFile(workspace)` fed into `AstIntegrityCheckerAdapter`, runtime `maxRetries` via the 5-arg `MigrationOrchestratorService` constructor, and post-run `pushBranch` + `createPullRequest` only on `COMPLETED` (`UpgradeExecutionServiceTest`: `5/5` pass).
- **Day 4 — Real `@ComponentScan` Shadowing Fix & Live Verification (`ADR-017`):**
  - Live fat-JAR smoke test on `benchmark-repos/legacy-employee-crud` caught alphabetical `@ComponentScan` shadowing (`AgentsDefaultConfig` registered Week 3 mocks `4` issues before `PartnerAPortsConfig`).
  - Excluded `AgentsDefaultConfig` from `@ComponentScan` in `ModernizerCliApplication`, added startup `Ports:` diagnostic logging in `UpgradeExecutionService`, and updated `CliSpringWiringTest` (`1/1` pass) to load `ModernizerCliApplication` directly without manual config ordering.
  - Re-ran live fat JAR (`upgrade --repo benchmark-repos/legacy-employee-crud --max-retries 2`): confirmed real ports (`JavaParserCodeScanner`, `DockerTestRunner`, `OpenRewriteRunner`, `AiRepairPipelineStep`, `SemanticDiffReviewer`), real `SCAN` (`13` issues), and live JDK 8 Docker `BASELINE_TEST` (~`2m 03s`, entered `Stage PLAN` before a server restart stopped the task & Docker Desktop).
  - Observed live Ollama tests during Day 4: `AiRepairOrchestratorLiveTest` (`1/1`, `164.7 s`, `approved=true, riskLevel=MEDIUM`), `MigrationOrchestratorLiveTest` (`1/1`, `78.56 s`), `MigrationPlannerLiveTest` (`1/1`, `64.32 s`). *(Live run was cancelled at 300s timer inside `OllamaStructuredOutputPrototypeTest`; `ReviewerAgentLiveTest` was not re-run because reviewer code is unchanged from Week 6.)*
- **Day 5 — Final Clean Reactor Verification & Closeout:**
  - `mvn clean package -B "-Dtest=!*LiveTest,!*PrototypeTest" "-Dsurefire.failIfNoSpecifiedTests=false"`: **`BUILD SUCCESS` (`01:02 min`, `126` run, `0` failures, `0` errors, `4` skipped)**: `core`: `7/7`, `scanner`: `22/22`, `sandbox`: `13` (`2` Docker skipped), `refactor`: `10` (`1` flag-gated skipped), `git`: `16/16`, `agents`: `44` (`1` flag-gated skipped), `cli`: `14/14` (single `spring-boot:3.4.1:repackage` pass).
  - Documented `ADR-017` in `docs/ARCHITECTURE_DECISIONS.md`.

### Remaining / Pending Before Live PR Demo
- **Live GitHub PR checkpoint:** Re-run the fat JAR with Docker Desktop + Ollama running and `GITHUB_TOKEN` exported against a disposable GitHub test repo (`--open-pr --max-retries 4`) to capture a real PR URL and a real generated `migration-report.html` for the Week 8 demo/README.

---

## Week 6 Status (`Complete` — Both Partners Merged on `main`: #9 `dac0ffc` & #10 `43edfbc`)

### Completed & Verified (Partner A)
- **Doc Verification Cleanup:** Fixed Week 5 merge leftovers in `docs/PROGRESS.md` (PR #8 merged status, removed stale `ADR-014` TODO note) and reordered `ADR-013` before `ADR-014` with a blank separator line in `docs/ARCHITECTURE_DECISIONS.md`.
- **`modernizer-scanner` — `AstIntegrityChecker` (`ADR-015`):**
  - Reused package-private `TestBaselineAnalyzer.isTestMethod(MethodDeclaration)` and `isAssertionCall(String)` (covers `assert*` and MockMvc `andExpect`) so baseline and post-migration metrics cannot drift.
  - Added `com.modernizer.scanner.AstIntegrityChecker` returning immutable `IntegrityReport(passed, baselineTestCount, actualTestCount, violations)` + `messages()` convenience helper, with `ViolationType` (`TEST_FILE_DELETED`, `TEST_COUNT_DROPPED`, `ASSERTION_COUNT_DROPPED`, `TEST_DISABLED`, `PARSE_ERROR`).
  - Handles qualified annotations (`@org.junit.jupiter.api.Disabled`, `@org.junit.Ignore`), class-level and method-level disables, unparseable test files (reported as `PARSE_ERROR` without double-flagging `TEST_FILE_DELETED`), and missing test files (without double-flagging `ASSERTION_COUNT_DROPPED`).
  - Added `countDisabledPerFile(Path)` and a 3-arg `check(Path, MigrationManifest, Map<String, Integer>)` overload so `spring-petclinic`'s pre-existing `@Disabled CrashControllerTests` is preserved cleanly without altering `modernizer-core`'s `MigrationManifest` record.
  - Verified with `AstIntegrityCheckerTest` (`8/8` passing), including an isolated `legacy-employee-crud` bad-patch injection deleting `deleteEmployeeRemovesRecordAndReturnsNoContent` (flagged `TEST_COUNT_DROPPED` + `ASSERTION_COUNT_DROPPED`) and `spring-petclinic` snapshot verification.
- **`modernizer-sandbox` — `CompilerErrorLogParser` Deduplication (Week 5 Follow-Up):**
  - Switched `errors` collection from `ArrayList` to `LinkedHashSet` (leveraging `CompilerError` record equality) to drop duplicate Maven-echoed diagnostics while preserving first-seen order (`CompilerErrorLogParserTest`: `4/4` passing).
- **Full 8-Module Reactor Verification (`mvn clean test -B`):**
  - **`BUILD SUCCESS` (`02:32 min`, `99` run, `0` failures, `0` errors, `5` skipped):** `core`: `7/7`, `scanner`: `26/26`, `sandbox`: `13` run / `2` live Docker skipped (Docker Desktop stopped), `refactor`: `10` run / `1` gated live skipped, `git`: `11/11`, `agents`: `32` run / `2` gated live skipped (all 4 Ollama live tests passed), `cli`: `0`.

### Completed & Verified (Partner B)
- **Day 1 — Deterministic Anti-Cheat Layer & `TestIntegrityChecker` Seam (`modernizer-agents`):**
  - Added `com.modernizer.agents.reviewer.TestIntegrityReport` (defensively copied record) and `TestIntegrityChecker` (`@FunctionalInterface` seam) inside `modernizer-agents` (`ADR-016`).
  - Built `ReviewerAgent` Layer 1 (fail-fast `HIGH`, `approved = false` on failed compile/tests, `null` integrity report, dropped test count, dropped/missing file assertions, removed `@Test` methods, added `@Disabled`/`@Ignore`, or verbatim `AstIntegrityChecker` violations) and Layer 2 (`MEDIUM` warnings for edits outside `MigrationPlan` scope, with Windows/POSIX path normalization and conservative `Math::min` duplicate-key merging).
- **Day 2 — Scoped `SemanticDiffReviewer` (`modernizer-agents`):**
  - Added `SemanticReviewResult` and `SemanticDiffReviewer` filtering unified diffs to security, config, filter, auth, entity/model, repository, and `src/main/resources/*.properties|yml|yaml` files (excluding `src/test/**`), capping prompts at `2,500` chars/file and `8,000` chars total, reusing `ADR-008` JSON extraction + `MAX_PARSE_ATTEMPTS = 2`, normalizing severity (`blockingRegressions` → `HIGH`, `warnings` → ≥ `MEDIUM`), and failing safe to a `MEDIUM` manual-check warning on unparseable/unavailable LLM responses.
- **Day 3 — Hybrid Verdict Composition & Spring DI Wiring:**
  - Added 3-arg `ReviewerAgent` constructors accepting `SemanticDiffReviewer`, single-pass `changedFilesProvider` snapshot, Layer 1 short-circuit before Layer 2/3, and `maxRisk(...)` aggregation preserving scope warnings alongside blocking semantic regressions.
  - Registered `@ConditionalOnMissingBean` `SemanticDiffReviewer`, `TestIntegrityChecker` (wired directly to Partner A's merged `AstIntegrityChecker`), and `ReviewerAgent` in `ModernizerPipelineConfig`, and wired `ObjectProvider<ReviewerAgent>` into `AgentsDefaultConfig.defaultPipelineHooks(...)`.
- **Day 4 — Live Ollama Anti-Cheat & Semantic Review Verification + Real False-Positive Fix:**
  - Built `ReviewerAgentLiveTest` (4 tests against isolated `GitWorkspaceService` snapshots of `benchmark-repos/legacy-employee-crud` and live `qwen2.5-coder:7b`).
  - Tightened `SYSTEM_PROMPT` to compare `-` vs `+` lines without copy-pasteable `(e.g., ...)` checklist phrases, added `reconcileBaselineFacts(...)` (`csrfAlreadyDisabledInBaseline(...)` checking both removed `-` and context ` ` lines) to downgrade CSRF-disablement false positives to `MEDIUM` warnings only when baseline already disabled CSRF (newly disabled CSRF stays `HIGH`), and switched `diff.strip()` → `diff.stripTrailing()` to preserve leading context-line spaces.
  - Live verdicts observed (`ReviewerAgentLiveTest` **`4/4` pass**, `35.65 s`): clean Security 6 → `approved=true, MEDIUM`; `/api/employees/**` `permitAll()` widening → `approved=false, HIGH`; deleted/disabled `@Test` + assertion drop → `approved=false, HIGH`; `ADMIN → USER` downgrade → `approved=false, HIGH`.
  - `AiRepairOrchestratorLiveTest` **`1/1` pass** (`178.2 s`): `approved=true, riskLevel=MEDIUM`.
- **Day 5 — Week 6 Integration & Closeout:**
  - Rebased `feat/reviewer-week6` onto Partner A's `origin/main` (`dac0ffc`), wired Partner A's real `AstIntegrityChecker` into `ModernizerPipelineConfig` via `AstIntegrityCheckerAdapter` (preserving `ReviewerAgent`'s fail-closed `null`-report guarantee), and added `AstIntegrityCheckerAdapterTest` (`2/2` pass).
  - Verified combined Week 6 Partner A + B suite (`mvn -pl modernizer-scanner,modernizer-sandbox,modernizer-agents,modernizer-cli -am ... test -B`): **`BUILD SUCCESS` (`24.040 s`, `0` failures, `0` errors; `AstIntegrityCheckerTest`: `8/8`, `CompilerErrorLogParserTest`: `4/4`, `agents` subset: `44` run / `1` flag-gated live skip incl. `AstIntegrityCheckerAdapterTest`: `2/2`, `ReviewerAgentTest`: `9/9`, `SemanticDiffReviewerTest`: `7/7`, `LegacyEmployeeCrudIntegrationTest`: `2/2`, `modernizer-cli`: `SUCCESS`)**.
  - Documented `ADR-016` in `docs/ARCHITECTURE_DECISIONS.md`.

### Handoff Notes for Week 7
- **Pre-existing `@Disabled` support:** `AstIntegrityCheckerAdapter` supports an optional `baselineDisabledPerFile` map from `AstIntegrityChecker.countDisabledPerFile(baselineRepo)` for repos like `spring-petclinic` (`CrashControllerTests`). Pass it in Week 7 CLI/runner setup when snapshotting baseline repos.
- **Note on flag-gated tests:** `OpenRewriteRunnerTest` live (`-Dmodernizer.live.openrewrite=true`), `PartnerAPortsWiringTest` live checkpoint (`-Dmodernizer.live.checkpoint=true`), and `SelfHealingLoopLiveTest` (`-Dmodernizer.live.week5=true`) remain opt-in.

---

## Week 5 Status (`Complete` — Merged on `main`: #7 `7c83178` & #8 `e98886b`)

### Completed & Verified (Partner A)
- **Day 1 — Environment Check & Benchmark #2 (`legacy-security-portal`):**
  - Verified live Docker `29.10.2` and Ollama `qwen2.5-coder:7b` on `feat/benchmarks-week5`.
  - Created `benchmark-repos/legacy-security-portal/` (9 files: Java `1.8`, Spring Boot `2.7.18`, `WebSecurityConfigurerAdapter`, `GlobalMethodSecurityConfiguration`, `@EnableGlobalMethodSecurity`, `javax.servlet.Filter`, `javax.validation`, 7 JUnit 4 + MockMvc behavioral tests).
  - Verified JDK 8 baseline in Docker (`7/7` passed, `54.6s`); OpenRewrite (`rewrite:6.46.1:run`) succeeded (6 files edited) and compiled on JDK 21, then failed at runtime (`7/7` errors: `IllegalArgumentException: EnableGlobalMethodSecurity is required` from `MethodSecurityConfig`).
- **Day 2 — Benchmark #3 (`legacy-jdk8-apis`):**
  - Created `benchmark-repos/legacy-jdk8-apis/` (8 files: Java `1.8`, Spring Boot `2.7.18`, `sun.misc.BASE64Encoder`/`BASE64Decoder`, bundled `javax.xml.bind.*`, 5 JUnit 4 tests).
  - Verified JDK 8 baseline in Docker (`5/5` passed, `35.7s`); exposed host-JDK-21 `rewrite:run` pre-compile failure before recipes could execute.
- **Day 3 — Benchmark #4 (Vendored `spring-petclinic` `2.7.3`):**
  - Vendored pinned `spring-projects/spring-petclinic` commit `276880e` (`108` files, Java `1.8`, Spring Boot `2.7.3`, **no nested `.git`**) into `benchmark-repos/spring-petclinic/` (`ADR-013`).
  - Uncovered Windows CRLF `mvnw` failure in Linux Docker (`sh: 1: ./mvnw: not found`, exit `127`) and `spring-javaformat-maven-plugin:0.0.31` bytecode skew (`55.0` vs `52.0`) on JDK 8 + post-OpenRewrite formatting block on 34 files on JDK 21.
  - Verified JDK 8 baseline in Docker with LF `mvnw` + `-Dspring-javaformat.skip=true` (`Tests run: 41, Failures: 0, Errors: 0, Skipped: 1`, `BUILD SUCCESS`).
- **Day 4 — Evidence-Driven Hardening & Regression Tests (`ADR-013`):**
  - `modernizer-scanner`: Updated `TestBaselineAnalyzer` to count MockMvc `andExpect` calls alongside `assert*` (`TestBaselineAnalyzerTest`, `JavaParserCodeScannerTest`, `PartnerAPortsWiringTest` updated; `EmployeeControllerTest`: `3 → 10`, `PortalSecurityTest`: `0 → 12`, PetClinic: `31 → 114`).
  - `modernizer-sandbox`: Updated `DockerTestRunner` to detect `\r` in `mvnw` and fall back to container `mvn` without mutating the repo, and pass `-Dspring-javaformat.skip=true` (`DockerTestRunnerTest` updated).
  - `modernizer-refactor`: Updated `OpenRewriteRunner` to keep `rewrite:run` primary and retry `rewrite:runNoFork` only when `exitCode != 0 && log.contains("COMPILATION ERROR") && !log.contains("Running recipe(s)...")` (`OpenRewriteRunnerTest` live verified `6/6`, `0` skipped, `33.8s`).
  - Verified full 8-module reactor `mvn test -B` on Day 4 with live Docker & Ollama: **`BUILD SUCCESS` (`80` tests run, `0` failures, `0` errors, `2` flag-gated skips)**.
- **Day 5 — Post-Hardening Benchmark Matrix & Closeout:**
  - Re-scanned all 4 benchmarks via `ScannerReportCli`, verified `OpenRewriteRunnerTest` live (`6/6`, `0` skipped), and verified post-`runNoFork` JDK 21 compile failure signatures on `legacy-jdk8-apis` (`package jakarta.xml.bind does not exist` + `sun.misc.BASE64*`).
  - *(Note: Docker Desktop was stopped after a server restart on Day 5; re-run `DockerTestRunnerTest` & `PartnerAPortsWiringTest` live once Docker Desktop is started if desired before merging.)*

### 4-Repo Benchmark Matrix
| Benchmark | Java / Boot | Issues (`ScannerReportCli`) | Baseline Tests (JDK 8 Docker) | Assertions (post-hardening) | Post-OpenRewrite JDK 21 Signature |
|---|---|---|---:|---:|---|
| `legacy-employee-crud` *(unmodified)* | `1.8` / `2.7.18` | `13` (`POM=2, JAVAX=10, SEC5=1`) | `5/5` pass | `10` *(was `3`)* | Semantic `SecurityConfig` / JUnit issues |
| `legacy-security-portal` | `1.8` / `2.7.18` | `13` (`POM=2, JAVAX=8, SEC5=3`) | `7/7` pass | `12` *(was `0`)* | Compiles, fails runtime (`EnableGlobalMethodSecurity is required`, `7/7` errors) |
| `legacy-jdk8-apis` | `1.8` / `2.7.18` | `12` (`POM=2, JDK8=10`) | `5/5` pass | `10` | `runNoFork` upgrades POM/JAXB/JUnit; JDK 21 fails compile (`jakarta.xml.bind` missing dep + `sun.misc.BASE64*`) |
| `spring-petclinic` (`276880e`) | `1.8` / `2.7.3` | `52` (`POM=2, JAVAX=47, JDK8=3`) | `41` (`1` skipped) pass *(`-Dspring-javaformat.skip=true`)* | `114` *(was `31`)* | `rewrite:run` edits 24 files; ready for Partner B loop with `-Dspring-javaformat.skip=true` |

### Completed & Verified (Partner B)
- **Day 1 — `modernizer-git` Hard Rollback & Docker/Ollama Verification:**
  - Verified live Docker Engine (`29.10.1`, pulled `maven:3.9-eclipse-temurin-8` and `maven:3.9-eclipse-temurin-21`) and Ollama (`qwen2.5-coder:7b`).
  - Added `GitWorkspaceService.resetToCommit(Path, String)` executing `ResetType.HARD` + `git.clean().setCleanDirectories(true).setForce(true)` and returning the resolved full SHA-1 (`GitWorkspaceServiceTest` rollback & invalid-revision tests passing; normalized `\r\n` → `\n` for Windows `core.autocrlf=true`).
  - Surfaced `SocketTimeoutException` in Partner A's `DockerImageManager.READ_TIMEOUT_MILLIS` (`120_000` ms < `DockerTestRunner.DEFAULT_TIMEOUT` 10 min).
- **Day 2 — `modernizer-sandbox` Timeout Fix, Loop Telemetry & Regression Rollback:**
  - Raised `DockerImageManager.READ_TIMEOUT_MILLIS` from `120_000` → `660_000` ms (flagged for Partner A).
  - Added `com.modernizer.agents.orchestrator.RepairIterationMetric(attempt, compiled, compilerErrorCount, failedTestCount, regressed)` and extended `MigrationRunReport` with `repairHistory` + `rolledBack` (preserving the 9-arg convenience constructor).
  - Updated `MigrationOrchestratorService` with `DEFAULT_MAX_CONSECUTIVE_REGRESSIONS = 2`, phase-first `isRegression(...)` (`!compiled -> compiled` is progress; `compiled -> !compiled` is regression), `CheckpointStep` / `RollbackStep` hooks (preserving the 4-arg `PipelineHooks` constructor), pre-streak checkpoint rollback, and `NEEDS_HUMAN_REVIEW` escalation.
  - Re-ran live checkpoint `PartnerAPortsWiringTest#runsLivePartnerACheckpointOnIsolatedBenchmarkRepoWhenDockerAndOpenRewriteEnabled` (`-Dmodernizer.live.checkpoint=true`): **PASS** (`1/1`, `158.8s`).
- **Day 3 — Spring DI Rollback Wiring & `AiRepairPipelineStep` Path Hardening:**
  - Wired `checkpoint` (`headCommitSha`) and `rollback` (`resetToCommit`) in `AgentsDefaultConfig.defaultPipelineHooks(...)` guarded by `.git` presence.
  - Hardened `AiRepairPipelineStep.resolveRepoRelativeFile(...)` against `/C:/...` Windows URI-style paths, root/empty `/workspace/` paths, and `InvalidPathException` (`AiRepairPipelineStepTest`: passing).
- **Day 4 — Live End-to-End Self-Healing Checkpoint & Real-Bug Hardening:**
  - Added gated `SelfHealingLoopLiveTest` (`-Dmodernizer.live.week5=true`) running the full real stack (`PartnerAPortsConfig` + `AgentsDefaultConfig` + `ModernizerPipelineConfig` + `MigrationPlannerAgent` + `MigrationOrchestratorService`) on an isolated snapshot of `benchmark-repos/legacy-employee-crud`.
  - Tightened `MigrationPlannerAgent` prompt to restrict OpenRewrite recipe IDs to verified defaults (`UpgradeToJava21`, `UpgradeSpringBoot_3_4`) and added a defense-in-depth `Recipe(s) not found:` fallback to `runDefaultRecipes(repo)` in `AgentsDefaultConfig`.
  - Excluded `target/` build artifacts via `.git/info/exclude` inside `GitWorkspaceService.prepareWorkspace(...)` and added `diffFromBaseline(Path, String)` using JGit `PathFilter`.
  - Updated `AiRepairPipelineStep` to prioritize production classes named in `TestFailure` stack traces/messages (e.g., `SecurityConfig.class`) over innocent test classes, and inject per-file baseline diff context (capped at 2500 chars) so silent OpenRewrite drops (e.g., dropped `User.builder().password(...)`) are visible to the LLM.
  - Removed the hardcoded `"admin123"` example from `MigrationCheatSheet` and added concise stage `log.info(...)` progress logging to `MigrationOrchestratorService`.
  - Live `SelfHealingLoopLiveTest` **PASS** (`1/1`, `17m43s`): clean diff (zero `target/` files), OpenRewrite upgraded `2.7.18 → 3.4.13` / `1.8 → 21` / `javax → jakarta` / JUnit 4 → 5, `qwen2.5-coder:7b` recovered `"password"` from baseline diff on attempt 1 (introducing an extra `)` typo that plateaued at `2` identical `CompilerError`s), and the orchestrator safely escalated to `NEEDS_HUMAN_REVIEW` after `3` attempts without mutating `benchmark-repos/`.
- **Day 5 — Week 5 Partner B Closeout:**
  - Full 8-module reactor `mvn clean test -B`: **`BUILD SUCCESS`** (`11m02s`, `0` failures, `0` errors; `core`: `7/7`, `scanner`: `17/17`, `sandbox`: `12/12` incl. live Docker, `refactor`: `9` run / `1` gated live skipped, `git`: `11/11`, `agents`: `32` run / `2` gated live skipped incl. live Ollama tests passing, `cli`: `0`).
  - Documented self-healing rollback/telemetry trade-offs in `docs/ARCHITECTURE_DECISIONS.md` (`ADR-014`).

### Handoff Notes for Week 6
- **Already integrated from Partner B:** `DockerImageManager.READ_TIMEOUT_MILLIS` raised from `120_000` → `660_000` ms so `waitContainerCmd` does not time out before `DockerTestRunner.DEFAULT_TIMEOUT` (10 min).
- **Optional Partner A follow-up (`CompilerErrorLogParser`):** Deduplicate identical `(filePath, lineNumber, columnNumber, message)` entries — Maven echoed `line 26, col 149: ';' expected` twice in the live run.
- **Week 6 motivation observed live:** `qwen2.5-coder:7b` drifted `.roles("ADMIN")` → `.roles("USER")` during `SecurityConfig.java` repair — ideal test case for Week 6's `ReviewerAgent` semantic diff review!

---

## Week 4 Status (`Complete` — Both Partners Merged on `main`: #5 `7487895` & #6 `f5b4be8`)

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
  - Updated `AgentsDefaultConfig` with `@Bean @ConditionalOnMissingBean(PipelineHooks.class) defaultPipelineHooks(...)` and `MigrationOrchestratorService` with an `@Autowired` 4-arg constructor accepting `ObjectProvider<PipelineHooks>`, verified by `PartnerAPortsWiringTest` (`2` offline passing, `1` gated live checkpoint test `-Dmodernizer.live.checkpoint=true`).
- **Day 5 — Week 4 Partner A Checkpoint & Closeout:**
  - Verified full 8-module reactor `mvn clean test -B` (`0` failures/errors; live Docker/Ollama/OpenRewrite tests guarded cleanly by `Assumptions`) and documented `ADR-010` & `ADR-011`.
  - Pre-Week-5 live verification (post-merge `f5b4be8`, Windows PowerShell with quoted `"-D..."` flags after `mvn clean install -DskipTests`): `mvn clean install -DskipTests` (`8/8 SUCCESS`, `10.6s`), `DockerImageManagerTest` (`2/2`, `0` skipped), `DockerTestRunnerTest` (`4/4`, `0` skipped, `62.5s`), `OpenRewriteRunnerTest` live (`5/5`, `0` skipped, `104.0s`), and `PartnerAPortsWiringTest` live checkpoint (`3/3`, `0` skipped, `186.2s`).

### Completed & Verified (Partner B)
- **Day 1 — `modernizer-git` `GitWorkspaceService` Lifecycle:**
  - Promoted `org.eclipse.jgit:7.5.0.202512021534-r` to compile scope in `modernizer-git/pom.xml` (`ADR-005`).
  - Built `com.modernizer.git.GitWorkspaceService` (`DEFAULT_BRANCH = "ai-modernize/java21-sb3"`) and `GitWorkspaceException`: clones real Git repos or snapshots non-Git benchmark directories (skipping `.git`/`target`) with a baseline commit on `main`, and commits per phase via two-pass staging (`addFilepattern(".")` + `setUpdate(true)`) while skipping clean-tree no-ops (`GitWorkspaceServiceTest`: `4/4` passing on Day 1).
- **Day 2 — `modernizer-git` Unified Diffs via `DiffFormatter`:**
  - Added `headCommitSha`, `diffWorkingTree`, `diffBetweenCommits`, `diffFromBaseline`, and `changedFilesFromBaseline` in `GitWorkspaceService` using JGit `DiffFormatter` (`RawTextComparator.DEFAULT`, `setDetectRenames(true)`), resolving `refs/remotes/origin/HEAD` → `refs/heads/main` → `refs/heads/master` (`GitWorkspaceServiceTest`: `6/6`, `JGitBranchAndDiffPrototypeTest`: `2/2`).
- **Day 3 — `modernizer-refactor` `AiRefactorAgent` & `CodePatch`:**
  - Added `spring-ai-starter-model-ollama` (compile scope) and `spring-boot-starter-test` (test scope) to `modernizer-refactor/pom.xml` alongside Partner A's `maven-invoker`.
  - Built `com.modernizer.refactor.ai.CodePatch(filePath, updatedFullFileContent, explanation)`, `MigrationCheatSheet` (keyword-gated Java 21 / Security 6 / JUnit 5 hints), and `AiRefactorAgent` with string-aware balanced-brace JSON extraction (`ADR-012`), Java code-fence stripping, `/workspace/` container path matching, path-traversal guards, and `MAX_PARSE_ATTEMPTS = 2` (`AiRefactorAgentTest`: `4/4` passing).
- **Day 4 — `modernizer-agents` Hook Injection & Repair Wiring:**
  - Built `AiRepairPipelineStep` (compiler errors → test failures → `AI_SEMANTIC_REFACTOR` targets, capped at `DEFAULT_MAX_FILES_PER_ATTEMPT = 3`, committing each attempt via `GitWorkspaceService`) and `ModernizerPipelineConfig`, composed into `AgentsDefaultConfig.defaultPipelineHooks(...)` alongside Partner A's `OpenRewriteRunner` (`ADR-012`).
  - Verified with `AiRepairPipelineStepTest` (`2/2` offline) and `AiRepairOrchestratorLiveTest` (`1/1` live Ollama `qwen2.5-coder:7b` + `JavaParserCodeScanner` + `GitWorkspaceService`).
- **Day 5 — Week 4 Partner B Checkpoint & Rebase onto Partner A `main` (`7487895`):**
  - Added `LegacyEmployeeCrudIntegrationTest` verifying an isolated `GitWorkspaceService` snapshot of `benchmark-repos/legacy-employee-crud` plus full `PartnerAPortsConfig` + `AgentsDefaultConfig` + `ModernizerPipelineConfig` Spring wiring.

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

## Post-Week-8 Hardening & Remaining Optional Backlog
- **Completed:** Invalid/blank `CodePatch` escalation guard + `appliedAny` commit guard in `AiRepairPipelineStep` (PR #14 `705a1ef`, `ADR-020`).
- **Completed:** Deterministic JAXB Maven dependency injection (`jakarta.xml.bind-api` + `jaxb-runtime`) in `PomDependencyInjector` called by `AiRepairPipelineStep`.
- **Completed:** `llm-only` `8,000`-char local context guard in `UpgradeExecutionService` to skip oversized files (e.g., `spring-petclinic`'s `376`-line `pom.xml`) instead of stalling Ollama.
- **Completed:** Actionable GitHub PAT `workflow`-scope rejection hint in `GitWorkspaceService.pushBranch(...)`.
- **Remaining:** Filter OpenRewrite-modified files (or optionally exclude `.github/workflows/*.yml`) so Layer 2 scope warnings stay minimal and PATs don't require `workflow` scope.
- **Remaining:** Record & upload the 2-minute demo video from `docs/DEMO_SCRIPT.md` and link it at the top of `README.md`.
- **Remaining:** Complete the 2-hour Partner A ↔ Partner B role-swap mock interview.

## Web Deployment Milestone

- Implemented React frontend and Spring Boot REST API.
- Full Maven reactor build: 9/9 SUCCESS.
- All four web module tests passed.
- Live PetClinic migration: COMPLETED.
- Java 8 upgraded to Java 21.
- Spring Boot 2.7.3 upgraded to 3.4.13.
- Tests preserved: 41/41.
- Reviewer approved with MEDIUM risk.
- Azure hosting pending.
