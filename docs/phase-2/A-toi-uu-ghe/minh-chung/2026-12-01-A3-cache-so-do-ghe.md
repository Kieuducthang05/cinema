# Kết quả A3 · Cache sơ đồ ghế tĩnh

Đã triển khai A3 trên nhánh `phase2-a`, commit ứng dụng `819aea9e921dd4e9b513c5d26277a1f0b1303207`. Maven verify có **148 test PASS**, gồm 15 test mới. AT-04 và AT-05 có bằng chứng kiểm thử tự động; chủ việc A/C đã xác nhận **nghiệm thu A3 ngày 02/12/2026** trong chat.

Ở tải 100 workflow/giây, số lần đọc SQL sơ đồ tĩnh giảm ít nhất **100.00%** so A1 sau warm-up. Kết quả chi tiết được giữ riêng cho từng lượt; trạng thái ghế vẫn được đọc từ DB.

## 1. Phạm vi và thay đổi thực tế

| Thành phần | Công việc đã thực hiện | Mục đích |
| --- | --- | --- |
| `SeatLayoutReader` trong business/auditorium | Cổng đọc danh sách `Seat` theo `auditoriumId` | Business độc lập Spring và thư viện cache |
| `CachedSeatLayoutReader` trong persistence/auditorium | Cache danh sách bất biến, nạp một lần khi nhiều request cùng thiếu khóa | Giảm đọc cấu trúc phòng trên đường xem/đặt ghế |
| `ShowtimeService.pricedSeats` | Đọc qua cổng mới, tính lại giá cho từng ghế theo `basePrice` của suất | Hai suất chung phòng vẫn có giá riêng |
| `ShowtimeService.seatMap` | Giữ đường đọc occupancy từ PostgreSQL tại mỗi lần gọi | Hold, SOLD và hết hạn có trạng thái mới |
| `JpaAuditoriumRepository` và `SeatLayoutChanged` | Phát sự kiện trong transaction sau khi save/delete đã flush thành công | Gắn việc vô hiệu hóa với transaction ghi phòng |
| `SeatLayoutCacheConfig`, `application.yml`, `pom.xml` | TTL, số phòng tối đa và Caffeine 3.2.4 do Spring Boot quản lý phiên bản | Có giới hạn, cấu hình được và kiểm tra đầu vào lúc khởi động |
| Ba lớp test mới | 5 test cache, 8 test PostgreSQL, 2 test cấu hình | Bao phủ AT-04/AT-05 và các trường hợp cạnh tranh/rollback |

Các API đọc danh mục phòng vẫn dùng repository hiện có. A3 không thêm endpoint sửa sơ đồ; test sửa phòng đi qua `AuditoriumRepository.save` thực tế. Khi bổ sung API sửa phòng, dùng đường ghi này để nhận cùng cơ chế vô hiệu hóa. Không có migration mới trong A3.

Đọc mã tại [cache adapter](../../../../src/main/java/vn/edu/uet/cinema/persistence/auditorium/CachedSeatLayoutReader.java), [cấu hình](../../../../src/main/java/vn/edu/uet/cinema/config/SeatLayoutCacheConfig.java), [điểm tính giá và xem ghế](../../../../src/main/java/vn/edu/uet/cinema/business/showtime/ShowtimeService.java), [đường ghi phòng](../../../../src/main/java/vn/edu/uet/cinema/persistence/auditorium/JpaAuditoriumRepository.java).

## 2. Cách cache hoạt động

Khóa là `auditoriumId`. Giá trị chỉ chứa `List<Seat>` với UUID, hàng, số ghế và loại ghế; `label()` được tính từ hàng/số. Danh sách và từng record đều bất biến. Giá, `basePrice`, `HELD`, `SOLD`, thời hạn Hold và JPA entity không được lưu trong cache.

