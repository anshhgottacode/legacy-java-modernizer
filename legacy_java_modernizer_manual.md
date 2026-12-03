# Legacy Java Modernizer — 2-Month Complete Engineering & Learning Manual

> **Locked-In Stack:** **100% Java 21 + Spring Boot 3.x + Spring AI + Ollama (Zero API Cost)**
>
> **Goal:** Build a production-grade, 100% Java multi-agent system that safely upgrades legacy **Java 8 / Spring Boot 2.x** repositories to **Java 21 / Spring Boot 3.x**—while ensuring **both partners** deeply understand every layer (AST parsing, OpenRewrite, Docker sandboxing, Spring AI orchestration, guardrails, and Git automation).

---

## 1. System Architecture & Tech Stack (100% Java, \$0 API Cost)

### High-Level Pipeline

```mermaid
flowchart TD
    Input["Legacy Repo (Java 8 / Spring Boot 2)"] --> JGit["JGit Workspace Manager (Clone & Branch)"]
    JGit --> Baseline["Test Runner (Docker JDK 8 Baseline Metrics)"]
    Baseline --> Scanner["1. Code Scanner (JavaParser + maven-model)"]
    Scanner --> Manifest["MigrationManifest (Java Record)"]
    Manifest --> Planner["2. Migration Planner (Spring AI + Ollama)"]
    Planner --> Plan["Ordered MigrationPlan (DAG / Task List)"]
    Plan --> Deterministic["3a. Deterministic Refactor (OpenRewrite Recipes)"]
    Deterministic --> TestLoop["4. Test Runner (Docker JDK 21 + Maven Invoker)"]
    TestLoop -- "Compile / Test Errors (Max 3-4 Retries)" --> AIRefactor["3b. AI Refactor Agent (Spring AI + Ollama Repair)"]
    AIRefactor --> TestLoop
    TestLoop -- "All Tests Pass" --> Reviewer["5. Reviewer Agent (AST Anti-Cheat + Security Gate)"]
    Reviewer -- "Rejected (Test Deleted / High Risk)" --> Flag["Human Review Flagged"]
    Reviewer -- "Approved" --> PR["GitHub PR + Before/After Metrics Report"]
```

### Tech Stack & Why Each Tool Was Chosen

| Layer | Chosen Java Tech | Why This Over Alternatives |
| :--- | :--- | :--- |
| **Language & Runtime** | **Java 21 (LTS)** | You eat your own dog food (`record`, `sealed interface`, pattern matching `switch`, Virtual Threads). |
| **Core Framework** | **Spring Boot 3.x** | Industry standard for Java placements; handles dependency injection, configuration, and reporting web UI if needed. |
| **AI & Agent Layer** | **Spring AI (`spring-ai-bom` `2.0.1`)** | Native Spring Boot integration (`ChatClient`, `@Tool`, structured POJO output via `.entity(...)`). Keeps the whole app idiomatic Spring. |
| **Zero-Cost LLM Engine** | **Ollama (`spring-ai-starter-model-ollama`)** | **100% free, unlimited retries, offline-capable.** Runs coding models like `qwen2.5-coder:7b` locally with zero API keys or billing risk. |
| **Static Code Scanner** | **JavaParser (`3.28.2`) + `maven-model`** | Lightweight AST + Symbol Solver for inspecting imports, deprecated APIs, and `@Test` counts without regex fragility. |
| **Deterministic Refactor** | **OpenRewrite (`rewrite-migrate-java` `3.42.1`, `rewrite-spring` `6.37.1`)** | Uses Lossless Semantic Trees (LSTs) to apply exact `javax.*` → `jakarta.*` and `pom.xml` upgrades cleanly, cutting LLM workload by ~60–70%. |
| **Isolated Test Sandbox** | **`docker-java` (`3.4.0`) + `maven-invoker` (`3.3.0`)** | Prevents migrated code from polluting your host machine and lets you measure true **JDK 8 vs. JDK 21** build/test/startup metrics. |
| **Git & GitHub PRs** | **Eclipse JGit (`7.1.0`) + Spring `RestClient`** | Pure Java Git operations (`clone`, `branch`, `diff`, `commit`, `push`) + zero extra SDK bloat for calling GitHub's PR REST API. |
| **CLI & Reporting UI** | **Picocli (`4.7.7`) + Thymeleaf HTML Report** | Clean developer CLI to run migrations + generates a standalone HTML before/after report. |

