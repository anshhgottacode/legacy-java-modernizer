#!/usr/bin/env bash
# Run on dedicated Linux VM as modernizer, before external admission is enabled.
set -euo pipefail
cd "$(dirname "$0")/../.."
[[ $(id -un) == modernizer ]] || { echo "Run as modernizer"; exit 1; }
[[ -z $(docker ps -a --filter label=com.modernizer.external-worker -q) ]] || { echo "Existing worker containers; inspect first"; exit 1; }
df -h /
[[ $(df -Pk / | awk 'NR==2 {print $4}') -ge 10485760 ]] || { echo "Less than 10 GiB free; stop and inspect disk"; exit 1; }
mvn -B -pl modernizer-cli,modernizer-web -am -DskipTests install
mvn -B -pl modernizer-web test
docker pull maven:3.9-eclipse-temurin-8
docker pull maven:3.9-eclipse-temurin-21
context=$(mktemp -d)
trap 'rm -rf -- "$context"' EXIT
cp modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar "$context/cli.jar"
for file in Dockerfile mvn-safe run.sh run-artifacts.sh WorkerArtifacts.java index-cache.sh offline-settings.xml seed-extra.xml; do
    cp "deploy/worker/$file" "$context/$file"
    sed -i 's/\r$//' "$context/$file"
done
# The trusted committed source only; never seed from a guest repository.
mkdir "$context/trusted"
git archive 1e100ef benchmark-repos/spring-petclinic | tar -x -C "$context/trusted"
mv "$context/trusted/benchmark-repos/spring-petclinic" "$context/petclinic"
rm -r "$context/trusted"
docker build --pull --no-cache --progress plain -t modernizer-external-worker:azure "$context"
image=$(docker image inspect --format '{{.Id}}' modernizer-external-worker:azure)
[[ $image =~ ^sha256:[0-9a-f]{64}$ ]]
sha=276880edef4c3d1029865d19d6d28e982b9d4d01
mvn -B -pl modernizer-web -Dtest=ExternalIsolationLiveTest -Dmodernizer.live.isolation=true "-Dmodernizer.external.image=$image" test
mvn -B -pl modernizer-web -Dtest=ExternalAcquisitionLiveTest -Dmodernizer.live.acquisition=true "-Dmodernizer.external.sha=$sha" test
mvn -B -pl modernizer-web -Dtest=ExternalWorkerLiveTest -Dmodernizer.live.worker=true "-Dmodernizer.external.image=$image" "-Dmodernizer.external.sha=$sha" test
mvn -B -pl modernizer-web -Dtest=ExternalApiLiveTest -Dmodernizer.live.external-api=true "-Dmodernizer.external.image=$image" "-Dmodernizer.external.sha=$sha" test
[[ -z $(docker ps -a --filter label=com.modernizer.external-worker -q) ]]
df -h /
printf '\nACCEPTED_WORKER_IMAGE=%s\n' "$image"
# Never modifies live service credentials, environment or admission policy.
