# Web deployment and demonstration

This is a static React/TypeScript/Vite site plus a separate Spring Boot API wrapping the original CLI. Archive mode requires no live runner; live mode can run locally without Azure. The previous migration results are historical measurements, not live claims. The frontend includes the original PetClinic report with its private workspace label removed.

## Local smoke test (Windows)

JDK 21, Maven 3.9+, Node 22, Docker Desktop and Ollama are required. First start Docker and Ollama and pull the original model:

```powershell
ollama pull qwen2.5-coder:7b
docker pull maven:3.9-eclipse-temurin-8
docker pull maven:3.9-eclipse-temurin-21
mvn -B -pl modernizer-web test
mvn -B -DskipTests package
```

In terminal 1, from the repository root:

```powershell
.\deploy\start-local.ps1
```

Enter distinct 64-character lowercase hexadecimal owner and co-admin credentials when prompted (see the authorization section below). Leave the co-admin key blank to disable delegation. The runner starts closed. In terminal 2:

```powershell
cd frontend
npm ci
npm run dev
```

Open http://127.0.0.1:5173. Explore the archived results. Use the private admin client below to open a window and issue a grant. Select Workbench → Live execution; use /api, check the runner connection, choose the exact approved repository, strategy and retry count, and paste the single-use guest key (never an administrator credential). The original CLI runs asynchronously. Job output refreshes every 1.8 seconds via authenticated REST polling (not SSE); the actual report is downloadable after completion if generated. A failed migration is reported honestly. The health check verifies CLI configuration and an open owner window, not Docker or Ollama availability.

The web API accepts the four vendored benchmark IDs and, when explicitly enabled, a pinned compatible public GitHub repository. It does not accept arbitrary hosts, commands or uploaded code. The CLI is invoked without --open-pr or a GitHub token. Original GitHub PR functionality remains available from the CLI. Run the service only on a dedicated VM or trusted development machine: Maven plugins and Docker are privileged execution surfaces. Never expose Docker or Ollama ports publicly.

## Phase 2 — Private demonstration authorization

Generate **two distinct** random keys privately on your computer. For example, in Windows PowerShell 5.1 or newer:

```powershell
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    1..2 | ForEach-Object {
        $bytes = New-Object byte[] 32
        $rng.GetBytes($bytes)
        [BitConverter]::ToString($bytes).Replace("-", "").ToLowerInvariant()
    }
} finally { $rng.Dispose() }
```

Store these two administrator credentials securely; share only the co-admin credential with the co-author, not with guests. Do not paste credentials into chat, issue descriptions, the website, or shell command arguments. Start the local API with the two credentials. There is no fallback to the old reusable MODERNIZER_TOKEN.

From the repository root in a separate PowerShell terminal, run the private admin helper. Each command prompts for the administrator credential and validates the runner URL.

```powershell
# Owner: 150-minute execution window, total four accepted migrations
.\deploy\demo-admin.ps1 -Action Open -Minutes 150 -MaxRuns 4

# Owner: reserve three of those four runs for the co-admin, for 120 minutes
.\deploy\demo-admin.ps1 -Action Delegate -Minutes 120 -MaxRuns 3

# Either administrator (within their remaining quota): issue an exact one-run grant
.\deploy\demo-admin.ps1 -Action Issue -Repository spring-petclinic -Mode hybrid -MaxRetries 3

# Either administrator: see state and authorization audit (co-admin sees own events)
.\deploy\demo-admin.ps1 -Action State
.\deploy\demo-admin.ps1 -Action Audit

# Owner: stop new starts and invalidate outstanding grants
.\deploy\demo-admin.ps1 -Action Disable
```

Grant responses contain a grantId, token, expiresAt and approved request. Share the token securely together with the approved configuration. The co-admin can issue grants using her credential without owner involvement until the delegated expiry/quota. An administrator can revoke unused grants they issued with -Action Revoke -GrantId <grant-id>; the owner can revoke any grant. The owner can revoke all co-admin delegation with -Action RevokeDelegation. For a future HTTPS runner use -ApiUrl https://TRUSTED-HOST/api. Do not bypass certificate checks or use an untrusted runner address.

