# Kepware IIoT Service (Happy Case)

Spring Boot 3.4 (Java 21) integration service for:
- **KEPServerEX 6.18 Configuration API** (`:57412`): Channel, Device/Asset, Signal Group, Signal, and IoT Gateway (`MQTT Client` + `REST Server`) CRUD.
- **Mosquitto MQTT Broker** (`:1883`) -> **InfluxDB 2.x** (`:8086`):
  - `iot/telemetry/cycle` (`Cycle` + `Wide`) -> InfluxDB measurement `device_telemetry`
  - `iot/telemetry/onchange` (`OnChange` + `Narrow`) -> InfluxDB measurement `device_status_events`
- **PostgreSQL 16** (`:5432`): Master data + write command audit logs (`Flyway` migration `V1__init_schema.sql`).
- **KEPServerEX IoT Gateway REST Server** (`:39320`): Live Read (`/iotgateway/read`) and Write (`/iotgateway/write`).

## Prerequisites (Windows Local Setup)

1. **Java 21**: Installed at `C:\Program Files\Java\jdk-21.0.12.1`.
2. **PostgreSQL 16** (`5432`): Create database `kepware_iot`:
   ```sql
   CREATE DATABASE kepware_iot;
   ```
3. **Mosquitto** (`1883`): Service `mosquitto` running.
4. **InfluxDB 2.x** (`8086`): Start `influxd.exe`, open `http://localhost:8086`, create org `iiot`, bucket `kepware_data`, and generate an API token (`INFLUX_TOKEN`).
5. **KEPServerEX 6.18** (`57412` Config API + `KEPServerEXIoTGatewayV6` service):
   - Ensure `KEPServerEXIoTGatewayV6` is started (either via Services or after creating the REST Server / MQTT agents).

## Run Tests

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\mvnw.cmd test
```

## Run Application

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$env:PG_PASS = "<your_postgres_password>"
$env:INFLUX_TOKEN = "<your_influx_token>"
$env:KEPWARE_PASS = "11223344556677"
.\mvnw.cmd spring-boot:run
```

## Happy-Case Verification Flow (REST Endpoints)

1. **Setup default IoT Gateway agents** (`MqttCycleAgent`, `MqttOnChangeAgent`, `RestServerDefault`):
   `POST http://localhost:8080/api/v1/iot-gateway/setup-defaults`
2. **Create Simulator Channel**:
   `POST http://localhost:8080/api/v1/channels`
   ```json
   { "name": "SimLine1", "driver": "Simulator", "description": "Line 1 Simulator" }
   ```
3. **Create Device / Asset**:
   `POST http://localhost:8080/api/v1/devices`
   ```json
   { "channelId": 1, "name": "Motor01", "assetCode": "MTR-01", "scanModeRateMs": 1000 }
   ```
4. **Create Signal Group**:
   `POST http://localhost:8080/api/v1/signal-groups`
   ```json
   { "deviceId": 1, "name": "Sensors" }
   ```
5. **Create Signals (`CYCLE` and `ON_CHANGE`)**:
   - Cycle signal (ramping register `R0001`):
     `POST http://localhost:8080/api/v1/signals`
     ```json
     { "deviceId": 1, "groupId": 1, "name": "Temp", "tagAddress": "R0001", "publishMode": "CYCLE", "scanRateMs": 1000 }
     ```
   - OnChange signal (constant register `K0001` for status/write test):
     `POST http://localhost:8080/api/v1/signals`
     ```json
     { "deviceId": 1, "groupId": 1, "name": "StatusCode", "tagAddress": "K0001", "publishMode": "ON_CHANGE", "scanRateMs": 500 }
     ```
6. **Read Data**:
   - Historical telemetry from InfluxDB:
     `GET http://localhost:8080/api/v1/telemetry/history?measurement=device_telemetry`
     `GET http://localhost:8080/api/v1/telemetry/history?measurement=device_status_events`
   - Live read from Kepware REST Server:
     `GET http://localhost:8080/api/v1/telemetry/live?signalIds=1,2`
7. **Write Data**:
   `POST http://localhost:8080/api/v1/telemetry/write`
   ```json
   { "signalId": 2, "value": 42 }
   ```
