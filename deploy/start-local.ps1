# Run from any directory; requires Java 21, Maven, Docker Desktop and Ollama.
$ErrorActionPreference = "Stop"
Set-Location "$PSScriptRoot/.."
if (-not $env:MODERNIZER_TOKEN) {
  $secret = Read-Host "Enter a private demo access key (do not commit it)" -AsSecureString
  $env:MODERNIZER_TOKEN = [System.Net.NetworkCredential]::new("", $secret).Password
}
$env:MODERNIZER_ROOT = (Get-Location).Path
$env:MODERNIZER_ORIGIN = "http://localhost:5173"
$env:SPRING_AI_MODEL_CHAT = "ollama"
mvn -B -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "Maven build failed" }
java -jar modernizer-web/target/modernizer-web-0.1.0-SNAPSHOT.jar