- Global and delegated limits count successfully accepted jobs, even if the migration later fails. Outstanding grants reserve slots; revocation/expiry releases unspent reservations. The owner cannot spend the co-admin's reserved allowance unless it expires or is revoked.
- Tokens expire at the earliest of 15 minutes, owner-window end and (if applicable) delegated-window end. The guest must redeem before that deadline; each accepted run has a separate 2-hour job read token, kept only in browser memory. Reloading the page loses it. Jobs can continue up to the existing 45-minute timeout after a window expires or the owner disables execution.
- Admin responses and job credentials are not cached. The API keeps digests, outstanding grants and 500 recent audit events in memory; logs record authorization events and job completion IDs without keys. Job/read history is limited to 12 jobs. A restart closes access and loses in-memory history. Rotate/revoke the co-admin credential permanently by removing/replacing it in the service environment and restarting.
- Never use real administrator credentials in test fixtures; never log headers or raw grant response bodies. Use HTTPS for remote use; HTTP only for loopback.
- The window and kill switch do **not** start/stop or deallocate Azure. The owner must manage VM power, auto-shutdown and remaining credits independently. No Azure resources are provisioned in this phase.
- Phase 2 admitted only the bundled benchmarks. Their original trusted runner remains unchanged; Phase 3 adds a separate restricted execution path for external jobs. Docker group membership remains privileged.

## Phase 3 — Pinned external repositories (local acceptance passed)

External jobs are off by default. A grant binds the public GitHub repository, full 40-character commit SHA, mode and retry count; the existing Phase 2 authorization, quota, delegation, expiry and job read-token rules still apply. The external path supports OpenRewrite-only with zero AI retries (including narrowly scoped deterministic JAXB remediation); bundled benchmarks preserve hybrid, OpenRewrite-only and LLM-only. An external grant is not proof of repository compatibility.

### Security boundary and supported scope

- On the host, acquisition uses anonymous HTTPS to fixed GitHub API/codeload hosts, without redirects or credentials; verifies public identity, commit, tree and every Git blob; rejects partial trees, unsafe paths, symlinks, submodules, LFS/configuration entries and unexpected archive contents. Limits: 50 MiB download, 16 MiB per file, 10,000 files, 200 MiB expanded. No repository Git/Maven/scripts execute on the host.
- Eligibility is deliberately narrow: conventional single-module Maven Java 8 / Spring Boot 2.x starter-parent projects with Java source and tests. Dependencies and plugins must be available in a finite trusted offline Maven seed. Gradle builds and arbitrary Java repositories are not supported; Gradle files are excluded from rewrite recipes. Missing dependencies fail closed.
- A local Docker image ID must be configured by the operator; the host checks the local endpoint and created container configuration. Source is streamed in through stdin, with no host bind, Docker socket, admin credentials or runtime network. The worker runs as UID 10001, drops all capabilities, uses no-new-privileges, a read-only root, 2 CPUs, 3 GiB memory (no extra swap), 256 PID limit, bounded /work and /tmp tmpfs, bounded logs/artifacts and the existing job deadline (45 minutes by default). Maven runs offline in the worker; no nested Docker.
- The host validates/repackages bounded output without extracting worker paths. Job read credentials protect report, source ZIP and file-level SHA-256 changes manifest. Git metadata and build targets are excluded. No external repository is pushed or modified upstream. The report is sanitized; active content is removed and original styling may appear as inert text. Downloads remain untrusted material, and tests/reports from adversarial scripts can be misleading.
- Job containers and temporary transfers are cleaned up; cleanup failures disable further execution pending operator inspection. Retained artifacts are subject to bounded history and restart cleanup. Never expose Docker or Ollama ports. Docker is not a production-grade hostile-code guarantee; kernel/daemon risk, dependency supply chain and target-environment adversarial testing remain open.
- External hybrid/LLM-only are not enabled: no worker access to the host Ollama endpoint. A separate restricted model broker and output validation would require its own implementation and verification. Do not enable worker network access to work around this restriction.

