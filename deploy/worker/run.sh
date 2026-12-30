#!/bin/sh
set -eu
umask 077
test "$(id -u)" = 10001
test "$(ls -1 /sys/class/net)" = lo
test ! -S /var/run/docker.sock
test ! -S /run/docker.sock
test -z "${MODERNIZER_SEED+x}"
mkdir /work/input /work/m2 /work/tmp
cp -R /opt/seed/. /work/m2/
cat > /work/input.zip
(cd /work/input && /opt/java/openjdk/bin/jar xf /work/input.zip)
rm /work/input.zip
cd /work
/opt/java/openjdk/bin/java -Xmx768m -Djava.io.tmpdir=/work/tmp \
    -Dmodernizer.isolated-worker=true -jar /opt/modernizer/cli.jar upgrade \
    --repo /work/input --mode openrewrite-only --max-retries 0
test -s /work/migration-report.html
printf "%s\n" WORKER_REPORT_PRESENT
