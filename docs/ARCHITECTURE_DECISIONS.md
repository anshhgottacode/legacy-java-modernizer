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
