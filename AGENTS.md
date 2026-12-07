@[Project Rules](RULES.md)

## Workspace Continuity Protocol

- **Project & Team Split:** `Legacy Java Modernizer` — 2-partner build (**Partner A:** `modernizer-scanner`, `modernizer-sandbox`, OpenRewrite in `modernizer-refactor`, `benchmark-repos`; **Partner B:** `modernizer-agents`, AI repair in `modernizer-refactor`, `modernizer-git`, `modernizer-cli`).
- **Source of Truth:** `legacy_java_modernizer_manual.md` (roadmap & architecture) and `RULES.md` (coding guidelines).
- **On Every New Conversation / Week Start:**
  1. Identify the active partner (**Partner A** or **Partner B** — ask if not stated) and scope work to their owned modules plus shared milestones.
  2. Read `docs/PROGRESS.md` and `docs/ARCHITECTURE_DECISIONS.md` (if present) before taking action.
  3. Read **only** the active week's section in `legacy_java_modernizer_manual.md` and verify existing files on disk—never re-implement completed tasks or jump ahead to future weeks.
  4. Activate the `weekly-build-learn` skill (`.agents/skills/weekly-build-learn/SKILL.md`) for Build+Learn teaching, week-start scoping, and week-close handoffs.

