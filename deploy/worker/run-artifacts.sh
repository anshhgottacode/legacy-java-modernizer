#!/bin/sh
set -eu
# Stdout is ONLY the output archive; logs are on stderr. Preserve the actual CLI exit.
status=0
/opt/modernizer/run.sh >&2 || status=$?
if [ -f /work/migration-report.html ]; then
    /opt/java/openjdk/bin/java -Xmx256m /opt/modernizer/WorkerArtifacts.java
else
    exit 2
fi
exit "$status"
