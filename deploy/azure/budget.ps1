# Optional if supported by the student billing scope. Alerts only, never paid action groups.
[CmdletBinding()]
param([string]$Group = "rg-modernizer-demo",[ValidateRange(100,9291)][int]$AmountInr = 1200)
$ErrorActionPreference = "Stop"
$subscription = az account show --query id -o tsv
if ($LASTEXITCODE -ne 0) { throw "Sign in locally." }
$policy = az rest --method get --url "https://management.azure.com/subscriptions/${subscription}?api-version=2022-12-01" -o json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $policy.displayName -ne "Azure for Students" -or $policy.subscriptionPolicies.spendingLimit -ne "On") { throw "Wrong subscription or protection off." }
$email = Read-Host "Owner email for cost alerts"
if ($email -notmatch '^[^\s@]+@[^\s@]+\.[^\s@]+$') { throw "Invalid email." }
$month = [DateTime]::UtcNow.ToString("yyyy-MM") + "-01"
$notifications = @{}
foreach ($threshold in @(50,80,100)) {
    $notifications["Actual$threshold"] = @{enabled=$true;operator="GreaterThanOrEqualTo";threshold=$threshold;thresholdType="Actual";contactEmails=@($email)}
}
$body = @{properties=@{category="Cost";amount=$AmountInr;timeGrain="Monthly";timePeriod=@{startDate=$month;endDate="2027-12-01"};notifications=$notifications}}
$temp = [IO.Path]::GetTempFileName()
try {
    [IO.File]::WriteAllText($temp,($body | ConvertTo-Json -Depth 8),[Text.UTF8Encoding]::new($false))
    $url = "https://management.azure.com/subscriptions/$subscription/resourceGroups/$Group/providers/Microsoft.Consumption/budgets/modernizer-monthly?api-version=2023-05-01"
    az rest --method put --url $url --body "@$temp" --headers "Content-Type=application/json" --query "{Budget:properties.amount,TimeGrain:properties.timeGrain}" -o table
    if ($LASTEXITCODE -ne 0) { throw "Budget unavailable; use portal Cost Management if supported. Monitor credits manually; do not upgrade." }
} finally { Remove-Item -LiteralPath $temp -Force }
