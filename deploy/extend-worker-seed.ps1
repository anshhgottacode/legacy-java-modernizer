# Only the fixed trusted seed POM is executed. No external source or host settings/cache.
$ErrorActionPreference = "Stop"
$ctx = Join-Path ([System.IO.Path]::GetTempPath()) ("modernizer-seed-extra-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $ctx | Out-Null
try {
    docker image inspect modernizer-external-worker:phase3-indexed | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Indexed worker image is missing" }
    Copy-Item (Join-Path $PSScriptRoot "worker/seed-extra.xml") $ctx
    @'
FROM modernizer-external-worker:phase3-indexed
USER 0:0
COPY seed-extra.xml /opt/modernizer/seed-extra.xml
RUN MAVEN_OPTS=-Xmx1024m /opt/maven/bin/mvn -B -f /opt/modernizer/seed-extra.xml -Dmaven.repo.local=/opt/seed org.apache.maven.plugins:maven-dependency-plugin:3.8.1:resolve
RUN /bin/sh /opt/modernizer/index-cache.sh /opt/seed && chmod -R a+rX /opt/seed && test "$(du -sk /opt/seed | cut -f1)" -le 1300000
USER 10001:10001
'@ | Set-Content (Join-Path $ctx "Dockerfile") -Encoding ascii
    # Network access is only for the fixed trusted seed POM at image build time.
    # The acceptance test still uses --network none and Maven --offline.
    docker build --pull=false --progress=plain -t modernizer-external-worker:phase3-seeded $ctx
    if ($LASTEXITCODE -ne 0) { throw "Trusted extra dependency seed failed" }
    docker image inspect --format '{{.Id}}' modernizer-external-worker:phase3-seeded
    if ($LASTEXITCODE -ne 0) { throw "Image inspection failed" }
} finally {
    Remove-Item $ctx -Recurse -Force
}
