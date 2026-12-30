# Azure on-demand deployment (Partner A)

**Status:** Remote HTTPS acceptance passed; East US attempt blocked by student region policy; Central India replacement authorized and provisioned. Shutdown schedule initially failed regional policy, then succeeded with an explicit Central India location. Owner CLI confirmed seven resources succeeded and VM deallocated; schedule enabled at 15:30 UTC. Fresh worker build, 30 ordinary tests and five opt-in live tests succeeded on Azure, including external PetClinic 41/41; image ID recorded in PROGRESS.md. The initial bundled Maven cache write failure was repaired by matching the Linux workspace UID/GID and correcting a cross-platform compiler path parser. Core 9/9, sandbox 14/14 and web 30/30 regressions passed; final remote HTTPS acceptance passed for both bundled Hybrid and pinned external OpenRewrite-only PetClinic, including live logs, quotas, identity boundaries, both report downloads, source ZIP CRC and 19 changed-file hashes. Admission closed. Pages workflow #5 succeeded, public archive and configured live connection were verified by browser (closed admission message). Local Ollama smoke test measured 5.00 generation tokens/s and 12.27 prompt tokens/s over a short response, cold total 10.46 s. Loopback listeners for backend, Ollama and Caddy admin verified. The owner reported final VM deallocation; a subsequent independent browser check verified the public archive, including all 12 benchmark runs. Browser live-job and download clicks were not separately repeated; the remote API download checks passed. The final source handoff and PR are prepared, not yet merged.
Only the owner operates Azure. Do not upgrade, remove spending protection, enable paid
Marketplace add-ons, or share Azure credentials. Do not publish an unverified worker.

## Approved cost and architecture

On 30 December 2026 the owner verified Azure for Students, enabled, spending limit
On, ₹9,291 unused, expiration 30 December 2027. Subscription-specific SKU and quota
queries showed D4as_v4 eligible in East US, but the actual NSG creation was denied by the system regional policy. The group was created and confirmed empty (no billable resources). The policy permits Central India, East Asia, Malaysia West, Indonesia Central and Korea Central. Central India D4s_v4 passed the subscription SKU and quota scan; the owner authorized the replacement at the CREATE prompt. Availability can change between lookup and provisioning. No reservation, Spot
instance, GPU, paid AI API, load balancer, NAT gateway, Bastion or paid monitoring.

| Resource | Approved choice | Retail USD estimate |
|---|---|---:|
| VM compute | Standard_D4s_v4, 4 vCPU, 16 GiB, Ubuntu 24.04 x64 | 0.202/hour allocated |
| OS disk | Standard SSD LRS E6, 64 GiB | 5.28/month |
| Static IPv4 | Standard, Central India, DNS label | 0.005/hour |
| GitHub Pages | Existing public static workbench | no hosting charge expected |

Azure Retail Prices API, 2026-12-30: Central India Linux Consumption (non-Spot,
non-reservation), Storage E6 LRS Disk and Virtual Network Standard IPv4 Static
Public IP. For 730h of IP retention, 10h of VM compute: $10.95 (~₹1,017 using the
implied credit conversion; **not** an invoice or guaranteed price). Deallocated
idle retention is ~$8.93/month (~₹830 at the implied conversion), or ~$107.16 for 12 months before any compute or variable charges. Keeping disk and IP for a full year may exceed the original credit. The owner deferred idle-cost optimization; do not delete or release resources without approval. The 1200 monthly budget amount is an alert threshold, not a monthly bill, and its billing currency and actual remaining credit must be verified in the portal. Variable disk transactions and egress are extra,
free allowances may reduce actual consumption. 64 GiB is a starting assumption,
not a verified requirement; inspect disk free space and stop before exhaustion.
Do not increase size/disk without owner approval. 10-hour initial runtime target
is manually enforced; daily shutdown is a safety net, not a cumulative cap.
Delete the dedicated group when no longer needed; deallocating alone does not
remove disk/IP charges. Download required evidence first.

Official references:
- https://azure.microsoft.com/en-in/free/students/
- https://learn.microsoft.com/en-us/rest/api/cost-management/retail-prices/azure-retail-prices
- https://learn.microsoft.com/en-us/azure/cost-management-billing/manage/spending-limit
- https://learn.microsoft.com/en-us/azure/virtual-machines/states-billing
- https://learn.microsoft.com/en-us/azure/virtual-machines/auto-shutdown-vm
- https://learn.microsoft.com/en-us/azure/cost-management-billing/costs/tutorial-acm-create-budgets
- https://docs.docker.com/engine/install/ubuntu/
- https://docs.ollama.com/faq
- https://caddyserver.com/docs/automatic-https

