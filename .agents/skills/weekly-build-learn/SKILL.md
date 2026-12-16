---
name: weekly-build-learn
description: >-
  Manages weekly continuity and the Build+Learn mentoring workflow for Legacy Java Modernizer.
  Use when starting a new week, running daily Teach-Implement-Test-Check sessions, or closing
  out a completed week before starting a fresh conversation.
---

# Weekly Build & Learn Runbook

## 1. Week-Start Protocol (Run at Start of Every New Week / Chat)

1. Read `docs/PROGRESS.md` and `docs/ARCHITECTURE_DECISIONS.md` (if present).
2. Read **only** the active week's section (and Section 2 contracts if needed) in `legacy_java_modernizer_manual.md`.
3. Inspect existing `pom.xml` files and implemented source files on disk to verify actual state—never rely on assumptions.
4. Present before writing any code:
   - Active partner role (**Partner A** or **Partner B**) and which modules they own for this week.
   - What is **already completed** from prior weeks (so nothing is duplicated).
   - Exact **Week N objectives** and strict out-of-scope boundaries (do not implement Week N+1 early).
   - Technologies, core concepts to learn, task dependencies, and a realistic daily plan.
5. Wait for user confirmation before starting Day 1 of the week.

## 2. Daily Build + Learn Cycle

Structure each active day with:
1. **Today's objectives** & **Topics to learn**
2. **STEP A — Teach:** What we are building, why we need it, internal mechanics, architecture fit, real-world pitfalls, and interview angles.
3. **STEP B — Implement:** State a brief `Step -> verify` plan first (`RULES.md`), keep changes minimal and surgical, and walk through important files/methods.
4. **STEP C — Test:** Run or provide exact verification commands (`mvn test`, `mvn clean compile`), explain what is verified, and never claim a pass without observed output.
5. **STEP D — Check Understanding & Revision:** Ask 3–5 targeted questions, give a small practical exercise, and summarize key takeaways.

## 3. Week-Close Protocol (Run Before Starting Next Week's Chat)

1. Verify the week's final checkpoint command passes cleanly (e.g., `mvn clean compile` / `mvn clean test`).
2. Update `docs/PROGRESS.md`:
   - Mark the current week `Complete` with exact files/modules built, test results, and Git branch/PR status.
   - Set the next week's entry scope for both **Partner A** and **Partner B**, plus any shared interface/handoff notes.
3. Update `docs/ARCHITECTURE_DECISIONS.md` with key trade-offs made during the week.
4. Deliver the End-of-Week Review:
   - Summary of implementations, technologies/concepts learned, file responsibilities, Git milestones, test results/known issues, knowledge assessment, practical exercises, interview questions, and topics to revise.
5. Include a **Step-by-Step Git Commit, PR & Parallel-Merge Guide** tailored to the active partner (`Partner A` or `Partner B`):
   - Explicit `git status` check and surgical `git add <paths>` commands (never blindly staging unrelated/dirty files) with commented logical commits.
   - Rebase/sync with `origin/main` when the other partner has merged in parallel (`git fetch origin` -> `git rebase origin/main` -> re-run `mvn clean test` -> `git push -u origin <branch>`).
   - How to open the GitHub Pull Request into `main` (title, summary, test evidence, and reminder of the mandatory 3-line cross-PR review summary from the other partner).
   - How to merge cleanly (Squash & Merge on GitHub once approved, then `git checkout main && git pull origin main` and delete the merged feature branch) before starting a **fresh conversation** and saying `"Start Week <N+1>"`.
