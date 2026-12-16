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