### Zero-API-Cost Spring AI + Ollama Setup (`pom.xml` & `application.properties`)

Add this to your root/agents `pom.xml`:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>2.0.1</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.springframework.ai</groupId>
        <artifactId>spring-ai-starter-model-ollama</artifactId>
    </dependency>
</dependencies>
```

Configure `src/main/resources/application.properties` (use low temperature `0.1`–`0.2` so code edits are deterministic):

```properties
spring.application.name=legacy-java-modernizer
spring.ai.ollama.base-url=http://localhost:11434
spring.ai.ollama.chat.options.model=qwen2.5-coder:7b
spring.ai.ollama.chat.options.temperature=0.15
```

> **Hardware Tip:**
> * **16 GB+ RAM laptop:** Run `ollama pull qwen2.5-coder:7b` (best local Java accuracy).
> * **8 GB RAM laptop:** Run `ollama pull qwen2.5-coder:3b` (or `qwen2.5:3b`) so Ollama and Docker don't fight for memory.
> * **Shared Server Trick:** If one partner has a stronger laptop (16–32 GB RAM / GPU), run Ollama there with `OLLAMA_HOST=0.0.0.0` and point the other partner's `spring.ai.ollama.base-url` to it over LAN/Tailscale!

---

## 2. Project Structure & Shared Code Contracts

Use a **Maven Multi-Module** repository so both partners work in separate modules with zero merge conflicts:

```text
legacy-java-modernizer/
├── pom.xml                       (Parent POM: Java 21, Spring Boot 3, Spring AI BOM 2.0.1)
├── modernizer-core/              (SHARED: Java 21 records, Agent interfaces, State machine)
├── modernizer-scanner/           (PARTNER A: JavaParser AST scanner + pom.xml parser)
├── modernizer-sandbox/           (PARTNER A: docker-java runner + JUnit XML & metrics parser)
├── modernizer-refactor/          (PARTNER A: OpenRewrite runner | PARTNER B: AI repair agent)
├── modernizer-agents/            (PARTNER B: Spring AI Planner, Orchestrator loop, Reviewer)
├── modernizer-git/               (PARTNER B: JGit workspace + GitHub PR creator)
├── modernizer-cli/               (SHARED / PARTNER B: Picocli CLI + HTML Metrics Report)
└── benchmark-repos/              (PARTNER A: 3-5 curated Java 8 / Spring Boot 2 test apps)
```

### The Shared Contract (`modernizer-core`) — Write This in Week 1

Both partners code against these **exact immutable Java 21 `record`s** from Day 1. Partner B can mock Partner A's scanner/sandbox immediately, and vice versa:

```java
// 1. Output of Code Scanner (Partner A produces, Partner B consumes)
public record MigrationManifest(
    String repoPath,
    String currentJavaVersion,
    String currentSpringBootVersion,
    List<CodeIssue> issues,
    int baselineTestCount,
    Map<String, Integer> assertionsPerTestFile
) {}

public record CodeIssue(
    String filePath,
    int lineNumber,
    IssueCategory category, // JAVAX_NAMESPACE, REMOVED_JDK_API, SPRING_SECURITY_5, POM_DEPENDENCY, DEPRECATED_PROP
    String symbol,
    String description
) {}

// 2. Output of Planner (Partner B produces)
public record MigrationPlan(
    List<MigrationStep> orderedSteps
) {}

public record MigrationStep(
    int order,
    String title,
    StepStrategy strategy, // OPENREWRITE_RECIPE, AI_SEMANTIC_REFACTOR
    String targetRecipeOrPrompt,
    List<String> targetFiles
) {}

// 3. Output of Test Runner Sandbox (Partner A produces, Partner B consumes)
public record TestRunResult(
    boolean compiled,
    boolean testsPassed,
    int totalTests,
    int failedTests,
    long buildDurationMs,
    List<CompilerError> compilerErrors,
    List<TestFailure> testFailures
) {}

