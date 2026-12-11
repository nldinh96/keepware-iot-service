# Kế hoạch triển khai & Demo mô hình Data Loss Prevention (DLP)
**Hệ thống:** KEPServerEX 6.18 (IoT Gateway + DataLogger ODBC 32-bit + Store & Forward 2 GB) ↔ Mosquitto MQTT ↔ Java Spring Boot Service ↔ PostgreSQL 16

---

## 1. Ghi chú kỹ thuật trao đổi với Lead (Feasibility & Architectural Decisions)

### 1.1. Tại sao cờ `_IoT_Gateway.<Agent>._Error == 1` không khả thi đúng như sơ đồ gốc?
- Kiểm chứng trực tiếp từ binary `C:\Program Files (x86)\Kepware\KEPServerEX 6\Plugins\iot_gateway.dll` trên server và tài liệu chính thức PTC (áp dụng cho cả KEPServerEX **v6.x lẫn v7.x**):
  - **IoT Gateway Plug-in** chỉ expose đúng **2 system tag** công khai (`_PublishesSent`, `_DroppedEvents`, cập nhật mỗi 5s; thêm `_PluginDroppedEvents` ở tầng plugin).
  - **Không tồn tại** tag `_IoT_Gateway.<Agent>._Error` hay `_Connected`.
  - Tag `._System._Error` chỉ tồn tại ở tầng **Device Driver** (`Channel.Device._System._Error`), không thuộc IoT Gateway Agent.
  - Ngoài ra, nếu kích hoạt DataLogger bằng `_DroppedEvents > 0` thì chỉ kích hoạt **sau khi** RAM buffer 100k đã tràn + độ trễ 5s → có nguy cơ mất các bản ghi đầu tiên tại điểm chuyển giao.

### 1.2. So sánh 2 phương án thay thế khả thi cho cờ `_Error == 1`

| Tiêu chí | Cách 1: 100% nội bộ Kepware bằng **MQTT Client Driver (`_System._Error`)** | Cách 2 (Đã chọn triển khai): **Watchdog độc lập + Memory Tag trong Kepware** |
|---|---|---|
| **Driver sẵn có trên máy** | `Drivers\mqtt_client.dll` (đã có sẵn) | `Drivers\memory_based.dll` (đã có sẵn) |
| **Cơ chế hoạt động** | Vẫn dùng IoT Gateway MQTT Agent để publish (giữ RAM buffer 100k). Tạo thêm 1 Channel dùng **MQTT Client Driver** (1 Device, 1 tag probe trỏ tới `127.0.0.1:1883`, vd subscribe `$SYS/broker/uptime` với `#Payload`). Vì là Device Driver nên có sẵn tag thật `<Channel>.<Device>._System._Error`. Mosquitto die → `_System._Error = 1` → kích hoạt DataLogger; Mosquitto sống lại → tự về `0`. | Tạo 1 Memory Tag trong Kepware (`FailoverControl.Mosquitto.IsDown`). Chạy 1 **Watchdog siêu nhẹ** (`scripts/mosquitto-watchdog.ps1`), tách biệt hoàn toàn khỏi Java Service. Mỗi 1s kiểm tra Mosquitto bằng **MQTT CONNECT/CONNACK handshake** thật; Mosquitto die → ghi `true (1)` vào Memory Tag qua REST Server (`:39320`) → kích hoạt DataLogger; Mosquitto sống lại → ghi `false (0)`. |
| **Ưu điểm** | 100% nội bộ trong Kepware UI, không cần tiến trình Watchdog bên ngoài, giữ đúng logic `_Error == 1` kích hoạt DataLogger. | Bật/tắt tức thì (~1s), kiểm soát chính xác điều kiện lỗi (bắt cả trường hợp broker treo/không trả CONNACK), không bị lỗi giả do payload probe, tách biệt khỏi Java Service (Java chết Watchdog vẫn bật cờ bình thường). Có thể mở rộng kiểm tra thêm `server_iotgateway.exe` và ghi qua OPC UA (`:49320`). |
| **Nhược điểm / Lưu ý** | Chỉ phát hiện Mosquitto chết (không phát hiện nếu riêng `server_iotgateway.exe` treo/crash). Cần cấu hình topic probe (`$SYS` / active scan) và chỉnh timeout ngắn (1–2s) cẩn thận để tránh trễ hoặc báo lỗi giả do payload. | Có thêm 1 tiến trình Watchdog nhỏ bên ngoài Kepware để vận hành (có thể bọc thành Windows Service / Scheduled Task on startup). |

