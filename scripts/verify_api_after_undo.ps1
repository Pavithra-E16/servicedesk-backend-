<#
  Smoke test after undoing V15-V17. Read-only unless you pass -CreateTicket.
  Usage:  .\scripts\verify_api_after_undo.ps1 -Token "<JWT from POST /api/auth/login>" [-ProjectId 3] [-CustomerId 4] [-GroupId 3] [-CreateTicket]
  It prints one line per call: HTTP status, and flags any "Invalid column" error.
#>
param(
  [Parameter(Mandatory)] [string] $Token,
  [string] $Base = "http://localhost:8080",
  [int] $ProjectId = 3, [int] $CustomerId = 4, [int] $GroupId = 3,
  [switch] $CreateTicket
)
$h = @{ Authorization = "Bearer $Token" }
function Hit($label, $method, $path, $body = $null) {
  try {
    $args = @{ Uri = "$Base$path"; Method = $method; Headers = $h; UseBasicParsing = $true; ErrorAction = 'Stop' }
    if ($body) { $args.Body = ($body | ConvertTo-Json -Depth 5); $args.ContentType = 'application/json' }
    $r = Invoke-WebRequest @args
    "{0,-34} {1} {2}" -f $label, [int]$r.StatusCode, $(if ($r.Content -match 'Invalid column') { 'INVALID COLUMN!' } else { 'ok' })
    return ($r.Content | ConvertFrom-Json)
  } catch {
    $code = [int]$_.Exception.Response.StatusCode
    "{0,-34} {1} FAILED {2}" -f $label, $code, $_.ErrorDetails.Message
  }
}
$p = "/api/projects/$ProjectId"
Hit "customers list"            GET "$p/customers" | Out-Null
Hit "customer detail"           GET "$p/customers/$CustomerId" | Out-Null
Hit "customer groups"           GET "$p/customers/$CustomerId/application-groups" | Out-Null
Hit "group detail"              GET "$p/application-groups/$GroupId" | Out-Null
Hit "group applications"        GET "$p/application-groups/$GroupId/applications" | Out-Null
Hit "ticket form options"       GET "$p/ticket-form/application-options" | Out-Null
if ($CreateTicket) {
  $t = Hit "create ticket with group" POST "$p/incidents" @{
    incidentDate = (Get-Date -Format 'yyyy-MM-dd'); summary = 'TEST - post-rollback check (safe to close)';
    description = 'Created by verify_api_after_undo.ps1'; usersImpacted = 1; priority = 'P2';
    customerContext = @{ applicationGroupId = $GroupId } }
  if ($t) { "created ticket id=$($t.id) number=$($t.ticketNumber)" }
}
