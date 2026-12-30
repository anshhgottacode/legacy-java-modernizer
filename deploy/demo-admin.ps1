# Administrative client. Never enter admin credentials into the public website.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)]
    [ValidateSet("State","Open","Delegate","RevokeDelegation","Issue","Revoke","Disable","Audit")]
    [string]$Action,
    [string]$ApiUrl = "http://localhost:8080/api",
    [ValidateRange(1,480)][int]$Minutes = 120,
    [ValidateRange(1,20)][int]$MaxRuns = 3,
    [ValidateSet("spring-petclinic","legacy-employee-crud","legacy-security-portal","legacy-jdk8-apis")]
    [string]$Repository = "spring-petclinic",
    [string]$RepositoryUrl,
    [string]$CommitSha,
    [ValidateSet("hybrid","openrewrite-only","llm-only")][string]$Mode = "hybrid",
    [ValidateRange(0,3)][int]$MaxRetries = 3,
    [guid]$GrantId
)

$ErrorActionPreference = "Stop"
$base = $ApiUrl.TrimEnd("/")
$uri = [uri]$base
if (-not $uri.IsAbsoluteUri -or $uri.AbsolutePath -ne "/api" -or $uri.UserInfo -or $uri.Query -or $uri.Fragment -or
    ($uri.Scheme -ne "https" -and -not ($uri.Scheme -eq "http" -and $uri.IsLoopback))) {
    throw "Use the trusted runner's HTTPS /api URL, or HTTP loopback for local development."
}
if ($RepositoryUrl -or $CommitSha) {
    if ($Action -ne "Issue" -or -not $RepositoryUrl -or -not $CommitSha -or $PSBoundParameters.ContainsKey("Repository")) {
        throw "For an external grant, use -Action Issue with both -RepositoryUrl and -CommitSha (not -Repository)."
    }
    if ($CommitSha -cnotmatch '^[0-9a-fA-F]{40}$' -or $CommitSha -eq ("0" * 40)) {
        throw "Provide the approved full 40-character Git commit SHA."
    }
}
if ($Action -eq "Revoke" -and (-not $GrantId -or $GrantId -eq [guid]::Empty)) { throw "Provide -GrantId for a grant revocation." }

$secureKey = Read-Host "Enter your private administrator credential for $base" -AsSecureString
$key = [System.Net.NetworkCredential]::new("", $secureKey).Password
if ($key -cnotmatch '^[0-9a-f]{64}$') { throw "Administrator credentials are 64 lowercase hexadecimal characters." }

$path = switch ($Action) {
    State { "/admin/state" }
    Open { "/admin/window" }
    Delegate { "/admin/delegation" }
    RevokeDelegation { "/admin/delegation/revoke" }
    Issue { "/admin/grants" }
    Revoke { "/admin/grants/$GrantId/revoke" }
    Disable { "/admin/disable" }
    Audit { "/admin/audit" }
}
$request = @{
    Uri = "$base$path"
    Headers = @{ Authorization = "Bearer $key" }
    Method = $(if ($Action -in @("State","Audit")) { "GET" } else { "POST" })
    MaximumRedirection = 0
    TimeoutSec = 20
}
if ($Action -in @("Open","Delegate")) {
    $request.ContentType = "application/json"
    $request.Body = @{ minutes = $Minutes; maxRuns = $MaxRuns } | ConvertTo-Json -Compress
} elseif ($Action -eq "Issue") {
    $request.ContentType = "application/json"
    if ($RepositoryUrl) {
        # The server validates/canonicalizes the exact repository and revision. No Git operation here.
        $request.Body = @{ repositoryType = "external"; repositoryUrl = $RepositoryUrl; commitSha = $CommitSha; mode = $Mode; maxRetries = $MaxRetries } | ConvertTo-Json -Compress
    } else {
        $request.Body = @{ repository = $Repository; mode = $Mode; maxRetries = $MaxRetries } | ConvertTo-Json -Compress
    }
}
try {
    # Issue intentionally returns a raw guest token once; do not save or transcript this output.
    Invoke-RestMethod @request
} finally {
    $request.Headers.Clear()
    Remove-Variable key, secureKey -ErrorAction SilentlyContinue
}
