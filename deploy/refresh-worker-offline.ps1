# Reuse the trusted dependency seed already built by the local operator.
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ctx = Join-Path ([System.IO.Path]::GetTempPath()) ("modernizer-index-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $ctx | Out-Null
try {
    docker image inspect modernizer-external-worker:phase3-debug | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Build the debug worker first." }
    foreach ($name in @("mvn-safe","index-cache.sh","offline-settings.xml")) {
        $source = Join-Path $root "deploy/worker/$name"
        $target = Join-Path $ctx $name
        [System.IO.File]::WriteAllText($target, ([System.IO.File]::ReadAllText($source) -replace "`r`n","`n"), [System.Text.UTF8Encoding]::new($false))
    }
    @'
FROM modernizer-external-worker:phase3-debug
USER 0:0
COPY --chmod=0555 mvn-safe index-cache.sh /opt/modernizer/
COPY --chmod=0444 offline-settings.xml /opt/modernizer/offline-settings.xml
RUN /bin/sh /opt/modernizer/index-cache.sh /opt/seed && chmod -R a+rX /opt/seed
USER 10001:10001
'@ | Set-Content (Join-Path $ctx "Dockerfile") -Encoding ascii
    docker build --network=none --pull=false --progress=plain -t modernizer-external-worker:phase3-indexed $ctx
    if ($LASTEXITCODE -ne 0) { throw "Offline metadata index build failed." }
    docker image inspect --format '{{.Id}}' modernizer-external-worker:phase3-indexed
    if ($LASTEXITCODE -ne 0) { throw "Offline image inspection failed." }
} finally {
    Remove-Item $ctx -Recurse -Force
}
