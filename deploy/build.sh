#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -B -pl modernizer-web test
mvn -B -DskipTests package "$@"
(cd frontend && npm ci && npm run build)