### Verified local acceptance and enablement (Windows)

See [worker instructions](../deploy/worker/README.md) and [API acceptance](../deploy/worker/API-ACCEPTANCE.md). Default web suite: 30 passed, 5 opt-in live tests skipped; Docker isolation probes 2/2, acquisition 1/1, isolated worker 1/1, integrated external API 1/1; frontend production build passed. The exact external PetClinic revision was `276880edef4c3d1029865d19d6d28e982b9d4d01`. Migration completed with 41/41 tests preserved, Java 8 to 21, Spring Boot 2.7.3 to 3.4.13, zero compile errors, zero AI calls. Actual browser downloads were verified: 108 source archive entries and 19 modified-file hashes matched. The accepted image was built incrementally from the trusted seed; a fresh consolidated image build has not yet been independently reverified.

After acceptance of your local image, set its immutable ID in the same PowerShell terminal used to launch the API (the example tag is the operator-verified incremental image):

```powershell
$env:MODERNIZER_EXTERNAL_IMAGE = (docker image inspect --format '{{.Id}}' modernizer-external-worker:phase3-api).Trim()
.\deploy\start-local.ps1
```

Confirm external readiness in the workbench. In a separate terminal, open an owner window and issue the pinned grant using the private admin helper:

```powershell
$sha = "276880edef4c3d1029865d19d6d28e982b9d4d01"
.\deploy\demo-admin.ps1 -Action Open -Minutes 30 -MaxRuns 1
.\deploy\demo-admin.ps1 -Action Issue -RepositoryUrl https://github.com/spring-projects/spring-petclinic -CommitSha $sha -Mode openrewrite-only -MaxRetries 0
```

In Live execution, select custom repository, enter the exact approved URL and SHA, choose OpenRewrite-only and redeem the guest key. Download the report, migrated source and changes before losing the job-scoped read credential. To close admission, use the owner Disable action. Stop the API and remove MODERNIZER_EXTERNAL_IMAGE from its environment before restarting if external execution should be disabled. Never issue grants for an unverified worker image or expose the prototype to arbitrary public submissions. No Azure resources were provisioned and no paid API is required.

## GitHub Pages (public archive)

1. Commit these changes on a feature branch; merge after CI and local testing.
2. In GitHub repository **Settings → Pages → Build and deployment**, choose **GitHub Actions**. Run the **Deploy frontend to GitHub Pages** workflow.
3. The Pages environment exposes the deployed URL. Apache/React router fallback is unnecessary: the app uses client-side view state rather than path routing.
4. No API endpoint or key is needed for archive mode. When a live runner is available, optionally create a GitHub repository Actions variable named MODERNIZER_API_URL with the HTTPS API URL ending in /api, then rerun the Pages workflow. This URL is public; never put a key in an Actions variable or VITE_* variable.

## Azure student VM (on demand only)

Do not upgrade the subscription or remove its spending limit. No resources are provisioned by this repository. Review actual regional pricing, remaining credits, allowed VM SKUs and quota before creating any resource.

