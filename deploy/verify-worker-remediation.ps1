# Operator-only acceptance test, reusing the already-prepared dependency seed.
param([Parameter(Mandatory=$true)][ValidatePattern('^[0-9a-fA-F]{40}$')][string]$CommitSha)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ctx = Join-Path ([System.IO.Path]::GetTempPath()) ("modernizer-remediation-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $ctx | Out-Null
Push-Location $root
try {
    docker image inspect modernizer-external-worker:phase3-seeded | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Trusted seeded image missing" }
    mvn -B -pl modernizer-cli -am "-Dtest=DeterministicDependencyTestRunnerTest,PomDependencyInjectorTest" "-Dsurefire.failIfNoSpecifiedTests=false" package
    if ($LASTEXITCODE -ne 0) { throw "CLI build or deterministic remediation tests failed" }
    Copy-Item "modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar" (Join-Path $ctx "cli.jar")
    @'
FROM modernizer-external-worker:phase3-seeded
COPY cli.jar /opt/modernizer/cli.jar
'@ | Set-Content (Join-Path $ctx "Dockerfile") -Encoding ascii
    docker build --network=none --pull=false --progress=plain -t modernizer-external-worker:phase3-remediation $ctx
    if ($LASTEXITCODE -ne 0) { throw "Worker CLI update failed" }
    $image = (docker image inspect --format '{{.Id}}' modernizer-external-worker:phase3-remediation).Trim()
    if ($LASTEXITCODE -ne 0 -or $image -notmatch '^sha256:[a-f0-9]{64}$') { throw "Invalid image ID" }
    mvn -B -pl modernizer-web "-Dtest=ExternalWorkerLiveTest" "-Dmodernizer.live.worker=true" "-Dmodernizer.external.image=$image" "-Dmodernizer.external.sha=$CommitSha" test
    if ($LASTEXITCODE -ne 0) { throw "Offline live acceptance failed; external execution remains disabled" }
} finally {
    Pop-Location
    Remove-Item $ctx -Recurse -Force
}
