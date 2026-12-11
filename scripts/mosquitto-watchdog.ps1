<#
.SYNOPSIS
    Independent Mosquitto Health Watchdog (Cach 2 - Tach biet hoan toan khoi Java Service).
    Moi 1 giay kiem tra Mosquitto bang MQTT CONNECT/CONNACK handshake that.
      - Mosquitto DIE  -> ghi true  (1) vao Kepware Memory Tag (vd: FailoverControl.Mosquitto._Error) qua REST Server -> kich hoat DataLogger.
      - Mosquitto UP   -> ghi false (0) vao Kepware Memory Tag -> dung DataLogger.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\mosquitto-watchdog.ps1
    powershell -ExecutionPolicy Bypass -File .\scripts\mosquitto-watchdog.ps1 -TriggerTag "FailoverControl.Mosquitto._Error"
#>

param(
    [string]$BrokerHost = "127.0.0.1",
    [int]$BrokerPort = 1883,
    [int]$CheckIntervalMs = 1000,
    [int]$ProbeTimeoutMs = 1500,
    [int]$FailuresToTrip = 1,
    [int]$SuccessesToRecover = 2,
    [int]$ResyncIntervalSec = 10,

    [string]$KepwareRestUrl = "http://127.0.0.1:39320/iotgateway/write",
    [string]$KepwareUser = "Administrator",
    [string]$KepwarePass = "11223344556677",
    [string]$TriggerTag = "FailoverControl.Mosquitto.IsDown"
)

$ErrorActionPreference = "Continue"

$pair = "${KepwareUser}:${KepwarePass}"
$b64 = [Convert]::ToBase64String([System.Text.Encoding]::ASCII.GetBytes($pair))
$headers = @{
    Authorization  = "Basic $b64"
    "Content-Type" = "application/json"
}

function Test-MqttBrokerAlive {
    param([string]$HostName, [int]$Port, [int]$TimeoutMs)

    $client = $null
    try {
        $client = New-Object System.Net.Sockets.TcpClient
        $async = $client.BeginConnect($HostName, $Port, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($TimeoutMs, $false)) {
            return $false
        }
        $client.EndConnect($async)

        $stream = $client.GetStream()
        $stream.ReadTimeout = $TimeoutMs
        $stream.WriteTimeout = $TimeoutMs

        # Minimal MQTT 3.1.1 CONNECT packet (ClientId = "wd", CleanSession = 1, KeepAlive = 5s)
        [byte[]]$connectPkt = @(
            0x10, 0x0E,
            0x00, 0x04, 0x4D, 0x51, 0x54, 0x54,
            0x04,
            0x02,
            0x00, 0x05,
            0x00, 0x02, 0x77, 0x64
        )
        $stream.Write($connectPkt, 0, $connectPkt.Length)
        $stream.Flush()

        [byte[]]$resp = New-Object byte[] 4
        $read = $stream.Read($resp, 0, 4)

        # Send DISCONNECT gracefully
        [byte[]]$disconnectPkt = @(0xE0, 0x00)
        try { $stream.Write($disconnectPkt, 0, 2) } catch {}

        # CONNACK: 0x20 0x02 0x00 0x00 (Return Code 0 = Connection Accepted)
        return ($read -eq 4 -and $resp[0] -eq 0x20 -and $resp[1] -eq 0x02 -and $resp[3] -eq 0x00)
    } catch {
        return $false
    } finally {
        if ($client) {
            try { $client.Close() } catch {}
        }
    }
}

function Write-KepwareFailoverFlag {
    param([bool]$ErrorActive)

    $body = ConvertTo-Json -InputObject @(@{ id = $TriggerTag; v = $ErrorActive }) -Compress
    try {
        $resp = Invoke-RestMethod -Uri $KepwareRestUrl -Method Post -Headers $headers -Body $body -TimeoutSec 3
        $result = $resp.writeResults | Select-Object -First 1
        if ($result -and $result.s -eq $true) {
            return $true
        }
        $reason = if ($result) { $result.r } else { "Unknown response" }
        Write-Warning "[$(Get-Date -Format 'HH:mm:ss.fff')] Kepware write FAILED for '$TriggerTag'=$ErrorActive -> $reason"
        return $false
    } catch {
        Write-Warning "[$(Get-Date -Format 'HH:mm:ss.fff')] Kepware REST unreachable ($KepwareRestUrl): $($_.Exception.Message)"
        return $false
    }
}

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host "  Mosquitto Independent Watchdog -> Kepware DataLogger Trigger" -ForegroundColor Cyan
Write-Host "  Broker     : ${BrokerHost}:${BrokerPort}"
Write-Host "  TriggerTag : $TriggerTag"
Write-Host "  REST Write : $KepwareRestUrl"
Write-Host "  Interval   : ${CheckIntervalMs}ms (Trip=$FailuresToTrip fail, Recover=$SuccessesToRecover ok)"
Write-Host "  Press Ctrl+C to stop."
Write-Host "=================================================================" -ForegroundColor Cyan

$currentFlag = $null
$consecutiveFails = 0
$consecutiveOk = 0
$lastSyncTime = [DateTime]::MinValue

while ($true) {
    $alive = Test-MqttBrokerAlive -HostName $BrokerHost -Port $BrokerPort -TimeoutMs $ProbeTimeoutMs

    if ($alive) {
        $consecutiveOk++
        $consecutiveFails = 0
    } else {
        $consecutiveFails++
        $consecutiveOk = 0
    }

    $desiredFlag = $currentFlag
    if ($currentFlag -eq $null) {
        $desiredFlag = (-not $alive)
    } elseif ($currentFlag -eq $false -and $consecutiveFails -ge $FailuresToTrip) {
        $desiredFlag = $true
    } elseif ($currentFlag -eq $true -and $consecutiveOk -ge $SuccessesToRecover) {
        $desiredFlag = $false
    }

    $now = Get-Date
    $needStateChange = ($desiredFlag -ne $currentFlag)
    $needPeriodicResync = (($now - $lastSyncTime).TotalSeconds -ge $ResyncIntervalSec)

    if ($needStateChange -or $needPeriodicResync) {
        $ok = Write-KepwareFailoverFlag -ErrorActive $desiredFlag
        if ($ok) {
            $lastSyncTime = $now
            if ($needStateChange) {
                $currentFlag = $desiredFlag
                if ($currentFlag) {
                    Write-Host "[$(Get-Date -Format 'HH:mm:ss.fff')] MOSQUITTO DOWN -> Set $TriggerTag = 1 (DataLogger FAILOVER ACTIVE)" -ForegroundColor Red
                } else {
                    Write-Host "[$(Get-Date -Format 'HH:mm:ss.fff')] MOSQUITTO UP   -> Set $TriggerTag = 0 (Normal MQTT mode)" -ForegroundColor Green
                }
            }
        }
    }

    Start-Sleep -Milliseconds $CheckIntervalMs
}