> **Quyết định hiện tại:** Implement theo **Cách 2** để chủ động, ổn định, dễ demo và dễ mở rộng. Nếu Lead muốn phương án không chạy tiến trình ngoài thì hoàn toàn có thể chuyển sang **Cách 1** mà **không phải sửa bất kỳ dòng code nào của Java Service, PostgreSQL hay DataLogger** (chỉ đổi Item trong Condition Trigger của DataLogger).

### 1.3. Hai ràng buộc kỹ thuật bắt buộc để đạt "0 mất – 0 trùng"
1. **IoT Gateway MQTT Agent bắt buộc dùng `Narrow Format`** (`PUBLISH_FORMAT = 0`):
   - Trong KEPServerEX, **Wide Format không có RAM buffer** (mất kết nối broker là bỏ qua gói luôn, không xả bù ở Bước 6).
   - **Chỉ Narrow Format** mới có RAM buffer 100,000 events/agent. Mã nguồn `IoTGatewayService.java` đã được cập nhật mặc định sang Narrow Format.
2. **Chuẩn hóa (Canonicalization) trước khi tính `SHA256(tag|ts|val)`**:
   - **Timestamp:** IoT Gateway gửi `t` theo **UTC epoch ms**. Trong môi trường PostgreSQL có `TimeZone = Asia/Bangkok (+07)` và driver ODBC `SQL_TIMESTAMP` không gửi kèm múi giờ, DataLogger trong Kepware UI cần đặt **`Use Local Time = Yes`** (hoặc giữ `No` nếu DSN cấu hình `ConnSettings=SET TIME ZONE 'UTC'`) và dùng chế độ **Log on Data Change** để cả 2 luồng khớp **chính xác tới từng mili-giây** cùng source VTQ timestamp từ Core Runtime.
   - **Value:** MQTT JSON (`72.5`, `42`) và DataLogger ODBC (`72.500000`, `42.00`) được `TelemetryCanonicalizer` chuẩn hóa qua `BigDecimal.stripTrailingZeros().toPlainString()` trước khi băm SHA-256 → đảm bảo cùng 1 `idempotency_key` để `INSERT ... ON CONFLICT (idempotency_key) DO NOTHING` loại trùng tuyệt đối.
   - **Cột `synced`:** DataLogger không biết cột `synced`; PostgreSQL đặt `synced BOOLEAN NOT NULL DEFAULT FALSE`, DataLogger chỉ map 4 cột (`tag_name`, `tag_value`, `quality`, `source_ts`).

---

## 2. Thành phần đã triển khai trong mã nguồn

| Thành phần | File | Chức năng |
|---|---|---|
| Flyway DB Migration | `src/main/resources/db/migration/V2__telemetry_failover_dedup.sql` | Tạo/chuẩn hóa `kepware_failover_raw`, `processed_telemetry` (`UNIQUE(idempotency_key)`), `telemetry_dlq` |
| Canonicalizer | `src/main/java/com/kepware/iot/service/dlp/TelemetryCanonicalizer.java` | Chuẩn hóa `tag\|ts_utc_ms\|val` → `SHA-256` khớp 100% giữa MQTT và DataLogger ODBC |
| Dedup & Ingest Engine | `src/main/java/com/kepware/iot/service/dlp/TelemetryDedupIngestService.java` | `INSERT ... ON CONFLICT (idempotency_key) DO NOTHING` + ghi `telemetry_dlq` + đếm metrics |
| Reconcile Job | `src/main/java/com/kepware/iot/service/dlp/FailoverReconcileJob.java` | `@Scheduled` (mỗi 2s) `SELECT ... WHERE synced = false FOR UPDATE SKIP LOCKED` → Dedup → `UPDATE synced = true` trong cùng transaction |
| MQTT Consumer (Paho v3) | `src/main/java/com/kepware/iot/service/MqttTelemetryConsumer.java` | `cleanSession=false`, fixed `clientId`, `setManualAcks(true)` → chỉ PUBACK sau khi commit PG; lỗi parse → DLQ + ACK; lỗi PG → giữ không PUBACK để broker redeliver; InfluxDB tùy chọn (`influx.enabled`) |
| Observability & Demo API | `src/main/java/com/kepware/iot/controller/DlpController.java` | `/api/v1/dlp/stats`, `/api/v1/dlp/sequence-check`, `/api/v1/dlp/reconcile`, `/api/v1/dlp/dlq`, `/api/v1/dlp/demo-reset` |
| Infra Setup Script | `scripts/setup-infra-admin.ps1` | Tạo System DSN 32-bit `psqlODBC`, test ODBC 32-bit, tạo thư mục Store & Forward, cấu hình `mosquitto.conf` (`persistence true`, `mosquitto.db`, `max_queued_messages 50000`) |
| Independent Watchdog | `scripts/mosquitto-watchdog.ps1` | Kiểm tra Mosquitto MQTT handshake mỗi 1s → bật/tắt `FailoverControl.Mosquitto.IsDown` qua Kepware REST |
| Demo Suite (S1 → S7) | `scripts/demo-all-scenarios.ps1` | Chạy và kiểm chứng tự động toàn bộ 7 kịch bản + VerifyHash |

