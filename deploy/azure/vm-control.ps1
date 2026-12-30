# Owner only. Uses local Azure CLI authentication; never distribute Azure credentials.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidateSet("Status","Start","Deallocate","PublishHttps","CloseHttps","Inventory","UpdateSsh")][string]$Action,
    [string]$Group = "rg-modernizer-demo",
    [string]$Vm = "modernizer-demo",
    [string]$SshCidr
)
$ErrorActionPreference = "Stop"
function Invoke-Az { & az @args; if ($LASTEXITCODE -ne 0) { throw "Azure CLI command failed." } }
$subscription = Invoke-Az account show --query id -o tsv
$policy = Invoke-Az rest --method get --url "https://management.azure.com/subscriptions/${subscription}?api-version=2022-12-01" -o json | ConvertFrom-Json
if ($policy.displayName -ne "Azure for Students") { throw "Wrong subscription." }
if ($Action -in @("Start","PublishHttps") -and ($policy.state -ne "Enabled" -or $policy.subscriptionPolicies.spendingLimit -ne "On")) {
    throw "Spending protection must be On."
}
switch ($Action) {
    "Start" {
        if ((Read-Host "Type START to consume student credits") -cne "START") { return }
        Invoke-Az vm start --subscription $subscription -g $Group -n $Vm -o none
    }
    "Deallocate" {
        Write-Host "Accepted jobs may be interrupted; close admission and download reports first."
        if ((Read-Host "Type DEALLOCATE to stop compute billing") -cne "DEALLOCATE") { return }
        Invoke-Az vm deallocate --subscription $subscription -g $Group -n $Vm -o none
    }
    "PublishHttps" {
        if ((Read-Host "Confirm verified private runner and approved Caddy config by typing PUBLISH") -cne "PUBLISH") { return }
        Invoke-Az network nsg rule create --subscription $subscription -g $Group --nsg-name "$Vm-nsg" -n public-https --priority 110 --direction Inbound --access Allow --protocol Tcp --source-address-prefixes Internet --source-port-ranges '*' --destination-address-prefixes '*' --destination-port-ranges 80 443 -o none
    }
    "CloseHttps" {
        Invoke-Az network nsg rule delete --subscription $subscription -g $Group --nsg-name "$Vm-nsg" -n public-https
    }
    "UpdateSsh" {
        $address = $null
        if ($SshCidr -notmatch '^([0-9.]+)/32$' -or -not [Net.IPAddress]::TryParse($Matches[1], [ref]$address) -or $address.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork -or $address.ToString() -eq "0.0.0.0") { throw "Provide current public IPv4 /32." }
        Invoke-Az network nsg rule update --subscription $subscription -g $Group --nsg-name "$Vm-nsg" -n owner-ssh --source-address-prefixes $SshCidr -o none
    }
    "Inventory" {
        Invoke-Az resource list --subscription $subscription -g $Group --query "[].{Name:name,Type:type}" -o table
        Invoke-Az network nsg rule list --subscription $subscription -g $Group --nsg-name "$Vm-nsg" -o table
        return
    }
}
Invoke-Az vm show --subscription $subscription -g $Group -n $Vm -d --query powerState -o tsv
Invoke-Az network public-ip show --subscription $subscription -g $Group -n "$Vm-ip" --query "{IP:ipAddress,DNS:dnsSettings.fqdn}" -o table
