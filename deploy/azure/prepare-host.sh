#!/usr/bin/env bash
# Fresh dedicated Ubuntu 24.04 VM only. Run from a reviewed checkout.
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "Use sudo"; exit 1; }
source_root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$source_root"
. /etc/os-release
[[ $ID == ubuntu && $VERSION_ID == 24.04 && $(uname -m) == x86_64 ]] || { echo "Requires approved Ubuntu 24.04 x64 host"; exit 1; }
[[ ! -e /opt/modernizer && ! -e /etc/modernizer/modernizer.env ]] || { echo "Existing deployment; stop and inspect rather than overwrite"; exit 1; }
export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y ca-certificates curl gnupg git unzip openjdk-21-jdk-headless python3 openssl
# Official Docker Engine apt repository, no remote Docker TCP listener.
install -m 0755 -d /etc/apt/keyrings
curl --fail --silent --show-error --location https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
chmod a+r /etc/apt/keyrings/docker.asc
printf 'Types: deb\nURIs: https://download.docker.com/linux/ubuntu\nSuites: noble\nComponents: stable\nArchitectures: amd64\nSigned-By: /etc/apt/keyrings/docker.asc\n' > /etc/apt/sources.list.d/docker.sources
# Caddy official stable distribution (TLS is free; validation happens before opening ports).
curl -fsSL https://dl.cloudsmith.io/public/caddy/stable/gpg.key | gpg --dearmor --yes -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
curl -fsSL https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt -o /etc/apt/sources.list.d/caddy-stable.list
chmod a+r /usr/share/keyrings/caddy-stable-archive-keyring.gpg /etc/apt/sources.list.d/caddy-stable.list
apt-get update
apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin caddy
systemctl disable --now caddy
systemctl enable --now docker
# Verified Maven archive; Ubuntu 24.04's distro Maven may predate 3.9.
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
version=3.9.11
archive="apache-maven-$version-bin.tar.gz"
base="https://archive.apache.org/dist/maven/maven-3/$version/binaries"
curl -fsSL "$base/$archive" -o "$tmp/$archive"
curl -fsSL "$base/$archive.sha512" -o "$tmp/$archive.sha512"
hash=$(awk 'NR==1 {print $1}' "$tmp/$archive.sha512")
[[ $hash =~ ^[a-fA-F0-9]{128}$ ]]
(cd "$tmp" && printf '%s  %s\n' "$hash" "$archive" | sha512sum --check)
tar -xzf "$tmp/$archive" -C /opt
ln -sfn "/opt/apache-maven-$version/bin/mvn" /usr/local/bin/mvn
# Ollama installer from the project's official endpoint. No cloud model keys.
curl -fsSL https://ollama.com/install.sh -o "$tmp/ollama-install.sh"
bash "$tmp/ollama-install.sh"
install -d /etc/systemd/system/ollama.service.d
cat > /etc/systemd/system/ollama.service.d/modernizer.conf <<'OLLAMA'
[Service]
Environment="OLLAMA_HOST=127.0.0.1:11434"
Environment="OLLAMA_NUM_PARALLEL=1"
Environment="OLLAMA_MAX_LOADED_MODELS=1"
Environment="OLLAMA_NO_CLOUD=1"
OLLAMA
systemctl daemon-reload
systemctl enable --now ollama
systemctl restart ollama
ollama pull qwen2.5-coder:7b
# Docker group is root-equivalent; grant only to this single-purpose trusted service user.
id modernizer >/dev/null 2>&1 || useradd --system --create-home --home-dir /var/lib/modernizer --shell /bin/bash modernizer
usermod -aG docker modernizer
install -d -o modernizer -g modernizer -m 0750 /opt/modernizer /var/lib/modernizer/jobs
cp -a "$source_root/." /opt/modernizer/
chown -R modernizer:modernizer /opt/modernizer /var/lib/modernizer
# Source is trusted operator checkout only. External repos are never cloned here.
cd /opt/modernizer
sudo -u modernizer -H git -C /opt/modernizer rev-parse HEAD
sudo -u modernizer -H mvn -v
sudo -u modernizer -H docker info --format '{{.ServerVersion}}'
java -version
ollama list
ss -lnt
df -h /
echo "Host prepared. API and Caddy are not activated. Run worker verification."