// 4. Output of Reviewer Guardrail (Partner B produces)
public record ReviewDecision(
    boolean approved,
    RiskLevel riskLevel, // LOW, MEDIUM, HIGH
    List<String> blockedReasons, // e.g., "Deleted 2 @Test methods in OrderServiceTest.java"
    List<String> humanReviewWarnings
) {}
```

---

## 3. Equal 2-Person Split & Consistent Mapping

The split is designed so **both people write equal amounts of core Java, learn system design, and never block each other**.

| Dimension | Partner A: **Analysis, Execution & Sandbox** | Partner B: **Agents, Guardrails & Delivery** |
| :--- | :--- | :--- |
| **Agents Owned** | **1. Code Scanner**<br>**3a. Deterministic Refactor (OpenRewrite)**<br>**4. Test Runner (Docker Sandbox)** | **2. Migration Planner**<br>**3b. AI Refactor (Spring AI + Ollama)**<br>**5. Reviewer (Safety & Anti-Cheat Gate)** |
| **Modules Owned** | `modernizer-scanner`, `modernizer-sandbox`, OpenRewrite engine in `modernizer-refactor`, `benchmark-repos` | `modernizer-agents`, AI repair engine in `modernizer-refactor`, `modernizer-git`, `modernizer-cli` |
| **Core Tech Mastered** | `JavaParser` (ASTs & Visitors), `maven-model`, `OpenRewrite`, `docker-java`, JUnit XML parsing | `Spring AI` (`ChatClient`, `@Tool`, Structured Outputs), Ollama tuning, Agent State Loops, `JGit`, GitHub API, `Picocli` |
| **Shared Ownership** | `modernizer-core` (Week 1), Integration Testing (Week 5–6), Benchmarking & Metrics Report (Week 8) | `modernizer-core` (Week 1), Integration Testing (Week 5–6), Demo & Interview Prep (Week 8) |

### How Each Partner Manages Their Side Going Forward

1. **Interface-First Development (No Waiting):**
   * In Week 2, create mock implementations (`MockCodeScanner`, `MockTestRunner`) returning hardcoded `MigrationManifest` and `TestRunResult` records in `modernizer-core`. Partner B builds the Spring AI Planner and retry loop immediately without waiting for Partner A's Docker sandbox!
2. **Git Branching Workflow:**
   * `main` is protected. Never push directly to `main`.
   * Partner A works on `feat/scanner-*`, `feat/sandbox-*`. Partner B works on `feat/planner-*`, `feat/reviewer-*`.
   * Every feature goes through a **GitHub Pull Request** reviewed by the *other* partner.
3. **One Contract Change Rule:**
   * If anyone needs to change a field in `modernizer-core`, both partners agree on it first in a quick 5-minute sync so builds never break unexpectedly.

---

## 4. Mandatory Learning Habits (So BOTH Know Everything)

To guarantee that after 2 months **Partner A can explain Spring AI & Reviewer Guardrails** and **Partner B can explain JavaParser ASTs & Docker sandboxing** in an interview:

1. **Mandatory Cross-PR Summaries:** Before approving the other person's PR, the reviewer must leave a comment summarizing *in 3 lines what the code does and 1 edge case it handles*. You cannot approve code you didn't read.
2. **Sunday 30-Minute "Teach-Back" Session:** Every Sunday evening, Partner A takes 15 minutes to walk Partner B through what they built and *how the underlying library works* (on a whiteboard/Excalidraw), then Partner B does the same.
3. **Maintain `docs/ARCHITECTURE_DECISIONS.md`:** Whenever you hit a bug or make a technical choice (e.g., *"Why we capped retries at 3"* or *"Why we used `qwen2.5-coder:7b` with temperature 0.15"*), write a 5-line entry. Before placement interviews, reading this 2-page doc refreshes 2 months of deep engineering reasoning.
4. **Week 8 Role-Swap Mock Interview:** Partner A presents Partner B's modules (Spring AI Agents + Reviewer) and Partner B presents Partner A's modules (AST Scanner + Docker Sandbox). Any gap you stumble on gets fixed in Week 8.

---

## 5. Complete 2-Month (8-Week) Roadmap & Implementation Manual

*(Assumes ~12–15 hours/week per person alongside college/DSA prep.)*

### Week 1: Understand the Domain Manually & Set Up the Repo

> **Core Rule:** You cannot automate a migration you have never done manually.

* **Study Material:**
  * Read: [Spring Boot 3.0 Migration Guide (GitHub Wiki)](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-3.0-Migration-Guide)
  * Read: [Oracle JDK 21 Migration Guide](https://docs.oracle.com/en/java/javase/21/migrate/getting-started.html)
  * Read: [Spring Boot Reference: Upgrading](https://docs.spring.io/spring-boot/reference/upgrading.html)
* **Both Partners Together:**
  1. Build or clone a tiny 5-class Java 8 / Spring Boot 2.x Employee CRUD app with Spring Data JPA + Spring Security 5 + JUnit tests.
  2. **Manually** upgrade it to Java 21 + Spring Boot 3.x by hand. Document every single error you hit (`javax` → `jakarta`, `WebSecurityConfigurerAdapter` removal, Hibernate 6 changes, `pom.xml` updates).
  3. Initialize the multi-module Maven repo (`modernizer-core` + empty submodules) on GitHub with Java 21, Spring AI BOM `2.0.1`, and the shared `record` classes from Section 2.
* **Week 1 Checkpoint:** Both partners have experienced a real manual migration and have a green `mvn clean compile` on the multi-module skeleton.

---

### Week 2: Core Library Deep-Dives (Toy Prototypes)

* **Partner A Focus — ASTs (`JavaParser`) & Docker:**
  * **Study:** *JavaParser: Visited* (Chapters 1–4 on [Leanpub](https://leanpub.com/javaparservisited)) + [JavaParser Official Docs](https://javaparser.org/) + Docker CLI basics (`docker run -v ... eclipse-temurin:21-jdk mvn test`).
  * **Build:** A standalone toy main class that parses 1 `.java` file using `StaticJavaParser.parse(...)` and prints all `javax.*` imports and `@Test` method names using a `VoidVisitorAdapter`.
* **Partner B Focus — `Spring AI + Ollama` & `JGit`:**
  * **Study:** [Spring AI Reference Docs](https://docs.spring.io/spring-ai/reference/) (`ChatClient`, Ollama Chat Model, Structured Output `.entity()`, `@Tool` calling) + [Eclipse JGit Docs](https://www.eclipse.org/jgit/).
  * **Build:** Install Ollama locally (`ollama pull qwen2.5-coder:7b` or `3b`), build a standalone Spring Boot 3 app using `spring-ai-starter-model-ollama` that sends a broken Java snippet to `ChatClient` and deserializes the fix into a Java `record`, plus a tiny `JGit` script that creates a branch and prints `git diff`.
* **Week 2 Checkpoint:** Both partners demo their toy prototypes in Sunday Teach-Back and commit `MockCodeScanner` + `MockTestRunner` to `modernizer-core`.

---

### Week 3: Build the Code Scanner & Docker Test Sandbox

* **Partner A (`modernizer-scanner`):**
  * **How to Code:**
    1. Use `MavenXpp3Reader` (`org.apache.maven:maven-model`) to parse `pom.xml` and extract `<java.version>` and `<spring-boot-starter-parent>` version.
    2. Walk `src/main/java` and `src/test/java` with `JavaParser` + `VoidVisitorAdapter`:
       * Detect `ImportDeclaration` starting with `javax.persistence`, `javax.servlet`, `javax.validation`.
       * Detect `ClassOrInterfaceType` extending `WebSecurityConfigurerAdapter` or deprecated Spring Security classes.
       * Detect removed JDK 8 APIs (`sun.misc.BASE64Encoder`, `javax.xml.bind.*`).
       * Count `@Test` annotations and `assert*` method calls per test file (for the Reviewer's anti-cheat baseline!).
    3. Emit a `MigrationManifest` record.
* **Partner A (`modernizer-sandbox` — Part 1):**
  * Set up `docker-java` (`docker-java-core` + `docker-java-transport-okhttp`) to pull `eclipse-temurin:8-jdk` and `eclipse-temurin:21-jdk`.
* **Partner B (`modernizer-agents` — Planner + State Loop Skeleton):**
  * **How to Code:**
    1. Build **Migration Planner** using Spring AI `ChatClient` + Ollama: feed `MigrationManifest` (JSON) and use `.entity(MigrationPlan.class)` (with fallback JSON extraction in case a small local model wraps JSON in markdown fences!) to get a dependency-ordered list of `MigrationStep`s.
    2. Build the core **Orchestrator State Machine** (`MigrationOrchestratorService`) in plain Java using `MockCodeScanner` and `MockTestRunner` first:
       `SCAN → BASELINE_TEST → PLAN → DETERMINISTIC_REFACTOR → TEST_LOOP (max 3-4 retries) → REVIEW → PR`.
* **Week 3 Checkpoint:** Partner A scans real legacy repos into JSON `MigrationManifest`; Partner B runs the full orchestrator state machine end-to-end against mocks using local Ollama.

---

### Week 4: Deterministic Refactoring (`OpenRewrite`) & Sandbox Verification

* **Partner A (`modernizer-refactor` deterministic + `modernizer-sandbox` Part 2):**
  * **Study:** [OpenRewrite Docs — Running Recipes](https://docs.openrewrite.org/) + [Apache Maven Invoker](https://maven.apache.org/shared/maven-invoker/).
  * **How to Code:**
    1. Inside `modernizer-sandbox`, mount the target repo directory into an `eclipse-temurin:21-jdk` container (plus mount your local `~/.m2/repository` volume so Maven doesn't re-download dependencies every run!).
    2. Run `mvn test -B` inside the container, capture exit code + logs, parse `target/surefire-reports/TEST-*.xml` with Java's built-in `DocumentBuilderFactory` (DOM XML parser) and regex-parse `[ERROR] /path/File.java:[line,col] ...` into `List<CompilerError>`.
    3. Integrate OpenRewrite (`org.openrewrite.java.migrate.UpgradeToJava21`, `org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4`) via `maven-invoker` (`mvn -U org.openrewrite.maven:rewrite-maven-plugin:run ...`). *(Running OpenRewrite on the target repo via Maven Invoker avoids classpath collisions with your own Spring Boot app!)*
* **Partner B (`modernizer-git` + AI Refactor Prompt Engineering):**
  * **How to Code:**
    1. Build `GitWorkspaceService` with **JGit**: clone repo to temp workspace, create branch `ai-modernize/java21-sb3`, stage/commit per phase, generate unified `git diff` using `DiffFormatter`.
    2. Build `AiRefactorAgent` using Spring AI (`ChatClient` + Ollama): keep prompts tight and focused for local 7B/3B models by passing **only**:
       * The single failing `.java` file
       * The exact `CompilerError` / `TestFailure` lines
       * A short Spring Boot 3 migration cheat-sheet snippet (e.g., `WebSecurityConfigurerAdapter` → `SecurityFilterChain` bean pattern)
       * Outputting `CodePatch(String filePath, String updatedFullFileContent, String explanation)`.
* **Week 4 Checkpoint:** **Integration Milestone!** Replace Partner B's mocks with Partner A's real Scanner, OpenRewrite step, and Docker Test Runner. Test on your tiny Week 1 app!

---

### Week 5: The Self-Healing Loop (`AI Refactor ⇄ Test Runner`)

* **Both Partners Together — Connecting & Hardening the Loop:**
  * **Partner A:** Build a **Curated Benchmark Suite** (`benchmark-repos/`) with 4 varied repos:
    1. Tiny CRUD app (Java 8 + SB 2.5 + `javax.persistence`)
    2. App with **Spring Security 5** (`WebSecurityConfigurerAdapter` + `antMatchers`)
    3. App with **Removed JDK 8 APIs + JUnit 4** (`sun.misc` / `javax.xml.bind` / `@RunWith`)
    4. Real open-source legacy repo (e.g., an old commit/tag of **Spring PetClinic**).
  * **Partner B:** Implement the bounded **Self-Healing Repair Loop**:
    * After OpenRewrite runs, invoke `DockerTestRunner` (JDK 21).
    * If `compiled == false` or `testsPassed == false`, extract the top failing files + exact compiler/test errors, call `AiRefactorAgent` (Ollama), apply patch, and re-run `DockerTestRunner`.
    * **Loop termination rules (crucial!):**
      * Max 3–4 iterations (since Ollama is \$0 cost, you can iterate freely during testing, but cap loops so it doesn't spin endlessly).
      * Track `(errorCount, failedTestCount)` per iteration—if error count *increases* for 2 consecutive tries, roll back via `JGit` to the previous commit and mark that step as `NEEDS_HUMAN_REVIEW`.
* **Week 5 Checkpoint:** Your system automatically fixes a broken Spring Security 5 config or compiler error through the `AI Refactor ⇄ Docker Test Runner` loop with zero API cost.

---

### Week 6: Reviewer Agent & Anti-Cheating Guardrails

* **Partner B (`ReviewerAgent`) + Partner A (`AstIntegrityChecker`):**
  * Why this week matters most for interviews: **Small local models and LLMs alike sometimes "cheat" by deleting failing `@Test` methods or weakening `assertEquals` to make tests pass.**
  * **Partner A builds `AstIntegrityChecker` (in `modernizer-scanner`):**
    * Runs `JavaParser` on `src/test/java` *after* migration and compares against `MigrationManifest.baselineTestCount` and `assertionsPerTestFile`.
    * Flags any deleted `@Test`, `@Disabled`/`@Ignore` added by the AI, or drop in assertion count.
  * **Partner B builds `ReviewerAgent` (Hybrid Deterministic + Spring AI):**
    1. **Hard Deterministic Rules (Code, not LLM):**
       * If any `@Test` was removed/disabled or assertions dropped → **REJECT** immediately (`RiskLevel.HIGH`).
       * If `git diff` modified files outside the `MigrationPlan` scope unexpectedly → **FLAG**.
    2. **LLM Semantic Review (Spring AI + Ollama):**
       * Feed the `git diff` of security/config/persistence files to `ChatClient` asking for behavioral regressions (e.g., `permitAll()` accidentally opened an authenticated route).
    3. Output `ReviewDecision` (Approved vs Rejected + Risk Score + human-readable explanation).
* **Week 6 Checkpoint:** Intentionally inject a bad patch that tries to delete a failing test; watch your **Reviewer Agent** catch and block it automatically!

---

### Week 7: CLI, GitHub PR Automation & Metrics Report

* **Partner B (`modernizer-cli` + GitHub PR Creator):**
  * **How to Code:**
    1. Build a clean **Picocli** CLI:
       `java -jar modernizer.jar upgrade --repo <url-or-path> --open-pr --max-retries 4`
    2. Build `GitHubPrService` using Spring `RestClient` (`POST /repos/{owner}/{repo}/pulls`) that pushes the `JGit` branch and opens a formatted PR containing:
       * Summary of OpenRewrite recipes applied vs Ollama AI repairs
       * Reviewer `RiskLevel` & any flagged warnings
       * Before vs After metrics table.
* **Partner A (`MetricsCollector` + Thymeleaf HTML Report):**
  * **How to Code:**
    1. Measure **Before (JDK 8 Docker)** vs **After (JDK 21 Docker)**:
       * Compilation errors (`N → 0`)
       * Test pass rate (`X/Y → X/Y`)
       * App startup time / Maven build time
       * Local LLM metrics (total Ollama tokens processed & inference time from Spring AI `ChatResponse.getMetadata().getUsage()`, cost = `\$0.00`).
    2. Generate a clean, standalone **`migration-report.html`** using **Thymeleaf** showing tables and color-coded risk badges.
* **Week 7 Checkpoint:** Run one CLI command on a legacy GitHub repo → watch it open a real GitHub Pull Request + generate `migration-report.html`.

---

### Week 8: Benchmarking, Documentation & Interview Defense

* **Both Partners Together:**
  1. **Run an Ablation Experiment** across your 4 benchmark repos and record real numbers in a table:
     * *Mode 1: OpenRewrite Only* (where does it fail?)
     * *Mode 2: Local Ollama LLM Only* (higher latency, more hallucinations)
     * *Mode 3: Your Hybrid Pipeline (OpenRewrite + Spring AI Repair Loop + Reviewer)*
  2. **Polish GitHub Repo:** Architecture diagram, clear `README.md`, `docs/ARCHITECTURE_DECISIONS.md`, and a **2-minute screen-recorded demo video**.
  3. **Role-Swap Mock Interview (2 Hours):**
     * Partner A gets grilled on Spring AI, Ollama prompt design, Agent Loops, Reviewer Guardrails, JGit.
     * Partner B gets grilled on JavaParser ASTs, OpenRewrite LSTs, Docker sandboxing, Surefire XML parsing.

---

## 6. Curated Study Material (Mapped by Topic)

| Topic | Exact Resource to Study | When to Read |
| :--- | :--- | :--- |
| **Java 8 → 21 & SB 2 → 3** | [Spring Boot 3.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-3.0-Migration-Guide) & [Oracle JDK 21 Migration Guide](https://docs.oracle.com/en/java/javase/21/migrate/getting-started.html) | Week 1 |
| **ASTs & `JavaParser`** | [*JavaParser: Visited* (Free/Leanpub eBook)](https://leanpub.com/javaparservisited) + [javaparser.org](https://javaparser.org/) | Week 2–3 |
| **OpenRewrite** | [OpenRewrite Docs & Recipe Catalog](https://docs.openrewrite.org/) (`UpgradeToJava21`, `UpgradeSpringBoot_3_x`) | Week 3–4 |
| **Spring AI + Ollama** | [Spring AI Official Reference](https://docs.spring.io/spring-ai/reference/) (`ChatClient`, Ollama Chat, Structured Output, `@Tool`) | Week 2 & 5 |
| **Docker & `docker-java`** | [docker-java GitHub & Wiki](https://github.com/docker-java/docker-java) + Docker Volumes & `eclipse-temurin` images | Week 2–4 |
| **Git & CLI in Java** | [Eclipse JGit User Guide](https://www.eclipse.org/jgit/) + [Picocli Quick Start](https://picocli.info/) | Week 2 & 7 |

---

## 7. Common Problems You WILL Hit (And How to Tackle Them)

| Problem | Why It Happens | How to Tackle It |
| :--- | :--- | :--- |
| **1. Local Ollama struggles to return valid JSON for `.entity(...)`** | Smaller 3B–7B local models sometimes wrap JSON in markdown fences (e.g., ```` ```json ... ``` ````) or miss a bracket. | Enable Ollama's JSON format option (`spring.ai.ollama.chat.options.format=json`) and add a small Java sanitizer that strips markdown code fences before Jackson deserialization + retries once on parse error. |
| **2. RAM spike when running Docker + Ollama together** | An 8 GB laptop running Docker Desktop + a 7B model will swap to disk and crawl. | Use `qwen2.5-coder:3b` on 8 GB laptops, close heavy browsers, OR host Ollama on the partner's stronger machine (`OLLAMA_HOST=0.0.0.0`) and connect over LAN. |
| **3. Docker Maven builds take 5 minutes every retry** | Each fresh container has an empty `~/.m2` cache and re-downloads hundreds of JARs. | Mount a persistent host `.m2` cache volume (e.g., `-v C:/Users/you/.m2:/root/.m2`) into the Docker container. Builds drop from 5 min to ~15 seconds. |
| **4. LLM "fixes" failing tests by deleting them** | When stuck on a hard compile error in a test, models often remove `@Test` or replace assertions with `assertTrue(true)`. | Your `AstIntegrityChecker` in Week 6 compares `@Test` and assertion counts before vs after and hard-rejects the patch. |
| **5. OpenRewrite fails inside your own Spring Boot app** | Running OpenRewrite's LST engine in-process conflicts with your own app's Spring/Jackson classpath. | Run OpenRewrite as a `maven-invoker` call against the *target* repo (`mvn org.openrewrite.maven:rewrite-maven-plugin:run`) so it runs in the target project's isolated Maven process. |
| **6. `docker-java` connection issues on Windows** | Windows Docker Desktop uses `npipe:////./pipe/docker_engine` or TCP instead of `/var/run/docker.sock`. | Configure `DefaultDockerClientConfig` to read `DOCKER_HOST` from env (or expose Docker daemon on `tcp://localhost:2375` locally, or fallback cleanly to `ProcessBuilder("docker", ...)`). |
| **7. Both partners only know their own half** | Dividing work leads to siloed knowledge before placements. | Enforce **Cross-PR Reviews**, **Sunday 30-min Teach-Backs**, and the **Week 8 Role-Swap Mock Interview**. |

