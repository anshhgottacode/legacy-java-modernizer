# Phase 3 restricted external worker

External execution is off by default. Local Windows end-to-end acceptance passed
with the incrementally built `phase3-api` image. See [API-ACCEPTANCE.md](API-ACCEPTANCE.md)
and [deployment instructions](../../docs/DEPLOYMENT.md).

- Build only the reviewed CLI and committed PetClinic baseline (Phase 2 commit
  1e100ef); populate a dedicated trusted dependency seed. The image build needs
  network access for its base images and dependencies, never for guest projects.
- Runtime uses the existing OpenRewrite-only engine, no AI calls or retries,
  offline Maven and a worker-local test runner. Deterministic JAXB remediation
  may retest once. Bundled modes and Ollama integration remain unchanged.
- The worker is created from the operator's immutable local image ID, with no
  network, host bind, socket or credentials, non-root UID, dropped capabilities,
  no-new-privileges, read-only root, bounded tmpfs, CPU, memory, PIDs and time.
  Verified source is streamed as ZIP through stdin; bounded logs and outputs are
  collected, validated and repackaged. Never execute exported files on the host
  without review.
- Missing dependencies fail offline. Only compatible Maven projects are eligible.
  Docker is not a production sandbox certification, and repository scripts can
  manipulate their own results. Base image tags and dependency resolution need
  further reproducibility review before distribution. External hybrid/LLM-only
  require a separate verified inference boundary, not enabled networking.

## Fresh checkout build and verification

Run in Windows PowerShell from the reviewed repository root, with Docker Desktop
in Linux-container mode. The consolidated image recipe needs a fresh acceptance
run; the successful operator image was assembled incrementally instead.

```powershell
mvn -B -pl modernizer-web,modernizer-cli -am -DskipTests install
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\build-worker.ps1
$image = (docker image inspect --format '{{.Id}}' modernizer-external-worker:phase3).Trim()
$sha = "276880edef4c3d1029865d19d6d28e982b9d4d01"
mvn -B -pl modernizer-web test
mvn -B -pl modernizer-web "-Dtest=ExternalApiLiveTest" "-Dmodernizer.live.external-api=true" "-Dmodernizer.external.image=$image" "-Dmodernizer.external.sha=$sha" test
cd frontend
npm ci
npm run build
cd ..
```

Stop on any failure. Never weaken isolation flags or populate the trusted online
seed using an external project. Initial builds can take substantial time and disk
space. Only after acceptance should the operator set MODERNIZER_EXTERNAL_IMAGE
to the verified image ID and start the local API. For operators with the previously
verified remediation image, verify-external-api.ps1 provides the incremental
acceptance procedure in API-ACCEPTANCE.md. No cloud provisioning or public
deployment is performed by these scripts.
