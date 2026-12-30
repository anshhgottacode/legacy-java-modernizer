#!/usr/bin/env bash
# Recover the dedicated Azure VM after a bundled root-owned Maven cache failure.
# No changes to the external image, isolation rules, credentials, Azure resources or Ollama.
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo 'Run with sudo'; exit 1; }
source_root=$(cd "$(dirname "$0")/../.." && pwd)
root=/opt/modernizer
cache=/var/lib/modernizer/.m2/repository
[[ -d "$root" && -d "$cache" && ! -L "$cache" && $(realpath "$cache") == "$cache" ]] || { echo 'Unexpected deployment paths; inspect first'; exit 1; }
[[ $(sudo -u modernizer -H git -C "$root" rev-parse --short HEAD) == 7c4fe16 ]] || { echo 'Unexpected deployed base revision'; exit 1; }
for file in modernizer-sandbox/src/main/java/com/modernizer/sandbox/DockerTestRunner.java modernizer-sandbox/src/test/java/com/modernizer/sandbox/DockerTestRunnerTest.java modernizer-sandbox/src/main/java/com/modernizer/sandbox/CompilerErrorLogParser.java modernizer-sandbox/src/test/java/com/modernizer/sandbox/CompilerErrorLogParserTest.java; do
    [[ -f "$source_root/$file" && -f "$root/$file" ]] || exit 1
done
systemctl stop modernizer
[[ -z $(docker ps -q) ]] || { echo 'Running containers; stop and inspect rather than changing shared cache'; exit 1; }
echo 'Root-owned Maven cache entries before repair:'
find "$cache" -xdev -uid 0 -printf '.' | wc -c
# Repair only old root-owned files in the trusted bundled Maven cache, no symlink traversal.
find "$cache" -xdev -uid 0 -exec chown -h modernizer:modernizer {} +
[[ -z $(find "$cache" -xdev -uid 0 -print -quit) ]]
for file in modernizer-sandbox/src/main/java/com/modernizer/sandbox/DockerTestRunner.java modernizer-sandbox/src/test/java/com/modernizer/sandbox/DockerTestRunnerTest.java modernizer-sandbox/src/main/java/com/modernizer/sandbox/CompilerErrorLogParser.java modernizer-sandbox/src/test/java/com/modernizer/sandbox/CompilerErrorLogParserTest.java; do
    install -m 0644 -o modernizer -g modernizer "$source_root/$file" "$root/$file"
done
cd "$root"
sudo -u modernizer -H mvn -B -pl modernizer-sandbox -am test
sudo -u modernizer -H mvn -B -pl modernizer-cli,modernizer-web -am -DskipTests install
sudo -u modernizer -H mvn -B -pl modernizer-web test
[[ -z $(find "$cache" -xdev -uid 0 -print -quit) ]] || { echo 'Unexpected root-owned cache files after tests'; exit 1; }
systemctl start modernizer
for i in {1..30}; do
    if curl -fsS http://127.0.0.1:8080/api/health; then echo; break; fi
    sleep 2
done
curl -fsS http://127.0.0.1:8080/api/health; echo
echo 'BUNDLED_REPAIR_BUILD_PASSED; inspect health; remote acceptance still required.'
