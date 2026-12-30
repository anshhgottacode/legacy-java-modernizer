# Run from any directory; requires Java 21, Maven, Docker Desktop and Ollama.
$ErrorActionPreference = "Stop"
Set-Location "$PSScriptRoot/.."
if (-not $env:MODERNIZER_OWNER_TOKEN) {
  $secret = Read-Host "Enter the private 64-character lowercase hex owner key" -AsSecureString
  $env:MODERNIZER_OWNER_TOKEN = [System.Net.NetworkCredential]::new("", $secret).Password
}
if (-not $env:MODERNIZER_CO_ADMIN_TOKEN) {
  $secret = Read-Host "Enter a distinct co-admin key (or leave blank to disable delegation)" -AsSecureString
  $env:MODERNIZER_CO_ADMIN_TOKEN = [System.Net.NetworkCredential]::new("", $secret).Password
}
$env:MODERNIZER_ROOT = (Get-Location).Path
$env:MODERNIZER_ORIGIN = "http://127.0.0.1:5173"
$env:SPRING_AI_MODEL_CHAT = "ollama"
mvn -B -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "Maven build failed" }
java -jar modernizer-web/target/modernizer-web-0.1.0-SNAPSHOT.jar