```mermaid
flowchart TD
    R[Đọc sơ đồ hoặc tạo Hold] --> V[Đọc và kiểm tra suất chiếu]
    V --> L[SeatLayoutReader theo auditoriumId]
    L --> C{Có transaction đang chạy?}
    C -->|Có| D[Đọc phòng và ghế từ DB trong transaction]
    C -->|Không| H{Cache còn hạn?}
    H -->|Có| S[Danh sách Seat bất biến]
    H -->|Không| M[Đọc DB rồi nạp cache]
    M --> S
    D --> P[Tính giá theo suất]
    S --> P
    P --> E[Xem ghế: ghép occupancy mới từ DB]
    P --> B[Đặt ghế: transaction và unique constraint trong DB]
```

`getScheduled` vẫn kiểm tra suất tồn tại/chưa hủy trước khi đọc sơ đồ ở luồng xem và đặt ghế. `AuditoriumService.get` khi tạo suất vẫn đọc phòng từ DB. Cache miss không lưu lỗi phòng không tồn tại hoặc lỗi đọc DB. TTL hết hạn thì lần đọc tiếp theo nạp lại; đọc cache không kéo dài TTL.

| Cấu hình | Mặc định | Ý nghĩa và điều kiện |
| --- | --- | --- |
| `app.seat-layout-cache.ttl` | `PT10M` | Hết hạn 10 phút sau khi nạp; phải dương |
| `app.seat-layout-cache.maximum-size` | `256` | Giới hạn số phòng theo chính sách `maximumSize`; phải ≥ 1 |

