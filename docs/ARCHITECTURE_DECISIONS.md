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