---

## 3. Hướng dẫn cấu hình từng bước (Infra + Kepware UI)

### Bước 1: Chạy script cấu hình hạ tầng (ODBC 32-bit + Mosquitto Persistence)
Mở **PowerShell (Run as Administrator)** tại thư mục dự án và chạy:
```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\setup-infra-admin.ps1
```
Kết quả mong đợi:
- Tạo xong System DSN 32-bit tên **`psqlODBC`** (`PostgreSQL Unicode(x86)` → `127.0.0.1:5432/kepware_iot`) và test query `ODBC 32-bit OK`.
- Tạo xong thư mục **`C:\ProgramData\Kepware\DataLogger_StoreAndForward`**.
- Cấu hình xong `mosquitto.conf` với `persistence true`, `persistence_file mosquitto.db`, `max_queued_messages 50000` và restart service `mosquitto`.

### Bước 2: Chạy Java Service (để Flyway tạo đủ 3 bảng DLP trong PostgreSQL)
> **Lưu ý máy hiện tại:** Biến môi trường hệ thống `JAVA_HOME` đang trỏ Java 8 (do Kepware IoT Gateway cần Java 8). Khi chạy Spring Boot từ PowerShell, hãy trỏ tạm sang **LibericaJDK-21** (hoặc chạy trực tiếp từ IntelliJ):
```powershell
$env:JAVA_HOME = "C:\Program Files\BellSoft\LibericaJDK-21"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\mvnw.cmd spring-boot:run
```
Kiểm tra `http://127.0.0.1:8080/api/v1/dlp/stats` trả JSON OK (`mqttConnected: true`).

---

### Bước 3: Cấu hình chi tiết trên **KEPServerEX 6.18 Configuration UI**

#### 3.1. Tạo Memory Tag cờ failover (`FailoverControl.Mosquitto.IsDown`)
1. Ở cây bên trái **Connectivity** → click chuột phải → **New Channel...**
   - Driver: chọn **`Memory Based`** → Next
   - Channel Name: **`FailoverControl`** → Next đến Finish.
2. Click chuột phải vào channel `FailoverControl` → **New Device...**
   - Device Name: **`Mosquitto`** → Next đến Finish.
3. Click chuột phải vào device `Mosquitto` → **New Tag...**
   - Name: **`IsDown`** *(lưu ý: Kepware không cho đặt tên tag bắt đầu bằng dấu `_`)*
   - Address: **`B0001`** *(hoặc địa chỉ memory boolean hợp lệ như `K0001` nếu dùng Simulator; với Memory Based driver dùng `B0001` hoặc địa chỉ mặc định của driver)*
   - Data Type: **`Boolean`**
   - Client Access: **`Read/Write`**
   - Scan Rate: **`100`** ms → **OK**.
   - Full tag path sẽ là: **`FailoverControl.Mosquitto.IsDown`**.

#### 3.2. Tạo Tag Simulator tăng tuần tự để Demo 0 mất – 0 trùng (`DemoDlp.Sim01.RampSeq`)
1. **Connectivity** → New Channel → Driver: **`Simulator`** → Name: **`DemoDlp`** → Finish.
2. Trong `DemoDlp` → New Device → Name: **`Sim01`** → Finish.
3. Trong `Sim01` → New Tag:
   - Name: **`RampSeq`**
   - Address: **`RAMP(1000, 1, 100000, 1)`** *(tăng đều +1 mỗi 1000ms từ 1 đến 100000)*
   - Data Type: **`Long`**
   - Client Access: **`Read/Write`**
   - Scan Rate: **`200`** ms → **OK**.
   - Full tag path sẽ là: **`DemoDlp.Sim01.RampSeq`**.

