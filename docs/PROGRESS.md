# Project Progress & Week-by-Week Handoff Ledger

> **Rule:** Update this file at every milestone and before closing a weekly conversation. Every new week's conversation MUST read this file first so completed work is never repeated and scope stays locked to the active week.

## Current State
- **Active Week:** Week 1 — *Understand the Domain Manually & Set Up the Repo*
- **Current Step:** Days 1–3 complete; **Day 4 (Maven Multi-Module Skeleton)** is next
- **Partner Role:** Partner A (`modernizer-scanner`, `modernizer-sandbox`, OpenRewrite in `modernizer-refactor`, `benchmark-repos`)

---

## Week 1 Status (`In Progress`)

### Completed
- **Day 1 — Baseline Legacy App:** Created `benchmark-repos/legacy-employee-crud/` (5-class Java 8 / Spring Boot `2.7.18` CRUD app with JPA, Spring Security 5 `WebSecurityConfigurerAdapter`, `javax.*`, and 5 JUnit 4 tests including `deleteEmployeeRemovesRecordAndReturnsNoContent`). Keep this directory **unmodified** as Benchmark #1 for Weeks 4–5.
- **Day 2 — Manual Migration Part 1:** Created `manual-migration-lab/`, upgraded `pom.xml` to Java 21 + Spring Boot `3.4.1`, migrated `javax.persistence.*`, `javax.validation.*`, and `javax.servlet.*` to `jakarta.*`, and started `docs/WEEK1_BREAKING_ERRORS.md`.
- **Day 3 — Manual Migration Part 2:** Migrated `SecurityConfig.java` to Spring Security 6 (`SecurityFilterChain` + `UserDetailsService` Lambda DSL), migrated `EmployeeControllerTest.java` to JUnit 5 Jupiter, removed `junit-vintage-engine`, updated `docs/WEEK1_BREAKING_ERRORS.md`, and verified `mvn clean test` passes (5/5 tests).
- **Workspace Continuity & Git Setup:** Created `RULES.md`, `AGENTS.md` (auto-loads `RULES.md` + boot protocol), `.gitignore`, `docs/PROGRESS.md`, and `.agents/skills/weekly-build-learn/SKILL.md`.

### Remaining in Week 1
- **Day 4:** Create Maven multi-module skeleton (`pom.xml`, `modernizer-core`, `modernizer-scanner`, `modernizer-sandbox`, `modernizer-refactor`, `modernizer-agents`, `modernizer-git`, `modernizer-cli`) + `docs/ARCHITECTURE_DECISIONS.md`.
- **Day 5:** Implement `modernizer-core` shared Java 21 `record`s, enums, and core agent interfaces; verify `mvn clean compile` passes on the full reactor build; complete Week 1 assessment & closeout.

---

## Upcoming Week Scope (Locked Until Week 1 Closes)
- **Week 2:** Do not start until Week 1 checkpoint (`mvn clean compile` on multi-module skeleton) is verified and logged here.