Architecture: static Pages archive -> TLS Caddy -> loopback Spring Boot web
API -> existing CLI for bundled jobs, or inspected immutable offline Docker worker
for external OpenRewrite-only jobs. Ollama is loopback-only and uses
qwen2.5-coder:7b. No model broker or external LLM path introduced. Docker group
membership is root-equivalent; the dedicated service user is the trusted operator
process, never the external repository. Docker remains a prototype defense-in-depth
boundary and is not a certified hostile-code sandbox.

## Owner setup (Windows)

Use already authenticated local Azure CLI. Review the source in the feature branch.
Generate a dedicated SSH key privately (never upload the private key). The public
key is safe for VM provisioning. Do not overwrite an existing key:

```powershell
$key = "$env:USERPROFILE\.ssh\modernizer_azure"
New-Item -ItemType Directory -Force (Split-Path $key) | Out-Null
if (-not (Test-Path "$key.pub")) { ssh-keygen -t ed25519 -f $key }
$ip = (Invoke-RestMethod "https://api.ipify.org").Trim()
.\deploy\azure\provision.ps1 -SshCidr "$ip/32" -ReuseEmptyGroup
```

Type CREATE only after reviewing the approved configuration. This creates a dedicated
group, VNet, NIC, NSG with SSH restricted to that /32, standard static IP with DNS
label, VM and auto-shutdown at 21:00 IST (15:30 UTC). No public API port yet.
A failure attempts VM deallocation; inspect existing resources and do not blindly
retry. If only shutdown schedule creation fails in a reused resource group, verify VM deallocation and use `az vm auto-shutdown -g rg-modernizer-demo -n modernizer-demo --location centralindia --time 1530`. Verify the schedule before starting the VM. If IP changes, use the UpdateSsh action with the new /32.
The script checks the system region policy before creating resources and refuses a wrong subscription, disabled spending limit, unavailable SKU or inadequate quota. -ReuseEmptyGroup only permits the previously tagged empty group; all new resources are explicitly Central India even if group metadata is East US.

Configure monthly alerts (₹1,200 budget, 50/80/100 percent) if supported by the
student billing scope, from the same terminal:
```powershell
.\deploy\azure\budget.ps1
.\deploy\azure\vm-control.ps1 -Action Inventory
```
Budget alerts are delayed notifications, not hard stops. If the budget API rejects
this scope, attempt the Azure Portal Cost Management > Budgets option, or monitor
Education credit balance and Cost Analysis manually. Never upgrade to get budgets.
Check resource inventory for unintended services and auto-shutdown status before use.

## Host installation and acceptance

Take the exact DNS returned by provisioning, with no scheme. On Windows use standard
OpenSSH. Verify host key fingerprint against the Azure owner-controlled VM (e.g. via
VM Run Command / read-only `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`).
Use the package containing reviewed changes only, not a working directory with secrets:

```powershell
$dns = "<returned Azure DNS>"
scp -i "$env:USERPROFILE\.ssh\modernizer_azure" "$env:USERPROFILE\Downloads\modernizer-azure-deployment-final.zip" "azureoperator@${dns}:/home/azureoperator/"
ssh -i "$env:USERPROFILE\.ssh\modernizer_azure" "azureoperator@$dns"
```

On the dedicated Ubuntu VM:
```bash
sudo apt-get update && sudo apt-get install -y git unzip
git clone https://github.com/anshhgottacode/legacy-java-modernizer.git modernizer-source
cd modernizer-source
git checkout --detach 7c4fe16
unzip -o ~/modernizer-azure-deployment-final.zip
sudo bash deploy/azure/prepare-host.sh
cd /tmp
sudo -u modernizer -H bash /opt/modernizer/deploy/azure/build-verify-worker.sh
```

The latter builds trusted CLI/API artifacts, checks ordinary web tests, builds the
worker **from scratch** with no cache, and runs the isolation, acquisition, worker
and API live tests against the immutable local image ID. Stop on failure. Do not
enable external execution until all checks pass; do not loosen flags or use a
guest-supplied dependency seed. Record the printed ACCEPTED_WORKER_IMAGE.
If worker verification fails, bundled jobs may still be demonstrated separately
only after explicit owner choice; not a complete external-execution acceptance.

