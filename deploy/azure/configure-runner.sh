#!/usr/bin/env bash
# Run only after fresh worker verification or explicitly leave external execution disabled.
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "Use sudo"; exit 1; }
[[ $# -ge 1 && $# -le 2 ]] || { echo "Usage: sudo bash configure-runner.sh <azure-dns-name> [accepted-image-id]"; exit 1; }
host=$1
image=${2:-}
[[ $host =~ ^[a-z0-9-]+\.centralindia\.cloudapp\.azure\.com$ ]] || { echo "Use the actual Central India Azure DNS label"; exit 1; }
[[ ! -e /etc/modernizer/modernizer.env ]] || { echo "Existing credentials; do not overwrite"; exit 1; }
root=/opt/modernizer
[[ -s "$root/modernizer-web/target/modernizer-web-0.1.0-SNAPSHOT.jar" && -s "$root/modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar" ]] || { echo "Build jars first"; exit 1; }
if [[ -n $image ]]; then
    [[ $image =~ ^sha256:[0-9a-f]{64}$ && $(docker image inspect --format '{{.Id}}' "$image") == "$image" ]]
    read -r -p "Type VERIFIED only if all fresh worker checks passed for this ID: " verify
    [[ $verify == VERIFIED ]] || exit 1
fi
umask 077
install -d -m 0700 /etc/modernizer
echo "Enter privately generated administrator keys (64 lowercase hexadecimal characters)."
read -r -s -p "Owner key: " owner; echo
read -r -s -p "Co-admin key (blank disables delegation): " partner; echo
[[ $owner =~ ^[0-9a-f]{64}$ && ( -z $partner || $partner =~ ^[0-9a-f]{64}$ ) && $owner != "$partner" ]] || { echo "Invalid or identical keys"; exit 1; }
# No shell tracing, secrets in arguments, public build or logs.
tmp=$(mktemp /etc/modernizer/.env.XXXXXX)
trap 'rm -f -- "$tmp"; unset owner partner' EXIT
cat > "$tmp" <<ENV
MODERNIZER_ROOT=/opt/modernizer
MODERNIZER_JOBS=/var/lib/modernizer/jobs
MODERNIZER_BIND=127.0.0.1
PORT=8080
MODERNIZER_ORIGIN=https://anshhgottacode.github.io
MODERNIZER_OWNER_TOKEN=$owner
MODERNIZER_CO_ADMIN_TOKEN=$partner
MODERNIZER_TIMEOUT_MINUTES=45
MODERNIZER_EXTERNAL_IMAGE=$image
SPRING_AI_MODEL_CHAT=ollama
SPRING_AI_OLLAMA_BASE_URL=http://127.0.0.1:11434
SPRING_AI_OLLAMA_CHAT_OPTIONS_MODEL=qwen2.5-coder:7b
ENV
install -m 0600 -o root -g root "$tmp" /etc/modernizer/modernizer.env
unset owner partner
install -m 0644 "$root/deploy/modernizer.service" /etc/systemd/system/modernizer.service
sed "s/YOUR-RUNNER-HOST/$host/g" "$root/deploy/Caddyfile.example" > /etc/caddy/Caddyfile
caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
# At boot admission is closed; this does not start a migration.
systemctl daemon-reload
systemctl enable --now modernizer
for i in {1..30}; do
    if curl -fsS http://127.0.0.1:8080/api/health; then echo; break; fi
    sleep 2
done
curl -fsS http://127.0.0.1:8080/api/health
echo
# Stay private until owner explicitly opens the NSG and starts Caddy.
echo "Loopback runner started. Caddy remains stopped. Verify private authorization and bundled migration before publication."
