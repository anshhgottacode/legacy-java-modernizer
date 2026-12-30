# Web deployment and demonstration

This is a static React/TypeScript/Vite site plus a separate Spring Boot API wrapping the original CLI. Archive mode is independent of Azure; live mode is not. The previous migration results are historical measurements, not live claims. The frontend includes the original PetClinic report with its private workspace label removed.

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

Enter a long random demo key when prompted. In terminal 2:

```powershell
cd frontend
npm ci
npm run dev
```

Open http://localhost:5173. Explore the archived results. Select Workbench → Live execution; use /api, check the runner connection, enter your private key, and select PetClinic Hybrid. The original CLI runs asynchronously. Job output refreshes every 1.8 seconds via authenticated REST polling (not SSE); the actual report is downloadable after completion if generated. A failed migration is reported honestly. The health check verifies configuration, not Docker or Ollama availability.

The web API accepts only the four vendored benchmark IDs; it does not accept arbitrary URLs, commands, or uploaded code. The CLI is invoked without --open-pr or a GitHub token. Original GitHub PR functionality remains available from the CLI. Run the service only on a dedicated VM or trusted development machine: Maven plugins and Docker are privileged execution surfaces. Never expose Docker or Ollama ports publicly.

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
5. Copy deploy/modernizer.env.example to /etc/modernizer/modernizer.env, chmod 600, generate a strong secret (openssl rand -hex 32) and fill in MODERNIZER_TOKEN, plus the exact Pages origin (scheme and host only). Keep the key out of Git and the frontend build.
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

Frontend: npm ci and npm run build. Backend: mvn -B -pl modernizer-web test. Direct Java compilation against Spring 6.2.1 and Boot 3.4.1 passed, as did all four JUnit tests (request validation, authentication, log bounds, and a synthetic child-process/report lifecycle). The full Maven reactor build and real migration require a network-enabled Maven environment, Docker, and Ollama. No external deployment is claimed by this package.
