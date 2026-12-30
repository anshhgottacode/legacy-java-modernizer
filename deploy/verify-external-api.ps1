# Local acceptance only. Derive from the already verified offline worker, no reseeding.
param([Parameter(Mandatory=$true)][ValidatePattern('^[0-9a-fA-F]{40}$')][string]$CommitSha)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ctx = Join-Path ([System.IO.Path]::GetTempPath()) ("modernizer-api-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $ctx | Out-Null
Push-Location $root
try {
    docker image inspect modernizer-external-worker:phase3-remediation | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Verified remediation worker missing" }
    foreach ($name in @("run-artifacts.sh","WorkerArtifacts.java")) {
        $source = Join-Path $root "deploy/worker/$name"
        [System.IO.File]::WriteAllText((Join-Path $ctx $name), ([System.IO.File]::ReadAllText($source) -replace "`r`n","`n"), [System.Text.UTF8Encoding]::new($false))
    }
    @'
FROM modernizer-external-worker:phase3-remediation
COPY --chmod=0555 run-artifacts.sh /opt/modernizer/run-artifacts.sh
COPY --chmod=0444 WorkerArtifacts.java /opt/modernizer/WorkerArtifacts.java
'@ | Set-Content (Join-Path $ctx "Dockerfile") -Encoding ascii
    docker build --network=none --pull=false --progress=plain -t modernizer-external-worker:phase3-api $ctx
    if ($LASTEXITCODE -ne 0) { throw "Artifact worker build failed" }
    $image = (docker image inspect --format '{{.Id}}' modernizer-external-worker:phase3-api).Trim()
    if ($LASTEXITCODE -ne 0 -or $image -notmatch '^sha256:[a-f0-9]{64}$') { throw "Invalid image ID" }
    mvn -B -pl modernizer-web test
    if ($LASTEXITCODE -ne 0) { throw "Web regression tests failed" }
    mvn -B -pl modernizer-web "-Dtest=ExternalApiLiveTest" "-Dmodernizer.live.external-api=true" "-Dmodernizer.external.image=$image" "-Dmodernizer.external.sha=$CommitSha" test
    if ($LASTEXITCODE -ne 0) { throw "Integrated external acceptance failed. Do not enable external execution." }
    Push-Location frontend
    try {
        npm run build
        if ($LASTEXITCODE -ne 0) { throw "Frontend build failed" }
    } finally { Pop-Location }
    Write-Host "Acceptance passed. Image ID: $image"
    Write-Host "External execution remains off unless MODERNIZER_EXTERNAL_IMAGE is explicitly configured."
} finally {
    Pop-Location
    Remove-Item $ctx -Recurse -Force
}
