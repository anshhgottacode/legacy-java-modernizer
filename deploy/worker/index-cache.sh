#!/bin/sh
set -eu
# Construct a file-repository index from the trusted seed's real cached POMs.
# Never advertise versions that aren't present; no external source is involved.
seed="${1:-/opt/seed}"
find "$seed" -type f -name '*.pom' | awk -v root="$seed/" '
index($0, root) == 1 {
    rel = substr($0, length(root) + 1)
    n = split(rel, a, "/")
    if (n < 4) next
    artifact = a[n-2]; version = a[n-1]
    if (artifact !~ /^[A-Za-z0-9_.+-]+$/ || version !~ /^[A-Za-z0-9_.+-]+$/ || a[n] != artifact "-" version ".pom") next
    group = a[1]
    for (i=2; i<=n-3; i++) group = group "/" a[i]
    if (group !~ /^[A-Za-z0-9_.+\/-]+$/) next
    print group "/" artifact "\t" version
}' | LC_ALL=C sort -u | awk -F '\t' -v root="$seed/" '
function finish() {
    if (out != "") {
        print "</versions></versioning></metadata>" > out
        close(out)
    }
}
$1 != artifactPath {
    finish()
    artifactPath = $1
    out = root artifactPath "/maven-metadata.xml"
    n = split(artifactPath, a, "/")
    artifact = a[n]
    group = a[1]
    for (i=2; i<n; i++) group = group "." a[i]
    print "<metadata><groupId>" group "</groupId><artifactId>" artifact "</artifactId><versioning><versions>" > out
}
{ print "<version>" $2 "</version>" > out }
END { finish() }'