1. In Azure Portal, confirm Azure for Students and select a Linux VM with approximately 4 vCPUs / 16 GiB RAM; compare prices and availability (non-burstable may be preferable for model inference). Select a modest OS disk with room for Maven cache, images and the 4.7 GB Ollama model. Avoid paid add-ons. Review disks/IP and network charges. Use SSH key authentication.
2. Restrict inbound SSH to your IP; allow HTTPS (443), plus HTTP (80) for certificate issuance only. Do not allow 8080, 11434 or Docker TCP.
3. Install Ubuntu OpenJDK 21, Maven 3.9+, Git, Docker Engine and Ollama using their official installation instructions. Start Docker/Ollama, pull qwen2.5-coder:7b and the Java 8/21 Maven images. Install Caddy using its official packages.
4. Copy or clone the reviewed project into /opt/modernizer. Create a dedicated system user **modernizer** with a home directory and Docker group membership. Ensure it owns /opt/modernizer and /var/lib/modernizer and can write its Maven cache. Build as that user (not root); ensure JAVA_HOME/MAVEN_HOME or PATH targets JDK 21/Maven. Run the web API tests before starting it.
5. Copy deploy/modernizer.env.example to /etc/modernizer/modernizer.env, chmod 600, generate distinct strong secrets (openssl rand -hex 32 per key) and fill in MODERNIZER_OWNER_TOKEN and optionally MODERNIZER_CO_ADMIN_TOKEN, plus the exact Pages origin (scheme and host only). Keep the keys out of Git and the frontend build. This is a future provisioning step; do not provision or enable public external execution without separate target-environment review and explicit owner approval.
6. Copy deploy/modernizer.service to /etc/systemd/system/modernizer.service, then sudo systemctl daemon-reload and sudo systemctl enable --now modernizer. Check journalctl -u modernizer, and curl http://127.0.0.1:8080/api/health. Test Docker/Ollama as that service user.
7. Create a DNS name pointing to the VM's public IP (use an available Azure public IP DNS label or a hostname you own). Replace YOUR-RUNNER-HOST in deploy/Caddyfile.example with that actual name, install as /etc/caddy/Caddyfile and reload Caddy. Verify https://HOST/api/health before entering https://HOST/api in the website. HTTPS is mandatory for a public Pages site; never bypass certificate checks.
8. Run one PetClinic live integration test; check tests, report, duration, memory and credit usage. Failures/timeouts need review. At timeout, the API disables further jobs until an operator inspects Docker/Maven processes and restarts it. Inspect/remove only orphaned Modernizer containers and expired job folders; Docker containers may outlive a killed CLI. History is in-memory and lost on service restart; saved reports remain on disk until removed.
9. When finished, use Azure Portal **Stop** and check status **Stopped (deallocated)**. Configure Azure VM auto-shutdown as a safety net, but avoid interrupting active demos. Disks and some networking may still consume credits. Delete resources when no longer needed. Keep the spending limit on.

## Model configuration

Ollama is the default. If the verified Azure account supports the model and credits, an optional Maven profile adds the Spring AI 1.0 Azure OpenAI starter:
```bash
mvn -B -Pazure-ai -DskipTests package
```
Set SPRING_AI_MODEL_CHAT=azure-openai, SPRING_AI_AZURE_OPENAI_ENDPOINT, SPRING_AI_AZURE_OPENAI_API_KEY and SPRING_AI_AZURE_OPENAI_CHAT_OPTIONS_DEPLOYMENT_NAME on the service only. This is an opt-in configuration scaffold, not an independently verified integration. Retest all agent contracts and review provider billing before running. A cloud model receives source snippets; use public benchmark content. The cloud report does not estimate API spend. Do not switch subscriptions or enable paid billing.

## Design and verification

Design intent: a restrained technical workbench with an ink-blue navigation rail, warm paper, muted green verification states, amber change marks, an illustrative Maven diff as the hero, and tabular benchmark data. The two views never confuse archived and live results. Mobile collapses the navigation and columns; focus is visible. No generated photos are used because the primary visual is the migration diff.

Frontend: npm ci and npm run build. Backend: mvn -B -pl modernizer-web test. Phase 1 direct Java compilation and four isolated JUnit tests passed. Phase 2 and Phase 3 local verification and their limitations are recorded in PROGRESS.md. The full Maven reactor build and real migration require a network-enabled Maven environment, Docker, and Ollama. No external deployment is claimed by this package.
