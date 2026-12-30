# Operator-only. Run from a reviewed project checkout with Docker Desktop running.
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$context = Join-Path ([System.IO.Path]::GetTempPath()) ("modernizer-worker-" + [guid]::NewGuid())
$tag = "modernizer-external-worker:phase3"
New-Item -ItemType Directory -Path $context | Out-Null
try {
    Push-Location $root
    try {
        # Build trusted project sources only, not the external repository.
        mvn -B -pl modernizer-cli -am -DskipTests package
        if ($LASTEXITCODE -ne 0) { throw "CLI build failed" }
        Copy-Item "modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar" (Join-Path $context "cli.jar")
        Copy-Item "deploy/worker/Dockerfile","deploy/worker/mvn-safe","deploy/worker/run.sh","deploy/worker/run-artifacts.sh","deploy/worker/WorkerArtifacts.java","deploy/worker/index-cache.sh","deploy/worker/offline-settings.xml","deploy/worker/seed-extra.xml" $context
        # Use the committed bundled baseline, not local files/credentials/untracked changes.
        $archive = Join-Path $context "trusted.zip"
        git archive --format=zip --output=$archive 1e100ef benchmark-repos/spring-petclinic
        if ($LASTEXITCODE -ne 0) { throw "Trusted baseline archive failed" }
        Expand-Archive $archive (Join-Path $context "trusted")
        Move-Item (Join-Path $context "trusted/benchmark-repos/spring-petclinic") (Join-Path $context "petclinic")
        Remove-Item $archive
        Remove-Item (Join-Path $context "trusted") -Recurse -Force
        # Force LF for Linux scripts, even with Windows autocrlf.
        foreach ($name in @("Dockerfile","mvn-safe","run.sh","run-artifacts.sh","WorkerArtifacts.java","index-cache.sh","offline-settings.xml","seed-extra.xml")) {
            $path = Join-Path $context $name
            [System.IO.File]::WriteAllText($path, ([System.IO.File]::ReadAllText($path) -replace "`r`n","`n"), [System.Text.UTF8Encoding]::new($false))
        }
        docker build --progress=plain -t $tag $context
        if ($LASTEXITCODE -ne 0) { throw "Worker image build failed; external execution remains disabled" }
        docker image inspect --format '{{.Id}}' $tag
        if ($LASTEXITCODE -ne 0) { throw "Worker image inspection failed" }
    } finally { Pop-Location }
} finally { Remove-Item $context -Recurse -Force }
