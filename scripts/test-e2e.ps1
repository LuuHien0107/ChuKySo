$ErrorActionPreference = "Stop"
$BaseUrl = if ($env:DSS_BASE_URL) { $env:DSS_BASE_URL } else { "http://localhost:8080" }
$PdfPath = Join-Path $PSScriptRoot "..\test-valid.pdf"
if (-not (Test-Path $PdfPath)) {
    $PdfPath = Join-Path $PSScriptRoot "..\test-sample.pdf"
}

function Wait-ForService {
    param([string]$Url, [int]$MaxAttempts = 60)
    for ($i = 1; $i -le $MaxAttempts; $i++) {
        try {
            $r = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 5
            if ($r.StatusCode -eq 200) { return $true }
        } catch {}
        Write-Host "  Waiting for $Url ... ($i/$MaxAttempts)"
        Start-Sleep -Seconds 5
    }
    return $false
}

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw "FAIL: $Message" }
    Write-Host "PASS: $Message" -ForegroundColor Green
}

Write-Host "=== DSS E2E Test ===" -ForegroundColor Cyan
Write-Host "Base URL: $BaseUrl"

Write-Host "`n[1] Health checks..."
Assert-True (Wait-ForService "http://localhost:8082/actuator/health") "core-service health"
Assert-True (Wait-ForService "http://localhost:8081/actuator/health") "api-service health"
Assert-True (Wait-ForService "http://localhost:8080/actuator/health") "api-gateway health"
Assert-True (Wait-ForService "http://localhost:5174/") "frontend"

$suffix = Get-Random -Maximum 999999
$username = "testuser$suffix"
$email = "test$suffix@example.com"
$password = "TestPass123!"

Write-Host "`n[2] Register..."
$registerBody = @{ username = $username; email = $email; password = $password } | ConvertTo-Json
$register = Invoke-RestMethod -Uri "$BaseUrl/api/auth/register" -Method Post -Body $registerBody -ContentType "application/json"
Assert-True ($null -ne $register.userId) "register returns userId"
Assert-True ($register.pin -match '^\d{6}$') "register returns 6-digit PIN"
$pin = $register.pin
$userId = $register.userId
Write-Host "  userId=$userId pin=$pin"

Write-Host "`n[3] Login..."
$loginBody = @{ username = $username; password = $password } | ConvertTo-Json
$login = Invoke-RestMethod -Uri "$BaseUrl/api/auth/login" -Method Post -Body $loginBody -ContentType "application/json"
Assert-True ($null -ne $login.token) "login returns JWT token"
$token = $login.token
$headers = @{ Authorization = "Bearer $token" }

Write-Host "`n[4] Upload PDF..."
Assert-True (Test-Path $PdfPath) "test PDF file exists"
$uploadUri = "$BaseUrl/api/documents/upload"
$upload = curl.exe -s -X POST $uploadUri `
    -H "Authorization: Bearer $token" `
    -F "file=@$PdfPath" | ConvertFrom-Json
Assert-True ($null -ne $upload.id) "upload returns document id"
$docId = $upload.id
Assert-True ($upload.status -eq "UPLOADED") "document status is UPLOADED"
Write-Host "  documentId=$docId"

Write-Host "`n[5] List documents..."
$list = Invoke-RestMethod -Uri "$BaseUrl/api/documents" -Headers $headers
Assert-True ($list.Count -ge 1) "list returns at least one document"
$found = $list | Where-Object { $_.id -eq $docId }
Assert-True ($null -ne $found) "uploaded document appears in list"

Write-Host "`n[6] Request signing..."
$signBody = @{ documentIds = @($docId); pin = $pin } | ConvertTo-Json
$sign = Invoke-RestMethod -Uri "$BaseUrl/api/documents/sign" -Method Post -Headers $headers -Body $signBody -ContentType "application/json"
Assert-True ($null -ne $sign.traceId) "sign returns traceId"
Assert-True ($sign.status -eq "PENDING") "sign status is PENDING"
$traceId = $sign.traceId
Write-Host "  traceId=$traceId"

Write-Host "`n[7] Poll signing status..."
$finalStatus = $null
for ($i = 1; $i -le 30; $i++) {
    $status = Invoke-RestMethod -Uri "$BaseUrl/api/documents/status/$traceId" -Headers $headers
    Write-Host "  attempt $i : $($status.status)"
    if ($status.status -in @("COMPLETED", "FAILED")) {
        $finalStatus = $status
        break
    }
    Start-Sleep -Seconds 2
}
Assert-True ($null -ne $finalStatus) "signing completed within timeout"
Assert-True ($finalStatus.status -eq "COMPLETED") "signing status is COMPLETED (error: $($finalStatus.errorMessage))"

Write-Host "`n[8] Download signed PDF..."
$outFile = Join-Path $env:TEMP "dss-signed-$suffix.pdf"
Invoke-WebRequest -Uri "$BaseUrl/api/documents/$docId/download" -Headers $headers -OutFile $outFile
Assert-True (Test-Path $outFile) "signed PDF downloaded"
$bytes = [System.IO.File]::ReadAllBytes($outFile)
$header = [System.Text.Encoding]::ASCII.GetString($bytes[0..4])
Assert-True ($header.StartsWith("%PDF")) "downloaded file is valid PDF"
Write-Host "  saved to $outFile ($($bytes.Length) bytes)"

Write-Host "`n[9] Unauthorized access..."
try {
    Invoke-RestMethod -Uri "$BaseUrl/api/documents" -ErrorAction Stop
    throw "FAIL: unauthenticated request should be rejected"
} catch {
    $statusCode = $_.Exception.Response.StatusCode.value__
    Assert-True ($statusCode -eq 401) "unauthenticated list returns 401"
}

Write-Host "`n=== ALL TESTS PASSED ===" -ForegroundColor Green
