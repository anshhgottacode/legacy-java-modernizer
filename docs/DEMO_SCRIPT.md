# 2-Minute Screen-Recorded Demo Script

> **Goal:** Show a recruiter or interviewer the real working pipeline, real ablation evidence, real GitHub PR, and real HTML report in **under 120 seconds** — no waiting on 10-minute Docker builds during recording.

## Prep (Before Pressing Record)
Open these 4 tabs/windows side by side:
1. **Terminal** in `C:\Users\anshs\OneDrive\Desktop\JavaModernizer` (font size bumped up so it's readable).
2. **Browser Tab 1:** [`docs/reports/spring-petclinic-hybrid-report.html`](reports/spring-petclinic-hybrid-report.html)
3. **Browser Tab 2:** https://github.com/anshhgottacode/petclinic-modernizer-demo/pull/1 (`Files changed` tab ready)
4. **Browser Tab 3:** GitHub `README.md` scrolled to the Mermaid architecture diagram + ablation table.

---

## Timeline (120 Seconds)

| Time | On Screen | Narration / Talking Points |
|---|---|---|
| **0:00 – 0:20** | `README.md` architecture diagram | *"Manual Java 8 + Spring Boot 2 to Java 21 + Boot 3 upgrades break on `javax → jakarta`, removed Spring Security 5 APIs, and removed JDK 8 APIs. Pure OpenRewrite misses semantic bugs, and pure local LLMs hallucinate or stall on large files. Legacy Java Modernizer combines both in one locally runnable, zero-API-cost pipeline."* |
| **0:20 – 0:40** | Terminal: run `java -jar modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar upgrade --help` (quick, offline) | *"It ships as a single Picocli fat JAR with 7 modular Maven projects, Docker-isolated JDK 8 and JDK 21 builds, out-of-process OpenRewrite via `maven-invoker`, Spring AI + local Ollama `qwen2.5-coder:7b`, JGit rollback, and a 3-layer fail-closed reviewer — all toggled cleanly with `--mode hybrid`, `openrewrite-only`, or `llm-only`."* |
| **0:40 – 1:10** | Browser Tab 2: PR #1 (`Files changed`) | *"Here is a real PR against Spring PetClinic `2.7.3` (`52` scanned issues). OpenRewrite upgraded `pom.xml`, `javax.* → jakarta.*`, and even bumped GitHub Actions from JDK 11 to 21. In Docker, all `41/41` tests passed — preserving the pre-existing `@Disabled CrashControllerTests` via our `AstIntegrityChecker` — and Maven build time dropped from `230.39 s` to `132.58 s` (42% faster)."* |
| **1:10 – 1:35** | Browser Tab 1: `migration-report.html` | *"Every run generates a standalone offline Thymeleaf report with KPI cards, before-vs-after metrics, OpenRewrite vs AI steps, repair-loop telemetry, and real Spring AI `ChatResponse` token/latency tracking. This full PetClinic upgrade used just `2` Ollama calls — `4,292` tokens, `70` seconds of inference, and **`$0.00`** API cost."* |
| **1:35 – 2:00** | Browser Tab 3: 4×3 Ablation Table | *"Across 4 benchmark repos and 3 modes: OpenRewrite-only failed `3/4` repos (two compiled yet crashed `100%` of tests at runtime), and Ollama-only stalled `26+` minutes on PetClinic's `376`-line `pom.xml` while Hybrid completed `41/41` in 2 LLM calls and cut tokens `23–25%` with up to `2.6×` faster inference on the smaller repos. Everything is backed by 20 ADRs and 140+ offline tests."* |

---

## Recording Tips
- Record at **1080p**, hide browser bookmarks bar, zoom browser to `110–125%`.
- Don't narrate file paths literally — highlight the numbers (`41/41`, `42% faster`, `2 calls / 4,292 tokens / $0.00`, `2.6× faster LLM inference`).
- Upload as an unlisted YouTube/Loom video and paste the link at the top of `README.md` once recorded!