Privately generate two distinct 64-hex admin keys (e.g. `openssl rand -hex 32` in
your own private terminal, store securely, don't share in screenshots or chat).
At the VM terminal run:

```bash
sudo bash /opt/modernizer/deploy/azure/configure-runner.sh <actual-dns> <accepted-image-id>
```

Enter owner and co-admin keys at the hidden prompts. The env file is root-owned
0600, tokens only passed to the web service; existing job code removes admin
secrets from trusted CLI child environments and the external worker has none.
Never send the owner token to the co-admin. The service starts closed and binds
127.0.0.1 only. Caddy is installed and validated but not yet public.

Verify on VM:
```bash
sudo systemctl status modernizer --no-pager
ss -lnt
curl -fsS http://127.0.0.1:8080/api/health
python3 /opt/modernizer/deploy/azure/verify_api.py --base http://127.0.0.1:8080/api --mode auth
```
Health `ready:false` with `externalReady:true` is expected before the owner opens an admission window. Expected: runner window closed, exact origin CORS, no untrusted origin grant,
owner/co-admin delegation constraints, revoked grant and external hybrid rejection,
and final admission closed. Backend and Ollama ports must listen only on loopback.
Docker remote TCP not enabled. The source checkout is trusted, and Linux account
modernizer is privileged through Docker; no guest shell or Azure permissions.

## Publish and run remote end-to-end test

On Windows (owner), only after local checks and Caddy validation:
```powershell
.\deploy\azure\vm-control.ps1 -Action PublishHttps
```
On VM:
```bash
sudo systemctl enable --now caddy
sudo journalctl -u caddy -n 30 --no-pager
```
On Windows:
```powershell
curl.exe -f "https://$dns/api/health"
python .\deploy\azure\verify_api.py --base "https://$dns/api" --mode both
```
If Python is unavailable locally, run the same script on VM with the public HTTPS
URL and a fresh output directory. It uses standard Python only, hidden credentials,
normal TLS validation, no redirects or proxies, actual scoped HTTP requests,
delegated bundled hybrid and pinned external OpenRewrite-only migrations, log
polling, unauthorized and cross-job access rejection, both reports, external source
and changes downloads, ZIP CRC and before/after hash validation against the committed
baseline. It closes admission in finally. Reports and logs are untrusted output;
do not publish automatically. Do not upload any keys or private evidence.

GitHub repo Settings > Pages: GitHub Actions. Existing workflow builds archive-only
without API URL. To set public live URL, create repository Actions variable
MODERNIZER_API_URL = `https://modernizer-275d9178c52f.centralindia.cloudapp.azure.com/api` (public URL, never a secret), run Pages workflow.
The public archive was verified while running and after owner-reported deallocation. Remote HTTPS CORS, live logs and authenticated downloads passed. At a future owner-approved demo, optionally repeat the live job and downloads via the browser; no additional paid runtime is needed for the source handoff. Co-admin can use
demo-admin.ps1 -ApiUrl on her own computer, with only her admin key and owner
delegation. She must not be given Azure account access.

## Owner shutdown and cleanup

Close admission with deploy/demo-admin.ps1 -Action Disable -ApiUrl ... before
powering down. Wait for an accepted job and download artifacts; disabling does not
cancel active jobs. Stop and inspect if timed out; Docker containers can outlive a
killed CLI. Use:

```powershell
.\deploy\azure\vm-control.ps1 -Action Deallocate
.\deploy\azure\vm-control.ps1 -Action Status
# After owner decides to spend more credit:
.\deploy\azure\vm-control.ps1 -Action Start
```

Verify **VM deallocated**. Do not use guest OS shutdown alone (may remain allocated).
Daily scheduled shutdown is a second safeguard. Monitor Cost Analysis and Education
credit after usage data appears. Review after first month; if no more demos needed,
remove the dedicated resource group in portal after confirming inventory and
downloading evidence; this deletes the VM/disk/networking and avoids idle charges.
Archives remain on Pages. Never delete unrelated resources. Never remove spending
limit.

## Status and evidence

Public Pages returned HTTP 200; local frontend production build passed on merged baseline. Four Python acceptance helper tests passed (trusted URLs, valid hashes, bad original hash, unsafe archive path). Maven was blocked in the
assistant workspace by unavailable Maven Central DNS; no Docker daemon, Ollama or Azure session was available there. Direct Java 21 compiler-module checks of eight cross-platform diagnostic paths passed. Linux scripts, Python syntax and
patch checks are local preparation, not cloud acceptance. Windows CLI and target
cloud commands need operator execution. The deployed target acceptance evidence is summarized above and in PROGRESS.md.
The accepted external worker is the exact Azure-tested image ID in that ledger;
the bundled-only fixes were applied to the host after worker verification, not
rebuilt into that image. A fresh build from the final source must repeat all
worker checks before its image is enabled. An additional Windows backslash-path
regression was added after the Azure sandbox JUnit run; equivalent standalone
Java checks passed, but the added JUnit case has not been rerun on Azure.
No arbitrary repository compatibility or production-grade hostile-code isolation
is claimed. The actual remaining credit, billing currency of budget, alert
delivery and full-year retention costs are not independently verified.

The already deployed VM does not need provisioning or rebuilding just to commit
the final source. On the owner Windows checkout, extract the consolidated ZIP
on feat/azure-deployment, review and commit its changes, push the feature branch
and open a PR into main. Do not commit credentials, local evidence directories,
or archives containing job artifacts. The existing Pages workflow can deploy
from main after merge with the previously configured public API URL.
