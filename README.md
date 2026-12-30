# Legacy Java Modernizer

**Autonomous, locally runnable multi-agent pipeline that upgrades Java 8 / Spring Boot 2.x repositories to Java 21 / Spring Boot 3.4 — combining deterministic AST/LST tooling (`JavaParser` + `OpenRewrite`), Docker-sandboxed verification (`JDK 8` vs `JDK 21`), bounded local LLM self-repair (`Spring AI` + `Ollama`), anti-cheat test guardrails, and automated GitHub PR + HTML report generation.**

- **Live Demo Pull Request (`spring-petclinic` `2.7.3` → `3.4.x` / Java `21`):** [anshhgottacode/petclinic-modernizer-demo#1](https://github.com/anshhgottacode/petclinic-modernizer-demo/pull/1) (`41/41 → 41/41`, `0` retries, `4,292` Ollama tokens, `$0.00`)
- **Sample HTML Migration Report:** [`docs/reports/spring-petclinic-hybrid-report.html`](docs/reports/spring-petclinic-hybrid-report.html)
- **Full 4×3 Ablation Results:** [`docs/BENCHMARK_RESULTS.md`](docs/BENCHMARK_RESULTS.md)
- **Architecture Decision Records (`ADR-001`–`ADR-024`):** [`docs/ARCHITECTURE_DECISIONS.md`](docs/ARCHITECTURE_DECISIONS.md)
- **2-Minute Demo Script:** [`docs/DEMO_SCRIPT.md`](docs/DEMO_SCRIPT.md)

---

## Architecture

```mermaid
flowchart LR
    CLI["modernizer-cli<br/>(Picocli + Fat JAR)"] --> ORCH["MigrationOrchestratorService<br/>(modernizer-agents)"]

    ORCH --> SCAN["1. SCAN<br/>JavaParserCodeScanner<br/>(modernizer-scanner)"]
    SCAN --> BASE["2. BASELINE_TEST (JDK 8)<br/>DockerTestRunner<br/>(modernizer-sandbox)"]
    BASE --> PLAN["3. PLAN<br/>MigrationPlannerAgent<br/>(Ollama qwen2.5-coder:7b)"]
    PLAN --> ORW["4. DETERMINISTIC_REFACTOR<br/>OpenRewriteRunner<br/>(maven-invoker)"]
    ORW --> LOOP["5. TEST_LOOP (JDK 21)<br/>DockerTestRunner + Surefire XML"]

    LOOP -- "fail & retries left" --> REPAIR["AiRepairPipelineStep<br/>AiRefactorAgent + JGit diff"]
    REPAIR -- "2 consecutive regressions" --> RB["JGit Hard Rollback<br/>resetToCommit()"]
    REPAIR --> LOOP
    RB --> HUMAN["NEEDS_HUMAN_REVIEW"]

    LOOP -- "compiled & tests pass" --> REV["6. REVIEW (3-Layer Guardrail)<br/>AstIntegrityChecker + Scope +<br/>SemanticDiffReviewer"]
    REV -- "HIGH / blocked" --> HUMAN
    REV -- "approved" --> PR["7. PR & REPORT<br/>GitWorkspaceService.pushBranch<br/>GitHubPrService + Thymeleaf HTML"]

    CORE["modernizer-core<br/>(Records, Ports, LlmUsageTracker)"] -. "shared contracts" .- CLI
    CORE -. "shared contracts" .- ORCH
    CORE -. "shared contracts" .- SCAN
    CORE -. "shared contracts" .- BASE
    CORE -. "shared contracts" .- ORW
```

### Why Hybrid Beats Pure OpenRewrite and Pure LLM
1. **Deterministic first (`OpenRewrite`):** Handles mechanical `pom.xml`, `javax.* → jakarta.*`, and JUnit 4→5 edits out-of-process (`maven-invoker`, avoiding Spring/Jackson classpath collisions — [`ADR-011`](docs/ARCHITECTURE_DECISIONS.md)).
2. **Targeted LLM repair second (`Spring AI` + `Ollama`):** Sends only failing files, exact `javac`/Surefire diagnostics, and per-file baseline `git diff` context (`2,500`-char cap) with bounded retries and phase-first regression rollback (`ADR-012`, `ADR-014`).
3. **Fail-closed 3-layer reviewer:** Blocks deleted/disabled `@Test` methods and dropped assertions (`AstIntegrityChecker` including MockMvc `andExpect`), warns on out-of-plan edits, and runs scoped semantic diff review (`ADR-015`, `ADR-016`).
4. **Zero API cost:** Runs 100% locally on `qwen2.5-coder:7b` (`temperature=0.15`), capturing exact prompt/completion token counts and inference latency from Spring AI `ChatResponse` metadata (`ADR-018`).

---

## Multi-Module Layout

| Module | Responsibility | Key Technologies |
|---|---|---|
| `modernizer-core` | Immutable shared `record` contracts, `CodeScanner`/`TestRunner` ports, mocks, zero-dependency `LlmUsageTracker` | Java 21 |
| `modernizer-scanner` | `pom.xml` analyzer, AST issue visitor, MockMvc-aware test/assertion baseline, `AstIntegrityChecker` | `JavaParser 3.28.2`, `maven-model 3.9.11` |
| `modernizer-sandbox` | Isolated JDK 8 & JDK 21 Maven test runner, `javac` log parser (`LinkedHashSet` dedupe), XXE-hardened Surefire XML parser | `docker-java 3.4.2` (OkHttp), `eclipse-temurin` |
| `modernizer-refactor` | Out-of-process `OpenRewriteRunner` (`run` → conditional `runNoFork` retry) & single-file `AiRefactorAgent` | `maven-invoker 3.3.0`, Spring AI `1.0.3` |
| `modernizer-git` | Isolated JGit workspace snapshots, unified diffs, hard rollback, secret-safe push, `GitHubPrService` (`RestClient`) | `JGit 7.5.0`, Spring `RestClient` |
| `modernizer-agents` | `MigrationPlannerAgent`, `MigrationOrchestratorService`, `AiRepairPipelineStep`, 3-layer `ReviewerAgent`, `SemanticDiffReviewer` | Spring Boot `3.4.1`, Spring AI `1.0.3` |
| `modernizer-cli` | Non-web Picocli fat JAR (`--mode`, `--open-pr`, `--max-retries`), `MetricsCollector`, standalone Thymeleaf `migration-report.html` | `Picocli 4.7.6`, `Thymeleaf 3.1.3` |
| `benchmark-repos/` | 4 isolated Java 8 / Spring Boot 2.7 benchmarks (excluded from reactor build) | `legacy-employee-crud`, `legacy-security-portal`, `legacy-jdk8-apis`, `spring-petclinic` (`276880e`) |

---

## Verified 4-Repo × 3-Mode Ablation Benchmark

Run using the packaged `modernizer-cli` fat JAR on Windows 11, Oracle JDK `21.0.8`, Docker Engine `29.10.2` (`maven:3.9-eclipse-temurin-8` / `21`), and Ollama `qwen2.5-coder:7b` (**API cost `$0.00`** for every run). Full per-run logs and diagnostics live in [`docs/BENCHMARK_RESULTS.md`](docs/BENCHMARK_RESULTS.md).

| Repository | Mode | Compile (JDK 21) | Tests Passed | Repair Attempts | Ollama Calls | Total Tokens | LLM Inference | Wall Time | Final State (Risk) |
|---|---|---|---:|---:|---:|---:|---:|---:|---|
| `legacy-employee-crud` | 1: OpenRewrite Only | Pass (`0`) | `0/5` | `0` | `0` | `0` | `0.00 s` | `07:17` | `NEEDS_HUMAN_REVIEW` |
| `legacy-employee-crud` | 2: Ollama Only | Fail (`2`) | `COMPILE_FAIL` | `3` | `8` | `12,989` | `165.77 s` | `06:13` | `NEEDS_HUMAN_REVIEW` |
| `legacy-employee-crud` | 3: Hybrid | Fail (`1`) | `COMPILE_FAIL` | `3` | `4` | **`9,738`** | **`63.94 s`** | `06:08` | `NEEDS_HUMAN_REVIEW` |
| `legacy-security-portal` | 1: OpenRewrite Only | Pass (`0`) | `0/7` | `0` | `0` | `0` | `0.00 s` | `03:45` | `NEEDS_HUMAN_REVIEW` |
| `legacy-security-portal` | 2: Ollama Only | Fail (`6`) | `COMPILE_FAIL` | `3` | `9` | `15,078` | `198.49 s` | `05:38` | `NEEDS_HUMAN_REVIEW` |
| `legacy-security-portal` | 3: Hybrid | OpenRewrite Pass → Abort | `0/7` → Abort | `1` *(aborted)* | — | — | — | `03:10` | `ERROR` *(blank `CodePatch`)* |
| `legacy-jdk8-apis` | 1: OpenRewrite Only | Fail (`48`) | `COMPILE_FAIL` | `0` | `0` | `0` | `0.00 s` | `03:04` | `NEEDS_HUMAN_REVIEW` |
| `legacy-jdk8-apis` | 2: Ollama Only | Fail (`36`) | `COMPILE_FAIL` | `3` | `11` | `17,213` | `178.48 s` | `05:03` | `NEEDS_HUMAN_REVIEW` |
| `legacy-jdk8-apis` | 3: Hybrid | Fail (`48 → 36`) | `COMPILE_FAIL` | `3` | `8` | **`13,305`** | **`124.85 s`** | `05:53` | `NEEDS_HUMAN_REVIEW` |
| `spring-petclinic` (`276880e`) | 1: OpenRewrite Only | Pass (`0`) | **`41/41`** | `0` | `0` | `0` | `0.00 s` | `14:34` | **`COMPLETED`** (`MEDIUM`) |
| `spring-petclinic` (`276880e`) | 2: Ollama Only | *Timeout* | N/A | `0` | — | — | `> 1,590 s` | `30:50+` | `TIMEOUT` *(376-line `pom.xml`)* |
| `spring-petclinic` (`276880e`) | 3: Hybrid | Pass (`0`) | **`41/41`** | `0` | `2` | **`4,292`** | **`70.13 s`** | `13:05` | **`COMPLETED`** (`MEDIUM`) |

### Key Takeaways
- **Hybrid slashes LLM usage & latency on every repo:** `25%` fewer tokens / `60%` fewer completion tokens / **`2.6×` faster inference** on `legacy-employee-crud`; `23%` fewer tokens / **`1.4×` faster inference** on `legacy-jdk8-apis`; and **`41/41` completed in 2 Ollama calls (`4,292` tokens)** on `spring-petclinic` where LLM-only stalled for `26+` minutes on file 1/15 (`376`-line `pom.xml`, default `4096`-token context).
- **Pure OpenRewrite fails `3/4` repos:** Silently breaks at *runtime* despite compiling on `legacy-employee-crud` (`0/5`) and `legacy-security-portal` (`0/7`), and fails compilation (`48` errors) on `legacy-jdk8-apis`.
- **Real demo PR verified:** `spring-petclinic` JDK 8 → JDK 21 build time dropped **`230.39 s → 132.58 s`** (`42%` faster), `41/41` tests passed (preserving pre-existing `@Disabled CrashControllerTests`), `0` false-positive semantic review blocks ([PR #1](https://github.com/anshhgottacode/petclinic-modernizer-demo/pull/1)).

---

## Quickstart

### Prerequisites
- **Java 21** & **Maven 3.9+**
- **Docker Desktop** running (pulls `maven:3.9-eclipse-temurin-8` and `maven:3.9-eclipse-temurin-21`)
- **Ollama** running with `qwen2.5-coder:7b` (`ollama pull qwen2.5-coder:7b`)
- *(Optional, for `--open-pr`)* `GITHUB_TOKEN` env var (classic PAT needs **`repo` + `workflow`** if OpenRewrite edits `.github/workflows/*`; fine-grained PAT needs **`Contents`**, **`Pull requests`**, and **`Workflows`** read/write)

### Build & Run Offline Unit Tests
```powershell
mvn clean package -B "-Dtest=!*LiveTest,!*PrototypeTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

### Run the CLI
```powershell
# Dry-run on a local benchmark repo (generates migration-report.html)
java -jar modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar upgrade `
  --repo benchmark-repos/spring-petclinic `
  --mode hybrid `
  --max-retries 3

# Ablation modes: hybrid (default) | openrewrite-only | llm-only
java -jar modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar upgrade `
  --repo benchmark-repos/legacy-employee-crud `
  --mode openrewrite-only

# Automated GitHub PR mode (Windows PowerShell 5.1)
$env:GITHUB_TOKEN = (Read-Host "Paste GitHub token")
java -jar modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar upgrade `
  --repo "https://github.com/<owner>/<repo>.git" `
  --mode hybrid `
  --open-pr `
  --max-retries 3
Remove-Item Env:GITHUB_TOKEN
```

---

## Known Limitations (Honest Engineering Boundaries)
- **Blank `CodePatch` retries:** `qwen2.5-coder:7b` occasionally returns blank `updatedFullFileContent` on multi-bean Spring Security configs (observed on `legacy-security-portal` Mode 3 attempt 1 in the archived ablation table); `AiRepairPipelineStep` now catches repeated invalid-patch exceptions (`IllegalStateException` / `IllegalArgumentException`) and escalates cleanly to `NEEDS_HUMAN_REVIEW` without skipping the HTML report.
- **Missing Maven dependency injection:** On `legacy-jdk8-apis`, Hybrid repaired `sun.misc.BASE64*` (`48 → 36` errors) but could not inject missing `jakarta.xml.bind-api` / `jaxb-runtime` dependencies into `pom.xml`.
- **Context-window limit on large files:** Local `7B` models with default `4096`-token context stall when asked to rewrite whole `350+`-line `pom.xml` files in JSON (`spring-petclinic` Mode 2); OpenRewrite avoids this entirely in Hybrid mode.
- **Layer 2 scope warnings on OpenRewrite edits:** OpenRewrite updates more files than the planner lists (e.g., Gradle/workflow files in `spring-petclinic`), producing benign `MEDIUM` out-of-scope warnings.
- **GitHub PAT `workflow` scope:** Repos whose `.github/workflows/*.yml` files are updated by OpenRewrite require `workflow` scope on the PAT; otherwise JGit's `RemoteRefUpdate.Status` check safely reports `REJECTED_OTHER_REASON`.

---

## Team & Engineering Docs
Built in 8 weeks by a 2-partner team with cross-PR reviews, shared `modernizer-core` contracts, and 20 recorded ADRs:
- **Partner A:** `modernizer-scanner`, `modernizer-sandbox`, `OpenRewriteRunner` (`modernizer-refactor`), `benchmark-repos`, metrics & Thymeleaf HTML report (`modernizer-cli`)
- **Partner B:** `modernizer-agents`, `AiRefactorAgent` (`modernizer-refactor`), `modernizer-git`, Picocli CLI & `GitHubPrService` (`modernizer-cli`)
- **Docs:** [`PROGRESS.md`](docs/PROGRESS.md) · [`ARCHITECTURE_DECISIONS.md`](docs/ARCHITECTURE_DECISIONS.md) · [`BENCHMARK_RESULTS.md`](docs/BENCHMARK_RESULTS.md) · [`WEEK1_BREAKING_ERRORS.md`](docs/WEEK1_BREAKING_ERRORS.md) · [`DEMO_SCRIPT.md`](docs/DEMO_SCRIPT.md)

## Web workbench and deployment

The public frontend and authenticated, on-demand migration runner are documented in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md). The original CLI remains supported. Archived results are available without the runner; live jobs invoke the real CLI.

Phase 3 adds opt-in public GitHub repository migration for a pinned commit of a compatible Maven Java 8 / Spring Boot 2.x project, using a restricted offline Docker worker (OpenRewrite-only). Job-scoped downloads include migrated source, a change manifest and migration report. Bundled benchmarks retain all existing modes and archives. External hybrid/LLM-only, arbitrary repository compatibility and production-grade isolation are not claimed. Local PetClinic acceptance passed. Phase 4 adds owner-operated Azure provisioning, HTTPS, cost controls and target acceptance scripts. Azure remote API acceptance passed for bundled Hybrid and pinned external OpenRewrite-only PetClinic, with authenticated reports and 19 verified change hashes. Public [GitHub Pages workbench](https://anshhgottacode.github.io/legacy-java-modernizer/) is configured with the Azure runner; browser connection and closed admission verified. The owner confirmed VM deallocation after acceptance; the public archive was independently checked afterward (all 12 benchmark runs visible). Live migration execution is owner-controlled; browser live-job and download clicks were not independently repeated after remote API acceptance. See [deployment scope and verification](docs/DEPLOYMENT.md#phase-3--pinned-external-repositories-local-acceptance-passed).

See [Azure cost-controlled deployment](docs/AZURE_DEPLOYMENT.md) for the approved student-credit configuration, private verification, HTTPS, budget alerts and VM deallocation.
