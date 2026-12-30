# Owner only. Creates the explicitly approved single VM, no paid extensions.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$SshCidr,
    [string]$PublicKey = "$env:USERPROFILE\.ssh\modernizer_azure.pub",
    [string]$Group = "rg-modernizer-demo",
    [string]$Vm = "modernizer-demo",
    [switch]$ReuseEmptyGroup
)
$ErrorActionPreference = "Stop"
function Invoke-Az { & az @args; if ($LASTEXITCODE -ne 0) { throw "Azure CLI failed; inspect the dedicated resource group before retrying." } }
$subscription = Invoke-Az account show --query id -o tsv
$policy = Invoke-Az rest --method get --url "https://management.azure.com/subscriptions/${subscription}?api-version=2022-12-01" -o json | ConvertFrom-Json
if ($policy.displayName -ne "Azure for Students" -or $policy.state -ne "Enabled" -or $policy.subscriptionPolicies.spendingLimit -ne "On") {
    throw "Requires enabled Azure for Students with spending limit On."
}
$region = "centralindia"
$size = "Standard_D4s_v4"
# SKU discovery does not enforce the subscription-level region policy.
$assignments = Invoke-Az policy assignment list --scope "/subscriptions/$subscription" --disable-scope-strict-match -o json | ConvertFrom-Json
$regionalPolicy = $assignments | Where-Object { $_.name -eq "sys.regionrestriction" }
if (-not $regionalPolicy -or $regionalPolicy.parameters.listOfAllowedLocations.value -notcontains $region) {
    throw "Cannot confirm approved region in subscription policy. No resources created."
}
$address = $null
if ($SshCidr -notmatch '^([0-9.]+)/32$' -or -not [Net.IPAddress]::TryParse($Matches[1], [ref]$address) -or $address.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork) {
    throw "Supply your current public IPv4 with /32; never use 0.0.0.0/0."
}
if ($address.ToString() -eq "0.0.0.0") { throw "Invalid SSH address." }
if (-not (Test-Path -LiteralPath $PublicKey -PathType Leaf)) { throw "Generate the SSH key first (see docs/AZURE_DEPLOYMENT.md)." }
$sku = Invoke-Az vm list-skus --subscription $subscription --location $region --resource-type virtualMachines --size $size -o json | ConvertFrom-Json
if (-not ($sku | Where-Object name -eq $size)) { throw "Approved SKU is no longer available to this subscription." }
$quota = Invoke-Az vm list-usage --subscription $subscription --location $region -o json | ConvertFrom-Json
$family = ($sku | Where-Object name -eq $size | Select-Object -First 1).family
foreach ($name in @("cores",$family)) {
    $q = $quota | Where-Object {$_.name.value -eq $name}
    if (-not $q -or ($q.limit - $q.currentValue) -lt 4) { throw "Insufficient quota: $name" }
}
$groupExists = (Invoke-Az group exists --subscription $subscription --name $Group) -eq "true"
if ($groupExists) {
    if (-not $ReuseEmptyGroup) { throw "Resource group exists; use -ReuseEmptyGroup only for the empty group from the failed attempt." }
    $existing = Invoke-Az group show --subscription $subscription --name $Group -o json | ConvertFrom-Json
    $items = Invoke-Az resource list --subscription $subscription -g $Group -o json | ConvertFrom-Json
    if ($existing.tags.project -ne "legacy-java-modernizer" -or $existing.tags.purpose -ne "student-demo" -or @($items | Where-Object { $_ }).Count -ne 0) {
        throw "Existing group is not the expected empty Modernizer group; no changes made."
    }
    Write-Host "Reusing verified empty group metadata; all new resources will be in Central India."
}
$label = "modernizer-" + [guid]::NewGuid().ToString("N").Substring(0,12)
Write-Host "Proposed: Central India / D4s_v4 / 64 GiB Standard SSD / Standard IPv4. Estimated USD 10.95 for first month with 10 hours compute, plus variable charges."
Write-Host "SSH limited to $SshCidr. API ports remain closed until acceptance."
$answer = Read-Host "Type CREATE to provision the approved resources"
if ($answer -cne "CREATE") { throw "Cancelled, nothing created." }
try {
    if (-not $groupExists) { Invoke-Az group create --subscription $subscription --name $Group --location $region --tags project=legacy-java-modernizer purpose=student-demo -o none }
    Invoke-Az network nsg create --subscription $subscription -g $Group -n "$Vm-nsg" -l $region -o none
    Invoke-Az network nsg rule create --subscription $subscription -g $Group --nsg-name "$Vm-nsg" -n owner-ssh --priority 100 --direction Inbound --access Allow --protocol Tcp --source-address-prefixes $SshCidr --source-port-ranges '*' --destination-address-prefixes '*' --destination-port-ranges 22 -o none
    Invoke-Az network vnet create --subscription $subscription -g $Group -n "$Vm-vnet" -l $region --address-prefixes 10.37.0.0/16 --subnet-name runner --subnet-prefixes 10.37.1.0/24 -o none
    Invoke-Az network public-ip create --subscription $subscription -g $Group -n "$Vm-ip" -l $region --sku Standard --allocation-method Static --version IPv4 --dns-name $label -o none
    Invoke-Az network nic create --subscription $subscription -g $Group -n "$Vm-nic" -l $region --vnet-name "$Vm-vnet" --subnet runner --network-security-group "$Vm-nsg" --public-ip-address "$Vm-ip" -o none
    Invoke-Az vm create --subscription $subscription -g $Group -n $Vm -l $region --nics "$Vm-nic" --image Canonical:ubuntu-24_04-lts:server:latest --size $size --admin-username azureoperator --authentication-type ssh --ssh-key-values $PublicKey --storage-sku StandardSSD_LRS --os-disk-size-gb 64 --os-disk-delete-option Delete --nic-delete-option Delete -o none
    # Daily 21:00 India time; owner must stop sooner when work is done.
    Invoke-Az vm auto-shutdown --subscription $subscription -g $Group -n $Vm --location $region --time 1530 -o none
    # Inventory is deliberate: no NAT gateway, bastion, backup, GPU or paid monitoring.
    Invoke-Az resource list --subscription $subscription -g $Group --query "[].{Name:name,Type:type}" -o table
    Invoke-Az network public-ip show --subscription $subscription -g $Group -n "$Vm-ip" --query "{IP:ipAddress,DNS:dnsSettings.fqdn}" -o table
    Write-Host "VM is running and consuming credit. Continue setup now, or deallocate it."
} catch {
    Write-Warning "Provisioning incomplete. Attempting deallocation of the dedicated VM if created. Disk/IP may still accrue charges."
    & az vm deallocate --subscription $subscription -g $Group -n $Vm --only-show-errors -o none
    throw
}
