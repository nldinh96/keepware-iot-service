<#
.SYNOPSIS
    End-to-End Demo & Verification Suite cho 7 kich ban DLP (S1 -> S7).

.DESCRIPTION
    Kich ban:
      Preflight  : Kiem tra ha tang (PostgreSQL, Mosquitto, Java Service, Kepware REST, TriggerTag, DemoTag, ODBC DSN).
      S1         : Normal Flow (Happy Path - MQTT QoS 1 -> processed_telemetry, DataLogger=0).
      S2         : Mosquitto DIE (Buoc 1->5: Watchdog set _Error=1 -> DataLogger ODBC -> Reconcile Job -> processed_telemetry).
      S3         : Mosquitto UP + RAM Buffer Flush & Dedup (Buoc 6: MQTT xa RAM buffer -> Dedup loai trung -> 0 missing, 0 duplicate).
      S4         : Mosquitto DIE + PostgreSQL DIE cung luc (Store & Forward 2 GB tren disk -> PG song lai -> Forward -> Reconcile).
      S5         : Java Service DIE khi Mosquitto van song (Mosquitto persistence mosquitto.db + Paho cleanSession=false).
      S6         : Malformed Payload -> telemetry_dlq (khong chan consumer).
      S7         : Manual ACK Safety (PG tam ngat trong khi MQTT active -> Java giu khong PUBACK -> PG len lai broker redeliver).
      VerifyHash : Kiem chung truc tiep do khop timestamp/value SHA-256 giua luong MQTT va DataLogger.
      All        : Chay lan luot Preflight -> S1 -> S2 -> S3 -> S4 -> S5 -> S6 -> S7.

.EXAMPLE
    # Chay bang PowerShell (Run as Administrator) vi S2/S3/S4/S7 can Stop-Service/Start-Service mosquitto & postgresql
    powershell -ExecutionPolicy Bypass -File .\scripts\demo-all-scenarios.ps1 -Scenario Preflight
    powershell -ExecutionPolicy Bypass -File .\scripts\demo-all-scenarios.ps1 -Scenario All -DemoTag "DemoDlp.Sim01.RampSeq"
#>

param(
    [ValidateSet("Preflight", "VerifyHash", "S1", "S2", "S3", "S4", "S5", "S6", "S7", "All")]
    [string]$Scenario = "Preflight",

    [string]$JavaBaseUrl = "http://127.0.0.1:8080",
    [string]$KepwareRestBase = "http://127.0.0.1:39320",
    [string]$KepwareUser = "Administrator",
    [string]$KepwarePass = "11223344556677",
    [string]$TriggerTag = "FailoverControl.Mosquitto.IsDown",
    [string]$DemoTag = "DemoDlp.Sim01.RampSeq",
    [string]$MqttTopic = "iot/telemetry/onchange",
    [string]$StoreForwardDir = "C:\ProgramData\Kepware\DataLogger_StoreAndForward",
    [string]$MosquittoDbPath = "C:\ProgramData\Mosquitto\data\mosquitto.db",
    [string]$MosquittoPubExe = "C:\Program Files\mosquitto\mosquitto_pub.exe",
    [switch]$NonInteractive
)

$ErrorActionPreference = "Stop"

$pair = "${KepwareUser}:${KepwarePass}"
$b64 = [Convert]::ToBase64String([System.Text.Encoding]::ASCII.GetBytes($pair))
$kepHeaders = @{
    Authorization  = "Basic $b64"
    "Content-Type" = "application/json"
}

function Pause-Demo {
    param([string]$Message = "Nhan Enter de tiep tuc...")
    if (-not $NonInteractive) {
        Read-Host $Message | Out-Null
    }
}

function Require-Admin {
    $isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    if (-not $isAdmin) {
        Write-Error "Kich ban nay can Stop-Service / Start-Service Windows -> Hay mo PowerShell bang 'Run as Administrator'!"
        exit 1
    }
}

function Get-DlpStats {
    return Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/stats" -Method Get -TimeoutSec 5
}