#### 3.3. Đăng ký Tag vào **IoT Gateway → REST Server** (`RestServerDefault`)
1. Mở nhánh **IoT Gateway** → chọn **`RestServerDefault`** (kiểm tra Port `39320`, `Enable Write Endpoint = Yes`, `Enabled = Yes`).
2. Bấm **Add IoT Items...** → chọn cả 2 tag:
   - `FailoverControl.Mosquitto.IsDown` (Scan Rate `100` ms)
   - `DemoDlp.Sim01.RampSeq` (Scan Rate `200` ms)
3. *(Mục đích: Watchdog dùng `POST http://127.0.0.1:39320/iotgateway/write` để bật/tắt `_Error`, và script Demo đọc giá trị để kiểm chứng).*

#### 3.4. Cấu hình **IoT Gateway → MQTT Client** (`MqttOnChangeAgent` — Narrow Format)
1. Mở nhánh **IoT Gateway** → double-click **`MqttOnChangeAgent`** → kiểm tra/chỉnh các thông số:
   - **Enabled:** `Yes`
   - **Broker → URL:** `tcp://localhost:1883`
   - **Broker → Topic:** `iot/telemetry/onchange`
   - **Broker → QoS:** `1`
   - **Publish → Publish Type:** `On Data Change`
   - **Publish → Rate (ms):** *(Bị khóa tự động khi dùng `On Data Change` — Kepware đẩy ngay khi tag đổi giá trị, không cần chỉnh)*
   - **Publish → Format:** **`Narrow Format`** *(Tự động khóa ở `Narrow Format` khi dùng `On Data Change` → RAM buffer 100k hoạt động)*
   - **Publish → Max events per publish:** `1000`
   - **Message → Message Format:** `Standard Template`
2. Trong `MqttOnChangeAgent` → bấm **Add IoT Items...** → chọn **`DemoDlp.Sim01.RampSeq`**:
   - Scan Rate: **`200`** ms
   - Deadband: **`0`**
   - Publish: **`Only on data changes`** (`Send Every Scan = No`) → **OK**.

#### 3.5. Cấu hình **DataLogger (ODBC 32-bit + Store & Forward 2 GB + Condition Trigger)**
1. Ở cây bên trái, mở nhánh **DataLogger** → click chuột phải → **New Log Group...** → đặt tên **`FailoverToPostgres`**.
2. Double-click **`FailoverToPostgres`** để mở **Property Editor**:
   - **General:**
     - Enabled: **`Yes`**
     - Update Rate: **`200` ms**
     - **Use Local Time:** **`Yes`** *(vì PostgreSQL đang để `TimeZone = Asia/Bangkok` và ODBC `SQL_TIMESTAMP` không kèm múi giờ; nếu đặt `No` sẽ bị lệch 7 tiếng trừ khi DSN có `SET TIME ZONE 'UTC'`)*
   - **Data Source (ODBC 32-bit):**
     - Click chọn **Configure DSN** / nhập DSN: **`psqlODBC`**
     - Username: **`postgres`** | Password: **`postgres`**
     - Bấm nút **Test Connection** → phải báo thành công.
   - **Table Selection:**
     - Table Selection: **`Log to an existing table`**
     - Table Name: **`kepware_failover_raw`**
     - Table Format: **`Narrow`**
   - **Store and Forward:**
     - Enable Store and Forward: **`Yes`**
     - Storage Directory: **`C:\ProgramData\Kepware\DataLogger_StoreAndForward`**
     - Maximum Storage Size (MB): **`2047`** *(tối đa ~2 GB theo giới hạn KEPServerEX)*
3. Cấu hình **Column Mappings** (nhánh con **Column Mappings** dưới `FailoverToPostgres` → double-click **`DefaultMapping`**):
   - Map đúng 4 cột sau (để trống `Numeric ID Field` và `Batch ID Field` với `SQL_UNKNOWN_TYPE`; không cần map `id`, `synced`, `inserted_at` vì PostgreSQL có DEFAULT):
     - `Name Field` → **`tag_name`** (`VARCHAR`, length `512`)
     - `Value Field` → **`tag_value`** (`VARCHAR`, length `255`)
     - `Quality Field` → **`quality`** (`INTEGER`)
     - `Timestamp Field` → **`source_ts`** (`TIMESTAMP`)
4. *(Lưu ý: Chuột phải `FailoverToPostgres` → **Disable** để mở khóa `Log Items` và `Triggers` trước khi chỉnh 2 bước dưới).*
5. Cấu hình **Log Items** (nhánh con **Log Items** dưới `FailoverToPostgres`):
   - Chuột phải `Log Items` → **New Log Item...** → chọn **`DemoDlp.Sim01.RampSeq`**
   - Deadband Type: `None` / `0` → **OK**.