---

## 8. Week 8 "Placement-Ready" Verification Checklist

Before putting this on your resume, **both** of you should be able to answer these 6 questions without looking at notes:
1. *Why use `JavaParser` + `OpenRewrite` instead of regex or pure LLM prompts?* (AST/LST precision, lower latency/tokens, deterministic safety.)
2. *What actually breaks when moving from Java 8 + Spring Boot 2 to Java 21 + Spring Boot 3?* (`javax` → `jakarta`, `WebSecurityConfigurerAdapter` removal, Hibernate 6, removed JDK 8 APIs, trailing slash matching.)
3. *Why run `mvn test` in Docker instead of `ProcessBuilder` on your host?* (JDK 8 vs 21 isolation, untrusted generated code safety, clean reproducible benchmarks.)
4. *How do you make smaller/free local models (`Ollama`) reliable in an agent pipeline?* (Deterministic OpenRewrite handles 60–70% of mechanical edits first; tight single-file error prompts; JSON mode + low temperature `0.15`; AST test-integrity guardrails + `JGit` rollback.)
5. *What did your ablation benchmark show?* (Exact numbers comparing OpenRewrite-only vs Ollama-only vs Hybrid across your 4 repos.)
6. *Where does your system still fail?* (Honest engineering limits: reflection-heavy legacy code, proprietary internal dependencies, or complex integration tests requiring external DBs.)