Có thể ghi đè lúc chạy, ví dụ `java -jar target/cinema-0.0.1-SNAPSHOT.jar --app.seat-layout-cache.ttl=PT5M --app.seat-layout-cache.maximum-size=128`. Đây là số phòng, không phải số byte RAM. Caffeine thu dọn theo maintenance; test dung lượng gọi `cleanUp()` rồi kiểm tra tối đa 2 phòng sau khi đọc 20 phòng. Số entry ước tính có thể vượt tạm thời trước maintenance. Entry hết hạn không được dùng để trả kết quả. Xem [chính sách eviction của Caffeine](https://github.com/ben-manes/caffeine/wiki/Eviction).

## 3. Commit, rollback và request đồng thời

1. `save` hoặc `deleteById` ghi/flush dữ liệu và phát `SeatLayoutChanged` trong transaction. Lỗi ràng buộc vẫn trả exception hiện có.
2. Listener chạy đồng bộ ở pha `AFTER_COMMIT`, xóa đúng khóa phòng. Lời gọi ghi hoàn tất thì lần đọc tiếp theo nạp dữ liệu mới hoặc báo `Auditorium not found`.
3. Transaction rollback không kích hoạt listener. Cache cũ được giữ và không chứa sơ đồ chưa commit.
4. Nếu bên gọi đang có transaction, reader bỏ qua cả đọc lẫn ghi shared cache. Transaction thấy dữ liệu của chính nó; kết quả cục bộ không được phát ra cache, kể cả khi cache đang rỗng.
5. `cache.get(key, loader)` nạp nguyên tử theo khóa. Nhiều request cùng thiếu khóa chia sẻ một lần nạp. Invalidation được tuần tự hóa với lần nạp đang chạy để sơ đồ cũ không còn trong cache sau khi thao tác vô hiệu hóa hoàn tất.

Listener chỉ thao tác bộ nhớ, không ghi DB sau commit. Thiết kế này dựa trên [atomic loading của Caffeine](https://github.com/ben-manes/caffeine/wiki/Population) và [vòng đời TransactionalEventListener của Spring](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/transaction/event/TransactionalEventListener.html).

Request đã bắt đầu trước khi thao tác ghi hoàn tất có thể nhận sơ đồ cũ. Ranh giới được kiểm tra là request tiếp theo sau khi thao tác ghi đã trả thành công. Bất kể cache, PostgreSQL và unique constraint tiếp tục quyết định việc giữ ghế.

## 4. Ma trận kiểm thử tính đúng

| Mã / yêu cầu | Test hoặc bằng chứng | Kết quả |
| --- | --- | --- |
| AT-04 · Thứ tự, loại và giá | `coldAndHotHaveIdenticalOrderedValuesAndHotExecutesNoLayoutSql`, `warmCacheKeepsPricesPerShowtimeAndOccupancyFreshAtExactHoldExpiry` | PASS: A1,A2,B1,B2,C1,C2, Standard/VIP/Couple đúng |
| AT-04 · Hai suất chung phòng | Làm nóng suất giá 100.000, đọc suất giá 150.000 | PASS: giá lần lượt 100.000/120.000/210.000 và 150.000/170.000/310.000 theo ba loại ghế |
| AT-04 · Giá snapshot của Hold | Tạo Hold ở suất thứ hai khi cache đã nóng | PASS: giá ghế Standard ghi booking là 150.000 |
| AT-04 · Trạng thái mới | Hold → HELD, bỏ Hold → AVAILABLE, thanh toán → SOLD | PASS trên PostgreSQL; thay đổi ở một suất không làm đổi trạng thái suất còn lại |
| AT-04 · Hết hạn chính xác | Trước hạn 1 microsecond và đúng `expiresAt` | PASS: HELD trước hạn, AVAILABLE đúng hạn |
| AT-04 · Suất hủy/không tồn tại | `cancelledAndMissingShowtimesStillFailAfterCacheWarmup` | PASS: cache nóng vẫn nhận Conflict/NotFound đúng business |
| AT-05 · Cold/hot | Hibernate Statistics, đọc cùng phòng hai lần | PASS: cold 2 prepared SQL, hot 0 SQL; danh sách bằng nhau |
| AT-05 · Ghi thành công | `changedLayoutIsVisibleOnlyAfterSuccessfulCommit` | PASS: transaction thấy dữ liệu mới; luồng ngoài thấy cache cũ trước commit; sau commit đọc được sơ đồ mới |
| AT-05 · Rollback khi cache nóng | `rolledBackChangeKeepsWarmCacheAndNeverPublishesTransactionLocalData` | PASS: shared cache giữ nguyên; DB giữ sơ đồ trước ghi |
| AT-05 · Rollback khi cache rỗng | `coldReadInsideRolledBackTransactionDoesNotPoisonSharedCache` | PASS: lần đọc trong transaction không làm bẩn cache |
| AT-05 · Xóa phòng | `committedDeleteInvalidatesButRolledBackDeletePreservesCachedRoom` | PASS: rollback giữ phòng; xóa commit xong thì reader báo NotFound |
| AT-05 · Ghi/xóa thất bại | `failedWriteAndForeignKeyDeleteDoNotEvictCommittedLayout` | PASS: trùng tên và FK suất chiếu không làm mất cache đã commit |
| TTL và bất biến | `expiresExactlyAtTtlWithoutExtendingOnReadAndKeepsImmutableOrder` | PASS: dùng Ticker điều khiển; trước 10 phút còn cache, đúng 10 phút phải đọc lại; không sửa được danh sách |
| Dung lượng và eviction | `boundsRoomCountAndReloadsEvictedLayout` | PASS: 20 phòng với giới hạn 2; sau maintenance ≤ 2; phòng bị đẩy ra được nạp lại đúng |
| Nạp lỗi | `missingRoomAndFailedLoadsAreNotCached` | PASS: lần đọc sau có thể thử lại |
| Nạp đồng thời | `concurrentColdReadersShareOneLoad` | PASS: 8 luồng dùng một lần gọi repository |
| Nạp cũ chạy cùng invalidation | `commitInvalidationCannotLeaveAnOldInFlightLoadCached` | PASS: sau invalidation, lần đọc tiếp theo nhận sơ đồ mới |
| Cấu hình | `SeatLayoutCacheConfigTest` | PASS: TTL/capacity dương hoạt động; 0 và số âm làm startup thất bại |
| Hồi quy và kiến trúc | Maven verify, gồm API/booking/concurrency/ArchitectureTest hiện có | PASS: 148 test, 0 failure, 0 error, 0 skipped |

Nguồn test: [cache](../../../../src/test/java/vn/edu/uet/cinema/persistence/auditorium/CachedSeatLayoutReaderTest.java), [PostgreSQL](../../../../src/test/java/vn/edu/uet/cinema/persistence/auditorium/SeatLayoutCachePersistenceTest.java), [cấu hình](../../../../src/test/java/vn/edu/uet/cinema/config/SeatLayoutCacheConfigTest.java). Kiểm thử transaction dùng Spring transaction thật và PostgreSQL Testcontainers; kiểm thử TTL/concurrency của cache dùng Caffeine thật và repository mock. Test TTL không đợi 10 phút theo đồng hồ thật.

Lượt verify đầu có 3 failure trong test mới: 2 ca cấu hình thiếu bộ chuyển Duration của Boot trong context test tối giản, 1 ca dùng ranh giới 1 nanosecond bị làm tròn theo độ chính xác PostgreSQL. Đã bổ sung conversion service và dùng 1 microsecond trước hạn. Lượt verify cuối PASS; log cả hai lượt được giữ trong bộ minh chứng.

## 5. Môi trường và phạm vi đo

| Thuộc tính | Giá trị |
| --- | --- |
| Thời gian Asia/Bangkok | 01/12/2026 22:27:13 đến 01/12/2026 22:41:56 |
| Kịch bản | browse và contention; 2 lượt, mỗi kịch bản warm-up 50 rồi đo 50 và 100 workflow/giây, 60 giây mỗi step |
| Máy | Intel i5-13420H, 12 logical CPU, RAM 15,53 GiB, Windows |
| Java | Java 21, ActiveProcessorCount=4, heap 512–1536 MB, affinity CPU 0–3 |
| PostgreSQL | 17.11, image khớp A1, quota 2 CPU, RAM 1536 MB |
| k6 / Hikari | k6 v2.3.0, CPU 4–5 / pool tối đa 10 |
| Cache | TTL PT10M, maximum-size 256, khởi tạo rỗng khi app bắt đầu mỗi lượt |
| Seed | 6.001 account, 4.500 showtime, 1.440 seat, 0 booking trước mỗi lượt |
| Snapshot đầu vào SHA-256 | `d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77` |
| Seed script SHA-256 | `d07c5705af0822194d9d61e9acd76e94b8263ec9d69197c474f0b2b079627fa4` |
| JAR A3 SHA-256 | `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9` |
| Commit A1 để so sánh | `17e6b66ad0bda127113173d917faa91c47b98abc` |

Snapshot đầu vào giống A1, gồm cùng UUID. Snapshot xuất lại có checksum riêng do bước bootstrap quay vòng mật khẩu Admin test và pg_dump sinh dump mới. `input-snapshot.json` lưu riêng checksum đầu vào để tránh nhầm hai tệp. Các thông số image, CPU, heap, Hikari, k6 và thời lượng được kiểm tra bằng script đối chiếu độc lập.

Browse bao gồm đọc danh sách suất và sơ đồ ghế; contention bao gồm giữ ghế và 409 dự kiến khi ghế đã có người giữ. Hai kịch bản kiểm tra cả hai điểm sử dụng `pricedSeats`. A3 đã chứa A2 nên p95 contention so A1 phản ánh tổng thay đổi A2+A3. Race và book có hồi quy trong test ứng dụng; phép đo tải đầy đủ bốn scenario, tải cao hơn 100 và bản tích hợp B/C thuộc A4.

## 6. Số liệu đo và đối chiếu

| Lượt | Scenario | Mục tiêu workflow/s | Đạt workflow/s | P95 HTTP ms | Checks | Lỗi | Dropped |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 50 | 50.02 | 12.76 | 100% | 0% | 0 |
| run-1 | browse | 100 | 100.02 | 10.53 | 100% | 0% | 0 |
| run-1 | contention | 50 | 50.00 | 33.90 | 100% | 0% | 0 |
| run-1 | contention | 100 | 100.02 | 26.84 | 100% | 0% | 0 |
| run-2 | browse | 50 | 50.02 | 11.52 | 100% | 0% | 0 |
| run-2 | browse | 100 | 100.02 | 10.41 | 100% | 0% | 0 |
| run-2 | contention | 50 | 50.02 | 32.15 | 100% | 0% | 0 |
| run-2 | contention | 100 | 100.02 | 27.84 | 100% | 0% | 0 |

Tổng 8 step đo, 54.011 HTTP request phase:load, 100% checks, 0 lỗi ngoài kỳ vọng, 0 dropped iteration và 0 deadlock. 4 phép đối chiếu PostgreSQL của contention PASS: số ghế bằng số booking tạo trừ số bỏ, mọi 409 được phân loại, không có ghế trùng. Đối chiếu DB cuối lượt: 30 booking và 30 booked_seat, 0 nhóm ghế trùng.

### SQL sơ đồ tĩnh ở tải 100

| Lượt | Scenario | Calls A1 → A3 | Calls/workflow A1 → A3 | Giảm | Tổng SQL ms A1 → A3 |
| --- | --- | --- | --- | --- | --- |
| run-1 | browse | 6001 → 0 | 1.0000 → 0.0000 | 100.00% | 1104.78 → 0.00 |
| run-1 | contention | 6002 → 0 | 1.0002 → 0.0000 | 100.00% | 1144.72 → 0.00 |
| run-2 | browse | 6001 → 0 | 1.0000 → 0.0000 | 100.00% | 1114.94 → 0.00 |
| run-2 | contention | 6002 → 0 | 1.0002 → 0.0000 | 100.00% | 1132.07 → 0.00 |

Calls lấy từ `pg_stat_statements` sau reset cho từng step, bao gồm setup/preflight của step. Mẫu số là số iteration thực tế. Công thức giảm: `100 × (1 − (calls_A3 / iterations_A3) / (calls_A1 / iterations_A1))`. Không tìm thấy SQL sơ đồ trong CSV được tính là 0 call; không gán thời gian trung bình giả cho câu SQL chưa chạy. Mục tiêu đã chốt ở A1 là giảm ít nhất 90% calls/workflow sau warm-up.

SQL đối chiếu giữ nguyên hình dạng:

```sql
select s1_0.auditorium_id, s1_0.id, s1_0.row_letter, s1_0.seat_number, s1_0.type
from seat s1_0
where s1_0.auditorium_id = $1
order by s1_0.row_letter, s1_0.seat_number;
```

SQL occupancy vẫn chạy trong browse sau khi cache nóng:

| Lượt | Workflow | Calls đọc occupancy | Kết quả |
| --- | --- | --- | --- |
| run-1 | 6001 | 6001 | PASS |
| run-2 | 6001 | 6001 | PASS |

### P95 từng endpoint ở tải 100

| Lượt | Scenario | Endpoint | P95 A1 ms | P95 A3 ms | Giới hạn ms | Đánh giá |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | showtimes | 11.74 | 7.47 | 12.92 | PASS |
| run-1 | browse | seatmap | 31.11 | 12.06 | 34.22 | PASS |
| run-1 | contention | hold | 33.39 | 26.84 | 36.73 | PASS |
| run-2 | browse | showtimes | 5.48 | 7.64 | 12.92 | PASS |
| run-2 | browse | seatmap | 14.64 | 11.90 | 34.22 | PASS |
| run-2 | contention | hold | 31.09 | 27.84 | 36.73 | PASS |

Giới hạn là 110% giá trị cao nhất của hai lượt A1 tại cùng endpoint và tải. Đây là phép đo local trên máy dùng chung, với các container nền được lưu trong `environment.json`. Kết quả SQL là bằng chứng chính cho cache. Không suy ra năng lực production hoặc mức giảm p95 riêng của cache từ hai lượt local này.

## 7. Cách chạy lại và kiểm tra bằng chứng

Từ repo Cinema trên nhánh `phase2-a`, bật Docker và dùng Java 21:

```powershell
.\mvnw.cmd verify
$env:A1_CONTAINER = 'cinema-a3-repeat-01'
$env:A1_MEASUREMENT = 'A3'
$env:A1_SCENARIOS = 'browse,contention'
$env:A1_MAX_RATE = '100'
$env:A1_DURATION = '60'
$env:A1_SEED_SNAPSHOT = (Resolve-Path '<snapshot-A1>/seed-snapshot.sql').Path
node loadtest/a1-baseline.mjs
```

Tên container phải chưa tồn tại. Runner tạo DB test riêng, tự dừng app/container khi xong; không dùng DB đang phát triển. Khởi động mới mỗi lượt làm cache rỗng; warm-up của mỗi kịch bản tách khỏi số đo. Benchmark đo ứng dụng đóng gói sau verify, không chạy song song Maven trong lúc lấy số liệu.

| Bằng chứng | Nội dung |
| --- | --- |
| [Số liệu A3 để review](2026-12-01-A3-so-lieu.json) | Metadata, hai lượt đo, SQL, p95, ngưỡng và kết quả đối chiếu |
| `loadtest/results/a1/2026-12-01T15-27-13-295Z/` | Dữ liệu thô local: environment, seed, results, summary k6, SQL CSV, telemetry và verification |
| `comparison.json`, `independent-check.json` | Script đọc lại raw summary/CSV/XML; xác nhận profile, snapshot, checks, SQL và DB |
| `target/a3/maven-verify.log`, `maven-verify-attempt-1.log` | Verify cuối PASS và lịch sử lượt đầu |
| `cinema-A3-2026-12-01.zip` | Bộ dữ liệu thô, log, XML test, script đối chiếu và manifest SHA-256 để chia sẻ ngoài Git |

Dữ liệu tải lớn và tài khoản seed giả được giữ ngoài Git theo quy ước repo. Tệp số liệu nhỏ đã commit để thành viên đọc kết quả mà không cần chạy lại. Khi chuyển bộ ZIP cho người khác, kiểm tra `manifest.sha256` trong bộ đó.

## 8. Đánh giá bàn giao và điểm cần giữ khi tích hợp B/C

| Hạng mục | Trạng thái kỹ thuật | Việc còn lại |
| --- | --- | --- |
| Cache tĩnh, cấu hình, TTL và dung lượng | PASS theo ma trận test | Đã nghiệm thu A3 ngày 02/12/2026; giữ chính sách maximumSize/maintenance và mặc định 256 phòng/10 phút |
| AT-04 · Giá/trạng thái/expiry | PASS | Chủ việc A/C đã nghiệm thu 02/12/2026 |
| AT-05 · Cold/hot, commit và rollback | PASS trong một instance | Chủ việc A/C đã nghiệm thu 02/12/2026 |
| Mục tiêu giảm SQL ≥ 90% tại tải 100 | PASS | Xem từng lượt trong bảng SQL |
| Guardrail p95 cùng tải | PASS | Xem từng endpoint trong bảng p95 |
| Nghiệm thu A3 | Hoàn thành | Chủ việc A/C đã xác nhận ngày 02/12/2026 trong chat |
| A4 và tích hợp B/C | Chưa thực hiện trong A3 | Chạy AT-01 đến AT-06 trên commit bàn giao/tích hợp |

Cache hiện ở bộ nhớ từng JVM. Invalidation sau commit có hiệu lực trong instance xử lý ghi. Nếu chạy nhiều instance hoặc sửa trực tiếp bằng SQL ngoài repository, cần cơ chế phát invalidation chung; TTL chỉ là thời gian làm mới dự phòng. Chưa có phép đo nhiều instance hay cam kết nhất quán xuyên node trong A3.

Người thực hiện B tiếp tục đọc giá từ snapshot booking và trạng thái ghế từ DB. Khi bọc thêm transaction quanh một luồng có gọi reader, reader sẽ đọc DB trong transaction để tránh lộ dữ liệu chưa commit; cần đo lại tác động ở A4. Mọi đường sửa/xóa phòng mới phải đi qua repository hiện có hoặc phát cùng sự kiện trong transaction. Không đưa giá, Hold hay trạng thái thanh toán vào cache sơ đồ.