6. Cấu hình **Triggers** (nhánh con **Triggers** dưới `FailoverToPostgres` → double-click **`Trigger1`** có sẵn để sửa, không để `Always Triggered` chạy song song):
   - **Tab `General`:**
     - `Name`: **`OnMosquittoDown`**
     - `Trigger Type`: **`Condition Based`**
     - **Start Condition:**
       - `Item ID`: **`FailoverControl.Mosquitto.IsDown`**
       - `Item Update Rate`: **`100`** ms
       - `Condition Type`: **`Item value is equal to OPC TRUE (non-zero)`**
     - **Stop Condition:**
       - `Item ID`: **`FailoverControl.Mosquitto.IsDown`**
       - `Item Update Rate`: **`100`** ms
       - `Condition Type`: **`Item value is equal to OPC FALSE (zero)`**
   - **Tab `Logging Conditions`:**
     - `Log on Static Interval`: **`No`** *(tắt để không log lệch nhịp 500ms với MQTT)*
     - `Log on Data Change`: **`Yes`** *(QUAN TRỌNG: giúp DataLogger ghi đúng VTQ source timestamp của Core Runtime trùng khớp millisecond với MQTT Narrow!)*
   - **OK** để lưu → chuột phải `FailoverToPostgres` → **Enable** lại.

---

## 4. Quy trình chạy Demo tất cả 7 kịch bản (End-to-End)

### Bước 0: Kiểm tra sẵn sàng (Preflight) & Khớp Hash
1. Mở 1 terminal kiểm tra Preflight:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\demo-all-scenarios.ps1 -Scenario Preflight
   ```
2. **Kiểm chứng độ khớp `SHA256(tag|ts|val)` giữa MQTT & DataLogger (chạy 1 lần trước khi bật Watchdog):**
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\demo-all-scenarios.ps1 -Scenario VerifyHash
   ```
   - Script sẽ bật tạm `FailoverControl.Mosquitto.IsDown = true` trong 6 giây khi Mosquitto vẫn sống để **cả MQTT và DataLogger cùng ghi đồng thời cùng 1 chuỗi sự kiện**.
   - Nếu `failoverDuplicatesSkipped > 0` và `duplicateValueCount == 0` → xác nhận **timestamp UTC ms + value canonicalization giữa 2 luồng khớp 100%**!
   - *(Mẹo debug: nếu thấy lệch timestamp 1–5ms do driver ODBC trên môi trường cụ thể, có thể set `DLP_DEDUP_TS_PRECISION_MS=100` hoặc `1000` trong `application.yml` để bucket hóa, nhưng với Narrow + Log on Data Change + UTC thông thường khớp chính xác tới từng ms = `1`).*
