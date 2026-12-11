<#
.SYNOPSIS
    Cau hinh ha tang Windows Server cho mo hinh Kepware DLP:
      1. Tao System DSN 32-bit "psqlODBC" (driver PostgreSQL Unicode(x86)) tro toi kepware_iot
      2. Test ket noi ODBC 32-bit truc tiep tu PowerShell 32-bit
      3. Tao thu muc Store & Forward cho Kepware DataLogger
      4. Cau hinh Mosquitto persistence=true (mosquitto.db) + max_queued_messages=50000 va restart service

.NOTES
    Chay bang PowerShell (Run as Administrator):
      powershell -ExecutionPolicy Bypass -File .\scripts\setup-infra-admin.ps1
#>

param(
    [string]$DsnName = "psqlODBC",
    [string]$PgHost = "127.0.0.1",
    [int]$PgPort = 5432,
    [string]$PgDatabase = "kepware_iot",
    [string]$PgUser = "postgres",
    [string]$PgPassword = "postgres",
    [string]$StoreForwardDir = "C:\ProgramData\Kepware\DataLogger_StoreAndForward",
    [string]$MosquittoConfPath = "C:\Program Files\mosquitto\mosquitto.conf",
    [string]$MosquittoDataDir = "C:\ProgramData\Mosquitto\data"
)

$ErrorActionPreference = "Stop"

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Error "Script nay can quyen Administrator de tao System DSN 32-bit va cau hinh Mosquitto. Hay mo PowerShell bang 'Run as Administrator' roi chay lai!"
    exit 1
}

Write-Host "=== [1/4] Tao System DSN 32-bit '$DsnName' (PostgreSQL Unicode(x86)) ===" -ForegroundColor Cyan
$existingDsn = Get-OdbcDsn -Name $DsnName -DsnType System -Platform "32-bit" -ErrorAction SilentlyContinue
if ($existingDsn) {
    Write-Host "Da ton tai System DSN 32-bit '$DsnName' -> Xoa va tao lai cho chuan..."
    Remove-OdbcDsn -Name $DsnName -DsnType System -Platform "32-bit"
}

$driverName = "PostgreSQL Unicode(x86)"
$driverCheck = Get-OdbcDriver -Name $driverName -Platform "32-bit" -ErrorAction SilentlyContinue
if (-not $driverCheck) {
    Write-Error "Khong tim thay driver ODBC 32-bit '$driverName'. Hay cai psqlODBC 32-bit truoc."
    exit 1
}

Add-OdbcDsn -Name $DsnName `
    -DriverName $driverName `
    -DsnType System `
    -Platform "32-bit" `
    -SetPropertyValue @(
        "Servername=$PgHost",
        "Port=$PgPort",
        "Database=$PgDatabase",
        "Username=$PgUser",
        "Password=$PgPassword",
        "Sslmode=disable",
        "BoolsAsChar=0",
        "TrueIsMinus1=0",
        "UseDeclareFetch=0",
        "MaxVarcharSize=512"
    )

Write-Host "Da tao System DSN 32-bit '$DsnName' thanh cong." -ForegroundColor Green

Write-Host "`n=== [2/4] Test ket noi ODBC 32-bit bang PowerShell x86 ===" -ForegroundColor Cyan
$ps86 = "$env:WINDIR\SysWOW64\WindowsPowerShell\v1.0\powershell.exe"
$testScript = @"
`$conn = New-Object System.Data.Odbc.OdbcConnection("DSN=$DsnName;UID=$PgUser;PWD=$PgPassword;")
`$conn.Open()
`$cmd = `$conn.CreateCommand()
`$cmd.CommandText = "SELECT current_database(), now() AT TIME ZONE 'UTC'"
`$reader = `$cmd.ExecuteReader()
if (`$reader.Read()) {
    Write-Host ("ODBC 32-bit OK -> DB=" + `$reader.GetString(0) + ", UTC=" + `$reader.GetValue(1))
}
`$conn.Close()
"@
$encodedTest = [Convert]::ToBase64String([System.Text.Encoding]::Unicode.GetBytes($testScript))
& $ps86 -NoProfile -OutputFormat Text -EncodedCommand $encodedTest
if ($LASTEXITCODE -ne 0) {
    Write-Error "Test ket noi ODBC 32-bit that bai!"
    exit 1
}

Write-Host "`n=== [3/4] Tao thu muc Store & Forward cho Kepware DataLogger ===" -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $StoreForwardDir | Out-Null
# Cap quyen ghi cho LocalSystem / Users de KEPServerEXV6 ghi file .bin khong bi loi permission
icacls $StoreForwardDir /grant "Users:(OI)(CI)M" /T | Out-Null
Write-Host "Store & Forward directory ready: $StoreForwardDir" -ForegroundColor Green

Write-Host "`n=== [4/4] Cau hinh Mosquitto (persistence=true, max_queued_messages=50000) ===" -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $MosquittoDataDir | Out-Null
icacls $MosquittoDataDir /grant "Users:(OI)(CI)M" /T | Out-Null

if (Test-Path $MosquittoConfPath) {
    $backupPath = "$MosquittoConfPath.bak.$(Get-Date -Format 'yyyyMMdd-HHmmss')"
    Copy-Item $MosquittoConfPath $backupPath -Force
    Write-Host "Da backup mosquitto.conf cu tai: $backupPath"
}

$mosqDataForwardSlash = ($MosquittoDataDir -replace '\\', '/') + "/"
$mosquittoConfig = @"
# Managed by kepware-iot-service DLP setup
listener 1883 0.0.0.0
allow_anonymous true

# Disk persistence (de chong mat tin khi Mosquitto restart hoac Java Consumer chet)
persistence true
persistence_location $mosqDataForwardSlash
persistence_file mosquitto.db
autosave_interval 5
autosave_on_changes false

# Queue cho QoS 1 persistent session (cleanSession=false)
max_queued_messages 50000
max_inflight_messages 100
persistent_client_expiration 7d

# Logging
log_dest file C:/ProgramData/Mosquitto/mosquitto.log
log_type error
log_type warning
log_type notice
"@

Set-Content -Path $MosquittoConfPath -Value $mosquittoConfig -Encoding ASCII
Write-Host "Da ghi $MosquittoConfPath"

Restart-Service -Name mosquitto -Force
Start-Sleep -Seconds 2
$svc = Get-Service -Name mosquitto
Write-Host "Mosquitto status: $($svc.Status)" -ForegroundColor Green

Write-Host "`n=== HOAN TAT SETUP HA TANG ===" -ForegroundColor Green
Write-Host "1. System DSN 32-bit: $DsnName -> $PgHost`:$PgPort/$PgDatabase"
Write-Host "2. Store & Forward Dir: $StoreForwardDir (Max 2047 MB cau hinh trong Kepware UI)"
Write-Host "3. Mosquitto: persistence=true ($mosqDataForwardSlash`mosquitto.db), max_queued_messages=50000"
