# External API acceptance — local verification passed

External execution is **off by default**. The verified local worker used for the
operator acceptance is extended with a fixed artifact entrypoint. The host checks
the local Docker endpoint and immutable image ID, refuses existing labelled worker
containers, verifies the created container configuration, and streams the acquired
source as an archive. The container has no host bind, socket, credentials or network.

The job worker uses the Phase 2 grant redemption path (exact repository, commit,
mode and retries). Only OpenRewrite-only with zero AI retries is supported. The
existing deterministic JAXB dependency remediation may retest once. The worker image
contains a finite trusted dependency seed; missing dependencies fail offline.
The owner/co-admin policies and kill switch retain their Phase 2 semantics: disabling
execution blocks new grants and starts, not a job already accepted.

Output ZIP bytes and logs are bounded. The host never extracts untrusted output
paths; it validates and repackages regular source entries, does not include Git
metadata or build targets, and generates a SHA-256 change manifest against the
original source. The report's active HTML is stripped before download. The source,
change manifest and report are untrusted evidence, not a security attestation:
repository scripts can tamper with results inside their own sandbox. The change
manifest is file-level, not a line-by-line patch. A job read token is necessary to
retrieve every artifact. No guest can push to GitHub. Transfers and containers are
removed when the job finishes; failed cleanup disables the runner. Retained output
is subject to the existing twelve-job limit; prior marked external directories are
removed on process restart because job read credentials are not persisted.

## Local acceptance (Windows)

Run the supplied operator script from the project root after the verified
`phase3-remediation` image exists:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\verify-external-api.ps1 -CommitSha $sha
```

This checks ordinary web tests, actual grant redemption, a pinned PetClinic job
inside the restricted worker, 41/41 migration results, migrated Java/Boot POM
versions, authorized and unauthorized artifact retrieval, container cleanup and
the frontend production build. The script does not activate the service.

After acceptance, configure `MODERNIZER_EXTERNAL_IMAGE` to the immutable local ID of
the accepted `phase3-api` image before starting the existing local web API. Unset it
to disable new external jobs. Never provide a tag or guest-controlled image
reference. Run one backend instance per job directory and local Docker daemon.
External grants require `-Mode openrewrite-only -MaxRetries 0 -RepositoryUrl ... -CommitSha ...`.
Do not deploy this prototype to the public internet without additional runtime
hardening, supply-chain review and adversarial tests in the target environment.


## Recorded acceptance (30 December 2026)

Operator Windows logs: 30 ordinary web tests passed, 5 opt-in skipped; integrated
external API test passed (80.02 seconds); frontend build passed. The verified
incremental image ID was
`sha256:2e3dff0eeadcc0f94d264719fb43f555dc4240a6ed47cd77bc1989ba6e738ec2`
(on that machine only). The SHA used was
`276880edef4c3d1029865d19d6d28e982b9d4d01`. Browser acceptance completed;
the migrated-source ZIP had 108 entries, valid CRC, Java 21 / Boot 3.4.13,
and all 19 modified-file hashes matched its contents. Original hashes matched the
bundled baseline after CRLF normalization. 41/41 tests passed before and after.
This is not an independent hostile-code or target-cloud certification.

The incremental script is for operators who already have the reviewed remediation
image. For a fresh checkout, use build-worker.ps1 and the acceptance commands in
the worker README. A fresh consolidated image build still needs reverification.