3. Mở 1 cửa sổ PowerShell riêng và bật **Independent Watchdog** (để chạy liên tục trong suốt buổi Demo):
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\mosquitto-watchdog.ps1
   ```

### Chạy Demo từng kịch bản hoặc chạy toàn bộ (`-Scenario All`)
Mở PowerShell (**Run as Administrator**) và chạy:
```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\demo-all-scenarios.ps1 -Scenario All
```
*(Hoặc chạy lẻ từng kịch bản: `-Scenario S1`, `S2`, `S3`, `S4`, `S5`, `S6`, `S7`)*

| Kịch bản | Mô phỏng | Cách chứng minh trực tiếp khi trình bày với Lead | Tiêu chí PASS |
|---|---|---|---|
| **S1 — Normal Flow** | Tất cả service sống bình thường 12s | Xem `GET /api/v1/dlp/stats` & `sequence-check` | `processedFromMqtt > 0`, `failoverRawTotal = 0`, `missingCount = 0`, `duplicateValueCount = 0` |
| **S2 — Mosquitto DIE (Bước 1→5)** | `Stop-Service mosquitto` trong 15s | Quan sát terminal Watchdog báo đỏ `Set _Error = 1`; trong Kepware UI DataLogger active; query PG thấy `kepware_failover_raw` tăng và được Reconcile Job đánh dấu `synced = true` sang `processed_telemetry` (`ingest_source = 'FAILOVER'`) | `processedFromFailover > 0`, `failoverRawUnsynced = 0`, `missingCount = 0` |
| **S3 — Mosquitto UP + RAM Buffer Flush & Dedup (Bước 6)** | `Start-Service mosquitto` ngay sau S2 | Quan sát Watchdog báo xanh `Set _Error = 0`; log Java in `Dedup [MQTT]: ... duplicatesSkipped=...`; query PG không có bản ghi trùng | `mqttDuplicatesSkipped > 0`, `duplicateTagTsValueGroups = 0`, `missingCount = 0`, `duplicateValueCount = 0` |
| **S4 — Mosquitto DIE + PostgreSQL DIE (Store & Forward 2 GB)** | Stop cả `mosquitto` và `postgresql-x64-16` 15s → kiểm tra file đệm trên ổ cứng → Start lại PG → Start lại Mosquitto | Cho Lead xem trực tiếp file `.bin`/buffer xuất hiện trong `C:\ProgramData\Kepware\DataLogger_StoreAndForward`, sau đó tự biến mất/forward vào `kepware_failover_raw` khi PG lên lại | File đệm disk sinh ra khi PG die; sau khi PG + Mosquitto lên lại: `missingCount = 0`, `duplicateValueCount = 0` |
| **S5 — Java Service DIE (Mosquitto Persistence `mosquitto.db` + `cleanSession=false`)** | Tắt Java Service 15s (có thể restart `mosquitto` giữa chừng để chứng minh queue được persist ra `C:\ProgramData\Mosquitto\data\mosquitto.db`) → bật lại Java | Bật lại Java với cùng `clientId = kepware-spring-consumer` → nhận trọn bộ tin tồn đọng QoS 1 | `mosquitto.db` tồn tại, `missingCount = 0`, `duplicateValueCount = 0` |
| **S6 — Malformed Payload (DLQ)** | `mosquitto_pub` bắn 2 payload JSON lỗi lên `iot/telemetry/onchange` | Gọi `GET /api/v1/dlp/dlq` xem nguyên `raw_payload` + `error_message` | `dlqTotal` tăng +2, Java consumer không crash, các tag bình thường vẫn chạy tiếp |
| **S7 — Manual ACK Safety** | Stop riêng `postgresql-x64-16` 8s khi Mosquitto & Java vẫn chạy → Start lại PG | Xem log Java báo `withholding PUBACK for broker redelivery`; khi PG lên lại, Mosquitto redeliver và Java commit thành công | `missingCount = 0`, `duplicateValueCount = 0` |

### Câu SQL đối chiếu nhanh trên PostgreSQL (nếu Lead muốn tự query trực tiếp)
```sql
-- 1. Thống kê tổng quan theo nguồn (MQTT vs FAILOVER)
SELECT ingest_source, COUNT(*) AS rows_count
FROM processed_telemetry
GROUP BY ingest_source;

-- 2. Chứng minh 0 trùng (phải trả về 0 dòng)
SELECT full_tag_path, source_ts, tag_value, COUNT(*)
FROM processed_telemetry
GROUP BY full_tag_path, source_ts, tag_value
HAVING COUNT(*) > 1;

-- 3. Kiểm tra bảng tạm failover đã sync hết chưa
SELECT synced, COUNT(*) FROM kepware_failover_raw GROUP BY synced;

