# Project Progress & Week-by-Week Handoff Ledger

> **Rule:** Update this file at every milestone and before closing a weekly conversation. Every new week's conversation MUST read this file first so completed work is never repeated and scope stays locked to the active week.

## Current State
- **Last Completed Week:** Week 1 — *Understand the Domain Manually & Set Up the Repo* (**Complete**)
- **Next Active Week:** **Week 2** — *Core Library Deep-Dives (Toy Prototypes)*
- **Team Split:** Partner A (`scanner`, `sandbox`, OpenRewrite, `benchmark-repos`) | Partner B (`agents`, AI repair, `git`, `cli`)

---

## Week 1 Status (`Complete` — Verified)

### Completed & Verified
- **Day 1 — Baseline Legacy App:** Created `benchmark-repos/legacy-employee-crud/` (5-class Java 8 / Spring Boot `2.7.18` CRUD app with JPA, Spring Security 5 `WebSecurityConfigurerAdapter`, `javax.*`, and 5 JUnit 4 tests including `deleteEmployeeRemovesRecordAndReturnsNoContent`). Keep this directory **unmodified** as Benchmark #1 for Weeks 4–5.
- **Days 2–3 — Manual Migration & Error Log:** Created `manual-migration-lab/` (saved on Git branch `week1/manual-migration`), upgraded to Java 21 + Spring Boot `3.4.1`, migrated `javax.*` → `jakarta.*`, migrated `SecurityConfig` to Spring Security 6 (`SecurityFilterChain` + `UserDetailsService`), migrated tests to JUnit 5 Jupiter (`5/5` passing), and documented all breaking errors in `docs/WEEK1_BREAKING_ERRORS.md`.
- **Day 4 — Maven Multi-Module Skeleton:** Created root `pom.xml` (`com.modernizer:legacy-java-modernizer:0.1.0-SNAPSHOT`, Java 21, `spring-boot-starter-parent:3.4.1`, `spring-ai-bom:2.0.1`) and 7 submodule POMs (`modernizer-core`, `modernizer-scanner`, `modernizer-sandbox`, `modernizer-refactor`, `modernizer-git`, `modernizer-agents`, `modernizer-cli`). Verified reactor build (`8/8 SUCCESS`).
- **Day 5 — `modernizer-core` Shared Contracts:** Implemented 11 types in `com.modernizer.core.model` (`MigrationManifest`, `CodeIssue`, `IssueCategory`, `MigrationPlan`, `MigrationStep`, `StepStrategy`, `TestRunResult`, `CompilerError`, `TestFailure`, `ReviewDecision`, `RiskLevel`) with defensive immutable compact constructors, plus `CoreContractsTest` (`3/3` tests passing, full reactor `mvn clean test` `8/8 SUCCESS`).
- **Workspace Continuity & Governance:** Created `RULES.md`, `AGENTS.md`, `.gitignore`, `docs/PROGRESS.md`, `docs/ARCHITECTURE_DECISIONS.md` (`ADR-001` to `ADR-003`), and `.agents/skills/weekly-build-learn/SKILL.md`.

---

## Next Week Entry Scope: Week 2 (Do Not Re-Do Week 1)
- **Partner A Focus:**
  - Study *JavaParser: Visited* (Ch 1–4) and Docker CLI basics (`eclipse-temurin:21-jdk`).
  - Build a toy `JavaParser` prototype (`StaticJavaParser.parse(...)` + `VoidVisitorAdapter`) printing `javax.*` imports and `@Test` method names from a `.java` file (can test directly against `benchmark-repos/legacy-employee-crud/`).
- **Partner B Focus:**
  - Review `docs/WEEK1_BREAKING_ERRORS.md` and `week1/manual-migration` diff to see the exact Spring Boot 3 / Java 21 migration breaks firsthand.
  - Study Spring AI (`ChatClient`, Ollama, `.entity()`) + Eclipse JGit docs; install Ollama (`qwen2.5-coder:7b` or `3b`).
  - Build a tiny Spring Boot 3 prototype fixing a broken snippet into a Java `record` via `spring-ai-starter-model-ollama`, plus a tiny `JGit` branch/diff test.
- **Shared Week 2 Checkpoint:**
  - Sunday 30-min Teach-Back demo of both prototypes.
  - Define scanner/runner interfaces and commit `MockCodeScanner` & `MockTestRunner` to `modernizer-core`.