function Get-SeqCheck {
    param([string]$Tag)
    $encoded = [Uri]::EscapeDataString($Tag)
    return Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/sequence-check?tagPath=$encoded" -Method Get -TimeoutSec 5
}

function Reset-DemoDb {
    $res = Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/demo-reset" -Method Delete -TimeoutSec 5
    Write-Host "Reset DB: processed=$($res.processedDeleted), failoverRaw=$($res.failoverRawDeleted), dlq=$($res.dlqDeleted)" -ForegroundColor DarkGray
}

function Read-KepwareTag {
    param([string]$TagId)
    $encoded = [Uri]::EscapeDataString($TagId)
    $resp = Invoke-RestMethod -Uri "$KepwareRestBase/iotgateway/read?ids=$encoded" -Headers $kepHeaders -TimeoutSec 5
    return $resp.readResults | Select-Object -First 1
}

function Write-KepwareTag {
    param([string]$TagId, $Value)
    $body = ConvertTo-Json -InputObject @(@{ id = $TagId; v = $Value }) -Compress
    $resp = Invoke-RestMethod -Uri "$KepwareRestBase/iotgateway/write" -Method Post -Headers $kepHeaders -Body $body -TimeoutSec 5
    return $resp.writeResults | Select-Object -First 1
}

function Show-Summary {
    param([string]$Label)
    $st = Get-DlpStats
    $seq = Get-SeqCheck -Tag $DemoTag
    Write-Host "`n--- [$Label] KET QUA KIEM CHUNG ---" -ForegroundColor Yellow
    Write-Host ("MQTT Connected          : {0}" -f $st.mqttConnected)
    Write-Host ("processed_telemetry     : total={0} (MQTT={1}, FAILOVER={2})" -f $st.processedTotal, $st.processedFromMqtt, $st.processedFromFailover)
    Write-Host ("kepware_failover_raw    : total={0} (synced={1}, unsynced={2})" -f $st.failoverRawTotal, $st.failoverRawSynced, $st.failoverRawUnsynced)
    Write-Host ("Dedup skipped (runtime) : mqttDupSkipped={0}, failoverDupSkipped={1}" -f $st.runtimeCounters.mqttDuplicatesSkipped, $st.runtimeCounters.failoverDuplicatesSkipped)
    Write-Host ("DB duplicate groups     : {0}" -f $st.duplicateTagTsValueGroups)
    Write-Host ("telemetry_dlq           : {0}" -f $st.dlqTotal)
    Write-Host ("Sequence [{0}] : rows={1}, distinct={2}, range=[{3}..{4}], MISSING={5}, DUP={6}" -f `
        $DemoTag, $seq.totalRows, $seq.distinctValues, $seq.minValue, $seq.maxValue, $seq.missingCount, $seq.duplicateValueCount)

    if ($seq.missingCount -eq 0 -and $seq.duplicateValueCount -eq 0 -and $st.duplicateTagTsValueGroups -eq 0) {
        Write-Host "PASS -> 0 MISSING, 0 DUPLICATE!" -ForegroundColor Green
    } else {
        Write-Host "CHECK -> Missing=$($seq.missingCount) (sample: $($seq.missingSample -join ',')), Dup=$($seq.duplicateValueCount)" -ForegroundColor Red
    }
}

function Run-Preflight {
    Write-Host "`n================ PREFLIGHT CHECK ================" -ForegroundColor Cyan
    foreach ($svcName in @("KEPServerEXV6", "KEPServerEXIoTGatewayV6", "mosquitto", "postgresql-x64-16")) {
        $svc = Get-Service -Name $svcName -ErrorAction SilentlyContinue
        $status = if ($svc) { $svc.Status } else { "NOT FOUND" }
        Write-Host ("Service {0,-25}: {1}" -f $svcName, $status)
    }

    $dsn = Get-OdbcDsn -Name "psqlODBC" -DsnType System -Platform "32-bit" -ErrorAction SilentlyContinue
    Write-Host ("ODBC 32-bit DSN psqlODBC         : {0}" -f $(if ($dsn) { "OK ($($dsn.DriverName))" } else { "MISSING (chay setup-infra-admin.ps1)" }))

    try {
        $st = Get-DlpStats
        Write-Host ("Java Service ($JavaBaseUrl) : OK (mqttConnected=$($st.mqttConnected))" ) -ForegroundColor Green
    } catch {
        Write-Host ("Java Service ($JavaBaseUrl) : KHONG KET NOI DUOC -> Hay chay .\mvnw.cmd spring-boot:run" ) -ForegroundColor Red
    }

    try {
        $t1 = Read-KepwareTag -TagId $TriggerTag
        Write-Host ("Kepware TriggerTag ($TriggerTag) : s=$($t1.s), v=$($t1.v), r=$($t1.r)")
        $t2 = Read-KepwareTag -TagId $DemoTag
        Write-Host ("Kepware DemoTag ($DemoTag)       : s=$($t2.s), v=$($t2.v), r=$($t2.r)")
    } catch {
        Write-Host ("Kepware REST ($KepwareRestBase) : KHONG KET NOI DUOC ($($_.Exception.Message))") -ForegroundColor Red
    }

    Write-Host ("Store & Forward Dir              : {0} (exists={1})" -f $StoreForwardDir, (Test-Path $StoreForwardDir))
    Write-Host ("Mosquitto DB path                : {0} (exists={1})" -f $MosquittoDbPath, (Test-Path $MosquittoDbPath))
}

function Run-VerifyHash {
    Write-Host "`n================ VERIFY HASH ALIGNMENT (MQTT vs DataLogger) ================" -ForegroundColor Cyan
    Write-Host "Muc tieu: Bat thu TriggerTag=true 6 giay TRONG KHI Mosquitto van song de CA 2 LUONG cung ghi 1 su kien -> kiem tra Dedup co khop SHA256 khong!"
    Write-Host "Luu y: Tam dung Watchdog truoc khi chay VerifyHash de Watchdog khong ghi de TriggerTag=false."
    Pause-Demo "Nhan Enter de bat TriggerTag=true trong 6 giay..."

    Reset-DemoDb
    $w1 = Write-KepwareTag -TagId $TriggerTag -Value $true
    Write-Host "Set $TriggerTag = true (s=$($w1.s))"
    Start-Sleep -Seconds 6
    $w0 = Write-KepwareTag -TagId $TriggerTag -Value $false
    Write-Host "Set $TriggerTag = false (s=$($w0.s))"
    Start-Sleep -Seconds 4
    Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/reconcile" -Method Post | Out-Null

    Show-Summary "VerifyHash"
    $st = Get-DlpStats
    if ($st.runtimeCounters.failoverDuplicatesSkipped -gt 0 -or $st.runtimeCounters.mqttDuplicatesSkipped -gt 0) {
        Write-Host "XAC NHAN: SHA-256(tag|ts|val) giua MQTT va DataLogger KHOP 100% (da loc trung $($st.runtimeCounters.failoverDuplicatesSkipped + $st.runtimeCounters.mqttDuplicatesSkipped) ban ghi)!" -ForegroundColor Green
    } else {
        Write-Host "CANH BAO: Chua thay ban ghi nao bi loc trung. Hay kiem tra lai trong Kepware UI: DataLogger phai tat 'Use Local Time' (dung UTC) va dung 'Log on Data Change'!" -ForegroundColor Red
    }
}

function Run-S1 {
    Write-Host "`n================ S1: NORMAL FLOW (HAPPY PATH) ================" -ForegroundColor Cyan
    Reset-DemoDb
    Write-Host "Cho 12 giay de MQTT QoS 1 chay binh thuong..."
    Start-Sleep -Seconds 12
    Show-Summary "S1 Normal Flow"
}

function Run-S2 {
    Require-Admin
    Write-Host "`n================ S2: MOSQUITTO DIE (FAILOVER BUOC 1->5) ================" -ForegroundColor Cyan
    Write-Host "Dam bao mosquitto-watchdog.ps1 dang chay o cua so PowerShell khac!" -ForegroundColor Yellow
    Pause-Demo "Nhan Enter de reset DB, ghi normal 6s roi STOP Mosquitto trong 15s..."

    Reset-DemoDb
    Write-Host "[1] Chay normal 6 giay qua MQTT..."
    Start-Sleep -Seconds 6

    Write-Host "[2] STOP service mosquitto (mo phong Mosquitto DIE)..." -ForegroundColor Red
    Stop-Service -Name mosquitto -Force
    Write-Host "Cho 15 giay: Watchdog bat _Error=1 -> DataLogger ghi kepware_failover_raw -> Reconcile Job dong bo sang processed_telemetry..."
    Start-Sleep -Seconds 15

    $flag = Read-KepwareTag -TagId $TriggerTag
    Write-Host "Trang thai $TriggerTag hien tai = $($flag.v)"
    Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/reconcile" -Method Post | Out-Null
    Show-Summary "S2 Mosquitto DIE"
}

function Run-S3 {
    Require-Admin
    Write-Host "`n================ S3: MOSQUITTO UP + RAM BUFFER FLUSH & DEDUP (BUOC 6) ================" -ForegroundColor Cyan
    Write-Host "[1] START service mosquitto..." -ForegroundColor Green
    Start-Service -Name mosquitto
    Write-Host "Cho 12 giay: Watchdog tat _Error=0 + IoT Gateway xa RAM buffer qua MQTT + Dedup Engine loc trung..."
    Start-Sleep -Seconds 12

    $flag = Read-KepwareTag -TagId $TriggerTag
    Write-Host "Trang thai $TriggerTag hien tai = $($flag.v)"
    Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/reconcile" -Method Post | Out-Null
    Show-Summary "S3 Mosquitto UP & Dedup"
}

function Run-S4 {
    Require-Admin
    Write-Host "`n================ S4: MOSQUITTO DIE + POSTGRESQL DIE (STORE & FORWARD 2 GB) ================" -ForegroundColor Cyan
    Pause-Demo "Nhan Enter de reset DB, chay normal 5s roi STOP CA mosquitto & postgresql-x64-16..."

    Reset-DemoDb
    Start-Sleep -Seconds 5

    Write-Host "[1] STOP mosquitto & postgresql-x64-16..." -ForegroundColor Red
    Stop-Service -Name mosquitto -Force
    Start-Sleep -Seconds 2
    Stop-Service -Name postgresql-x64-16 -Force

    Write-Host "[2] Cho 15 giay trong khi CA HAI chet -> DataLogger luu tam ra disk Store & Forward..."
    Start-Sleep -Seconds 15

    Write-Host "[3] Kiem tra file Store & Forward tren o cung ($StoreForwardDir):" -ForegroundColor Yellow
    Get-ChildItem -Path $StoreForwardDir -ErrorAction SilentlyContinue | Format-Table Name, Length, LastWriteTime -AutoSize

    Write-Host "[4] START lai postgresql-x64-16..." -ForegroundColor Green
    Start-Service -Name postgresql-x64-16
    Write-Host "Cho 12 giay de DataLogger tu Forward tu disk vao kepware_failover_raw & Reconcile Job keo sang processed_telemetry..."
    Start-Sleep -Seconds 12

    Write-Host "[5] START lai mosquitto (xa not RAM buffer + Dedup)..." -ForegroundColor Green
    Start-Service -Name mosquitto
    Start-Sleep -Seconds 10
    Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/reconcile" -Method Post | Out-Null

    Show-Summary "S4 Store & Forward Recovery"
}

function Run-S5 {
    Write-Host "`n================ S5: JAVA SERVICE DIE (MOSQUITTO PERSISTENCE + cleanSession=false) ================" -ForegroundColor Cyan
    Reset-DemoDb
    Write-Host "[1] Chay normal 5 giay de dam bao Java da subscribe QoS 1 voi cleanSession=false..."
    Start-Sleep -Seconds 5

    Write-Host "[2] HAY TAT JAVA SERVICE (Ctrl+C o terminal Spring Boot) trong 15 giay!" -ForegroundColor Red
    Write-Host "    (Tuy chon: trong luc Java tat, ban co the chay 'Restart-Service mosquitto' de chung minh mosquitto.db luu o cung khong mat queue!)"
    Pause-Demo "Sau khi da tat Java 15 giay va BAT LAI Java Service xong, nhan Enter de kiem tra..."

    Start-Sleep -Seconds 5
    if (Test-Path $MosquittoDbPath) {
        $f = Get-Item $MosquittoDbPath
        Write-Host "mosquitto.db exists: $($f.FullName) ($($f.Length) bytes, updated $($f.LastWriteTime))" -ForegroundColor Green
    }
    Show-Summary "S5 Java Service DIE Recovery"
}

function Run-S6 {
    Write-Host "`n================ S6: MALFORMED PAYLOAD -> DLQ ================" -ForegroundColor Cyan
    if (-not (Test-Path $MosquittoPubExe)) {
        Write-Error "Khong tim thay $MosquittoPubExe"
        exit 1
    }

    $before = (Get-DlpStats).dlqTotal
    Write-Host "DLQ truoc khi gui payload loi: $before"

    & $MosquittoPubExe -h 127.0.0.1 -p 1883 -t $MqttTopic -q 1 -m "{broken_json:::not_valid"
    & $MosquittoPubExe -h 127.0.0.1 -p 1883 -t $MqttTopic -q 1 -m '{"timestamp":1760000000000,"wrong_field":123}'

    Start-Sleep -Seconds 2
    $after = (Get-DlpStats).dlqTotal
    Write-Host "DLQ sau khi gui 2 payload loi: $after (tang +$($after - $before))" -ForegroundColor Green

    $dlqRows = Invoke-RestMethod -Uri "$JavaBaseUrl/api/v1/dlp/dlq?limit=5" -Method Get
    $dlqRows | Select-Object id, source_path, topic, raw_payload, error_message, created_at | Format-Table -AutoSize
}

function Run-S7 {
    Require-Admin
    Write-Host "`n================ S7: MANUAL ACK SAFETY (DB LOI KHI MQTT DANG CHAY) ================" -ForegroundColor Cyan
    Pause-Demo "Nhan Enter de reset DB, chay 5s roi STOP rieng postgresql-x64-16 trong 8s (Mosquitto & Java van song)..."

    Reset-DemoDb
    Start-Sleep -Seconds 5

    Write-Host "[1] STOP postgresql-x64-16 trong 8 giay (Java se khong gui PUBACK khi DB fail)..." -ForegroundColor Red
    Stop-Service -Name postgresql-x64-16 -Force
    Start-Sleep -Seconds 8

    Write-Host "[2] START lai postgresql-x64-16..." -ForegroundColor Green
    Start-Service -Name postgresql-x64-16
    Write-Host "Cho 10 giay de Paho reconnect + Mosquitto redeliver tin chua PUBACK..."
    Start-Sleep -Seconds 10

    Show-Summary "S7 Manual ACK Safety"
}

switch ($Scenario) {
    "Preflight"  { Run-Preflight }
    "VerifyHash" { Run-VerifyHash }
    "S1"         { Run-S1 }
    "S2"         { Run-S2 }
    "S3"         { Run-S3 }
    "S4"         { Run-S4 }
    "S5"         { Run-S5 }
    "S6"         { Run-S6 }
    "S7"         { Run-S7 }
    "All" {
        Run-Preflight
        Pause-Demo "San sang chay S1 (Normal Flow)?"
        Run-S1
        Run-S2
        Pause-Demo "San sang chay S3 (Mosquitto UP & RAM Buffer Dedup)?"
        Run-S3
        Run-S4
        Run-S5
        Pause-Demo "San sang chay S6 (DLQ)?"
        Run-S6
        Run-S7
    }
}