-- 4. Xem các bản ghi lỗi trong DLQ
SELECT id, source_path, topic, raw_payload, error_message, created_at
FROM telemetry_dlq
ORDER BY id DESC LIMIT 10;
```

---

## 5. Kết quả kiểm chứng thực tế & Giải thích chi tiết từng kịch bản (S1 → S7)

Ngày kiểm chứng thực tế trên môi trường live (`KEPServerEX 6.18` + `Mosquitto` + `PostgreSQL 16` + `Java Spring Boot`): **2026-12-11**

### 5.1. Tổng hợp kết quả chạy thực tế (`-Scenario All` & `VerifyHash`)

| Kịch bản | Tổng bản ghi `RampSeq` | Khoảng giá trị | `MISSING` | `DUP` | Điểm xác nhận chính |
|---|---|---|---|---|---|
| **VerifyHash** | `10` | `[7036..7045]` | `0` | `0` | `failoverDupSkipped=6` (khớp SHA-256 tới từng ms giữa MQTT & ODBC) |
| **S1 — Normal Flow** | `12` | `[49..60]` | `0` | `0` | `MQTT=72`, `failoverRawTotal=0` |
| **S2 — Mosquitto DIE** | `19` | `[70..90]` | `2` (`76,77` nằm trong RAM buffer) | `0` | `IsDown=True`, `FAILOVER=13`, `failoverRawUnsynced=0` |
| **S3 — Mosquitto UP & Dedup** | `163` | `[70..232]` | `0` | `0` | `76,77` được xả từ RAM buffer; `mqttDuplicatesSkipped=144` |
| **S4 — Store & Forward (2 GB)** | `46` | `[268..313]` | `0` | `0` | `FailoverToPostgres.bin` tạo trên disk, `FAILOVER=30`, `mqttDuplicatesSkipped=30` |
| **S5 — Java Service DIE** | `19` | `[314..332]` | `0` | `0` | `mosquitto.db` (`229 bytes`) giữ queue QoS 1 khi Java tắt 15s |
| **S6 — Malformed Payload (DLQ)** | — | — | — | — | `telemetry_dlq` tăng `+2`, consumer không crash |
| **S7 — Manual ACK Safety** | `25` | `[339..363]` | `0` | `0` | Giữ không PUBACK khi PG chết 8s; PG lên lại broker redeliver đủ |

### 5.2. Giải thích chi tiết S1 → S5 (Chuyện gì xảy ra, tại sao ra kết quả đó & Expected)

#### S1 — Normal Flow (Luồng bình thường)
- **Chuyện gì đã xảy ra:** Tất cả service (`Kepware`, `Mosquitto`, `Java`, `PostgreSQL`) hoạt động bình thường trong 12 giây sau khi reset DB.
- **Tại sao kết quả như thế:**
  - `processed_telemetry` có `total=72 (MQTT=72, FAILOVER=0)` trong khi `DemoDlp.Sim01.RampSeq` có `12` dòng (`[49..60]`): ngoài `RampSeq` (1 tin/giây × 12s = 12 dòng), Kepware vẫn đang đẩy thêm 5 tag `SimLine1.Motor02.Sensors.*` (5 tag/giây × 12s = 60 dòng) → tổng `60 + 12 = 72`.
  - `kepware_failover_raw = 0` vì Mosquitto không lỗi, `IsDown = False`, DataLogger đứng yên.
- **Expected:** `processedFromMqtt > 0`, `failoverRawTotal = 0`, `MISSING = 0`, `DUP = 0`. → **Khớp 100%.**

#### S2 — Mosquitto DIE (Failover Bước 1 → 5)
- **Chuyện gì đã xảy ra:** Reset DB → chạy bình thường 6 giây (`70..75` đi qua MQTT) → `Stop-Service mosquitto` trong 15 giây.
- **Tại sao kết quả như thế:**
  - Khi Mosquitto vừa dừng, Watchdog cần **~1.5–2 giây** để phát hiện kết nối lỗi và set `FailoverControl.Mosquitto.IsDown = True`.
  - Trong ~2 giây chuyển giao đó (`76, 77`), **IoT Gateway giữ `76, 77` trong RAM buffer 100k**.
  - Ngay khi `IsDown = True`, DataLogger kích hoạt và ghi tiếp **`78..90` (13 dòng)** vào `kepware_failover_raw`; `FailoverReconcileJob` quét sang `processed_telemetry` (`FAILOVER=13`, `unsynced=0`).
  - Tại thời điểm kết thúc S2, Mosquitto vẫn đang tắt nên `76, 77` vẫn đang nằm chờ trong RAM buffer → báo `MISSING=2 (76, 77)`.
- **Expected:** `FAILOVER > 0`, `failoverRawUnsynced = 0`, không mất dữ liệu trong khoảng DataLogger kích hoạt; 2 số ở điểm chuyển giao sẽ được xả bù ngay ở S3. → **Đúng thiết kế.**

#### S3 — Mosquitto UP + Xả RAM Buffer & Dedup (Bước 6)
- **Chuyện gì đã xảy ra:** Ngay sau S2 (không reset DB), chạy `Start-Service mosquitto` và chờ 12 giây.
- **Tại sao kết quả như thế:**
  - Watchdog phát hiện Mosquitto sống lại → set `IsDown = False` (DataLogger ngừng ghi; tổng trong suốt quá trình failover + chờ Enter giữa S2–S3 DataLogger đã ghi `FAILOVER=144` dòng).
  - IoT Gateway kết nối lại Mosquitto và **xả toàn bộ RAM buffer cũ** qua MQTT QoS 1:
    - **`76, 77`** (bị thiếu ở S2) được insert vào `processed_telemetry` → lấp kín chuỗi.
    - **`144` bản ghi trùng** với dữ liệu DataLogger đã ghi bị Dedup Engine (`SHA256(tag|ts|val)` + `ON CONFLICT DO NOTHING`) loại sạch (`mqttDuplicatesSkipped=144`).
    - Các giá trị mới tiếp tục tăng đến `232`.
- **Expected:** `mqttDuplicatesSkipped > 0`, `DB duplicate groups = 0`, **`MISSING = 0, DUP = 0`** (`range=[70..232]`, đủ 163/163 số). → **Khớp 100%.**

#### S4 — Mosquitto DIE + PostgreSQL DIE (Store & Forward 2 GB)
- **Chuyện gì đã xảy ra:** Reset DB → chạy 5s → dừng **cả `mosquitto` và `postgresql-x64-16`** trong 15s → bật lại PG → chờ 12s → bật lại Mosquitto.
- **Tại sao kết quả như thế:**
  - Khi cả 2 cùng chết, DataLogger tạo file `FailoverToPostgres.bin` trong `C:\ProgramData\Kepware\DataLogger_StoreAndForward` (kích thước hiển thị `0` bytes trong 15s vì DataLogger đệm trước qua tầng `Maximum Row Buffer Size = 2047` dòng trong RAM trước khi tràn ra file `.bin` trên đĩa — nếu PG chết lâu hơn 2047 dòng thì `.bin` sẽ phình lên tối đa 2047 MB).
  - Khi PG sống lại, DataLogger tự đẩy bù **`30` dòng** vào `kepware_failover_raw` → `FailoverReconcileJob` sync sang `processed_telemetry` (`FAILOVER=30`).
  - Khi Mosquitto sống lại, IoT Gateway xả RAM buffer → Dedup Engine lọc sạch **30** bản ghi trùng (`mqttDuplicatesSkipped=30`).
- **Expected:** Sau khi PG + Mosquitto lên lại, **`MISSING = 0, DUP = 0`** (`range=[268..313]`, đủ 46/46 số). → **Khớp 100%.**

#### S5 — Java Service DIE (Mosquitto Persistence `mosquitto.db` + `cleanSession=false`)
- **Chuyện gì đã xảy ra:** Reset DB → chạy 5s → tắt Java Service 15s (trong lúc Kepware & Mosquitto vẫn chạy) → bật lại Java Service.
- **Tại sao kết quả như thế:**
  - Do Java subscribe với `clientId = kepware-spring-consumer` cố định và `cleanSession = false`, đồng thời Mosquitto bật `persistence = true` (`mosquitto.db`), nên toàn bộ tin QoS 1 phát sinh trong 15s Java tắt được Mosquitto **giữ nguyên trong hàng đợi**.
  - Khi Java bật lại, Mosquitto đẩy trọn bộ `114` dòng tồn đọng (trong đó có `19` số liên tiếp `[314..332]` của `RampSeq`), Java commit PG xong mới gửi `Manual PUBACK`.
- **Expected:** `mosquitto.db` tồn tại, **`MISSING = 0, DUP = 0`** (`range=[314..332]`, đủ 19/19 số). → **Khớp 100%.**

### 5.3. Lỗi kỹ thuật đã phát hiện & xử lý trong quá trình triển khai
1. **Paho v3 `CommsCallback` Deadlock khi reconnect (`Timed out waiting for a response from the server`):**
   - *Nguyên nhân:* Gọi `mqttClient.subscribe(...)` (blocking chờ `SUBACK`) bên trong `MqttCallbackExtended.connectComplete()` trên luồng `CommsCallback`. Khi Mosquitto có backlog đổ về ngay lúc reconnect, `CommsReceiver` lấp đầy `messageQueue` (10 tin) rồi đứng chờ `CommsCallback` xử lý, tạo deadlock 30 giây khiến `Manual PUBACK` không kịp gửi trước khi mất kết nối.
   - *Khắc phục:* Trong `MqttTelemetryConsumer.connectComplete()`, không gọi blocking `subscribe()` trên `CommsCallback` (khi `cleanSession=false`, Mosquitto đã lưu sẵn subscription; khi `cleanSession=true`, chạy bất đồng bộ qua `CompletableFuture.runAsync`), và đặt `options.setMaxInflight(100)` khớp với `mosquitto.conf`.
2. **Lệch múi giờ +7h qua ODBC `SQL_TIMESTAMP`:**
   - *Nguyên nhân:* ODBC `SQL_TIMESTAMP` không gửi kèm múi giờ; PostgreSQL đang để `TimeZone = Asia/Bangkok (+07)` nên hiểu timestamp UTC (khi `Use Local Time = No`) là `+07`, gây lệch 7 tiếng so với MQTT epoch ms.
   - *Khắc phục:* Đặt `Use Local Time = Yes` trong Kepware DataLogger (hoặc giữ `No` kèm `ConnSettings=SET TIME ZONE 'UTC'` trong DSN) → khớp 100% tới từng mili-giây (`VerifyHash` lọc trùng 6/6 bản ghi).

