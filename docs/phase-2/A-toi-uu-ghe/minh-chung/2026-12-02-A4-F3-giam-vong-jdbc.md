# A4-F3 · Giảm vòng JDBC ở đường đọc và đo lại đầy đủ

Đã triển khai F3 trên `phase2-a`, ứng viên `37b891695481dc3081a888f88f9c3fd1a52fc8e9`, ngày 02/12/2026. Chủ việc A/C đã nghiệm thu F2 trong chat. **Trạng thái A4: Cần sửa.** Maven verify mới của F3: **154 test PASS, 0 failure/error/skipped**; A1 dựng mới từ source 17e6b66: **128 test PASS**. Các trạng thái nghiệm thu A1/A4 vẫn cần chủ việc xác nhận.

## 1. Kết luận và việc còn lại

F3 đã triển khai cách đọc đủ dữ liệu trong một SELECT và guard Pending chỉ đọc UUID. Sáu test PostgreSQL mới và toàn bộ 154 test PASS. Đối chứng focus xác nhận book giảm khoảng 10 → 9 SQL và 10 → 4 lời gọi COMMIT API/workflow; số lần mượn connection vẫn 5. Đây là giảm chi phí JDBC, chưa phải bằng chứng đã xử lý hết nguyên nhân chờ WAL/Hikari.

Hai lượt full của F3 và baseline A1 dựng mới đã chạy đủ bốn scenario, luôn có mốc100. Dữ liệu, SQL, kiểm tra DB và tính nhất quán audit PASS. **Các tiêu chí hiệu năng còn FAIL; A4/AT-06 giữ Cần sửa, chưa đủ điều kiện nghiệm thu phần A.**

Các điểm chưa đạt:

- run-1 / contention / hold: 38.91730 ms; ngưỡng lịch sử 36.72889 ms (FAIL), baseline mới 168.36708 ms (PASS).
- run-1 / race / 100: p95 200.70700 ms, dropped 0, step broke.
- run-1 / race / hold: 200.70700 ms; ngưỡng lịch sử 66.04123 ms (FAIL), baseline mới 195.74531 ms (FAIL).
- run-2 / race / 100: p95 359.26080 ms, dropped 0, step broke.
- run-2 / race / hold: 359.26080 ms; ngưỡng lịch sử 66.04123 ms (FAIL), baseline mới 195.74531 ms (FAIL).

Baseline A1 dựng mới cũng có common100 FAIL (run-1/book, run-2/contention, run-2/book). Nó cung cấp đối chứng cùng fixture/profile nhưng không phải bằng chứng baseline tải ổn định; guardrail mới được đánh giá cùng guardrail lịch sử và chất lượng tải của F3.

Việc tiếp theo để đóng A4:

1. Giữ nguyên ngưỡng và dữ liệu lần này. Tách bằng chứng chờ commit/WAL khỏi thời gian xử lý SQL/borrow ở các ca FAIL; chỉ số F2 và focus F3 chưa cô lập được nguyên nhân vật lý storage.
2. Thử riêng giả thuyết giảm INSERT thất bại trên tranh ghế: đọc hẹp ghế đã chiếm trong transaction ghi để tránh ghi rồi rollback khi đã biết xung đột. Vẫn phải giữ unique constraint và đường rollback → fresh read cho cuộc đua thật; cần test rollback đơn nhiều ghế, cleanup Hold hết hạn và thứ tự lỗi trước khi áp dụng. **Đây là phương án chưa triển khai/chưa chứng minh**, không tính vào kết quả F3 hiện tại.
3. Đo hai lượt A1/ứng viên với cùng fixture tương lai, cùng profile và đủ common100. Nếu môi trường đổi, ghi protocol/baseline trước đo. Không đổi pool/durability hoặc nới ngưỡng để chuyển FAIL thành PASS.

B có thể tiếp tục phần việc đã chốt; khi đổi persistence booking_item/booked_seat cần giữ hợp đồng Pending UUID, snapshot ghế đầy đủ và transaction rollback/fresh read. A1 còn thiếu nghiệm thu chủ việc; A2/A3 và F2 giữ xác nhận đã có. Không merge main/B/C trong đợt này.


## 2. Thay đổi triển khai

| Đường đi | Trước | F3 |
| --- | --- | --- |
| Guard một Pending còn hạn | Nạp Booking và collection ghế dù chỉ dùng id | SELECT scalar UUID, cùng điều kiện status/expiresAt và cùng thứ tự kiểm tra lỗi |
| Đọc booking theo id/Pending/danh sách khách | Đọc entity, lazy load ghế trong transaction bao ngoài | Một SELECT fetch đủ ghế cùng snapshot, chuyển DTO hoàn chỉnh sau khi query đóng |
| Đọc một suất | CRUD findById có transaction read-only mặc định | Declared query độc lập, một SELECT; caller có transaction thì vẫn tham gia |
| Tạo Hold, retry và lỗi tranh ghế | Transaction ghi, unique constraint, rollback rồi fresh read | Giữ nguyên |
| Confirm/abandon/cancel | Conditional update/delete và thứ tự khóa đang có | Giữ nguyên |

Đọc độc lập vẫn có transaction statement của PostgreSQL; F3 bỏ transaction bao ngoài của ứng dụng ở các câu SELECT đã lấy đủ dữ liệu. Không gắn transaction bao toàn bộ BookingService. Port mới findLivePendingId có default dựa trên method cũ, giữ tương thích adapter in-memory/B. Business vẫn độc lập framework và ArchitectureTest đã PASS.

Mã chính: [BookingRepository](../../../../src/main/java/vn/edu/uet/cinema/business/booking/BookingRepository.java), [BookingService](../../../../src/main/java/vn/edu/uet/cinema/business/booking/BookingService.java), [BookingEntityRepository](../../../../src/main/java/vn/edu/uet/cinema/persistence/booking/BookingEntityRepository.java), [JpaBookingRepository](../../../../src/main/java/vn/edu/uet/cinema/persistence/booking/JpaBookingRepository.java), [ShowtimeEntityRepository](../../../../src/main/java/vn/edu/uet/cinema/persistence/showtime/ShowtimeEntityRepository.java), [JpaShowtimeRepository](../../../../src/main/java/vn/edu/uet/cinema/persistence/showtime/JpaShowtimeRepository.java).

## 3. Kiểm thử mới và hồi quy

[BookingReadPersistenceTest](../../../../src/test/java/vn/edu/uet/cinema/persistence/booking/BookingReadPersistenceTest.java) có sáu ca PostgreSQL thực tế:

| Ca | Điều đã kiểm tra | Kết quả |
| --- | --- | --- |
| F3-T01 | Booking nhiều ghế có đủ id/status/giá/ghế, một prepared SELECT và 0 transaction bao ngoài theo Hibernate | PASS |
| F3-T02 | Danh sách khách đủ ghế, mới nhất trước, không N+1; một SELECT | PASS |
| F3-T03 | Guard chỉ nạp UUID, không hydrate entity/collection; trước hạn 1 microsecond còn hiệu lực, đúng expiresAt thì hết | PASS |
| F3-T04 | Full Pending read đủ ghế; đọc lại sau confirm trả rỗng | PASS |
| F3-T05 | Suất đọc mới sau cancel, booking bị dọn thấy mất; không cache trạng thái suất | PASS |
| F3-T06 | Đọc thấy write trong transaction caller; caller rollback thì lần đọc sau vẫn PENDING | PASS |

Toàn bộ 154 test được chạy mới, gồm các ca cạnh tranh cùng ghế, thứ tự lỗi, rollback đơn nhiều ghế, conditional payment, cancel đồng thời và cache/TTL/invalidation A2/A3. Baseline A1 được dựng trong archive source riêng và chạy mới 128 test, không checkout/merge nhánh. Gate 148 của JAR trước sửa chỉ dùng làm tham chiếu kế thừa cho đối chứng focus, không gọi đó là test mới.

## 4. Protocol, môi trường và tính tương đương

- JAR trước F3: `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9`; JAR F3: `c3a65cfc7d955fbce8a9e6d49cb542ba6626c9a6c4ef7cb9980535b31a5b322c`.
- Snapshot: `8ae0dabab577797cf7b0ee7aa373bf367bc334ba3e9bdbf990fdd59502afb3bb`, là fixture F2 chỉ dịch starts_at/ends_at +24h của 4.500 suất so input A1 gốc. UUID/giá/cardinality giữ nguyên; mỗi lượt 6.001 account, 4.500 showtime, 1.440 seat, 0 booking; pastShowtimes=0.
- Java21 ActiveProcessorCount4, CPU0–3, heap512–1536MB, Hikari10; PG17.11 cùng image 2CPU/1536MB; k6 v2.3.0 CPU4–5; cache PT10M/256 ở bản A. Không thay fsync, synchronous_commit, full_page_writes hoặc storage. environment.json ghi giá trị thực, audit yêu cầu các cờ durability đều on.
- Focus trước/sau: hai lượt contention/book mỗi bản, warm-up50/60s rồi100/60s, cùng agent/JFR/PG monitor20Hz. Calibration của đúng agent đã kiểm chứng ở F2 được kế thừa; audit kiểm tra SHA agent, hai JAR, coverage HTTP, span inclusive/exclusive, PID và thời gian.
- Full A1/F3: hai lượt đủ bốn scenario mỗi bản, không JFR/native sampler/monitor F2; giữ telemetry chuẩn. Chạy warm-up50, đo50 rồi luôn đo100; sau đó tăng tải đến800 hoặc dừng/midpoint theo grader. Quyết định cuối cùng được ghim trước full load ở commit `8bf5088f543e191443b0685505f5e0bd48b0b8dc`. Nó thay phương án 100-trước-50 ban đầu để giữ lịch sử làm nóng A1 và vẫn tránh thiếu mốc100 khi50 FAIL. Hai protocol trước focus/trước full đều giữ trong bộ raw.
- Giữ guardrail A1 lịch sử, đồng thời dựng baseline mới cùng fixture. Không thay ngưỡng sau đo, không bỏ step FAIL/dropped. Các container nền không bị can thiệp; mức tải nền có thể dao động theo thời điểm. Hai lượt, thứ tự trước/sau cố định chưa tách được mọi ảnh hưởng môi trường.

| Bản full | Bắt đầu Asia/Bangkok | Kết thúc Asia/Bangkok | Commit ứng dụng | JAR SHA-256 |
| --- | --- | --- | --- | --- |
| a1 | 02/12/2026 15:43:12 | 02/12/2026 16:28:18 | 17e6b66ad0bda127113173d917faa91c47b98abc | cef723d8f0057ba53655b644cf2ce915c581cd610da0f6fe1b78f047e927a7aa |
| after | 02/12/2026 16:28:21 | 02/12/2026 17:21:32 | 37b891695481dc3081a888f88f9c3fd1a52fc8e9 | c3a65cfc7d955fbce8a9e6d49cb542ba6626c9a6c4ef7cb9980535b31a5b322c |

## 5. Đối chứng cơ chế F3

| Lượt | Scenario | SQL calls/workflow trước → sau | COMMIT API/workflow trước → sau | Borrow/workflow trước → sau | Tổng Usage ms/workflow trước → sau |
| --- | --- | --- | --- | --- | --- |
| run-1 | contention | 7.034 → 6.847 | 4.806 → 0.807 | 3.607 → 3.609 | 41.56 → 30.70 |
| run-1 | book | 10.000 → 9.006 | 10.000 → 4.000 | 5.000 → 5.000 | 112.54 → 69.60 |
| run-2 | contention | 7.090 → 6.892 | 4.818 → 0.816 | 3.632 → 3.627 | 41.72 → 29.06 |
| run-2 | book | 10.001 → 9.003 | 10.000 → 4.000 | 5.000 → 5.000 | 72.06 → 67.63 |

COMMIT ở đây là lời gọi PgConnection.commit, có cả lời gọi không gửi thêm lệnh DB; không phải số lần WAL fsync. pg_stat_statements không có dòng COMMIT không được diễn giải thành DB không commit. Usage chồng lấp SQL/transaction và được báo riêng; SQL trong acquire được loại trùng khi phân rã request. Các số cấu trúc theo workflow xác nhận giảm vòng JDBC, còn chênh lệch latency/Usage giữa hai thời điểm chỉ là quan sát.

| Bản focus | Lượt | Scenario | P95 HTTP ms | Dropped | Step |
| --- | --- | --- | --- | --- | --- |
| before | run-1 | contention | 261.46 | 0 | broke |
| before | run-1 | book | 6443.51 | 853 | broke |
| before | run-2 | contention | 484.34 | 10 | broke |
| before | run-2 | book | 558.26 | 14 | broke |
| after | run-1 | contention | 272.95 | 2 | broke |
| after | run-1 | book | 475.43 | 35 | broke |
| after | run-2 | contention | 249.96 | 10 | broke |
| after | run-2 | book | 461.90 | 21 | broke |

Focus có profiler nên không dùng các điểm này để đóng SLA full. Mọi warm-up, request, SQL lỗi23505/rollback/fresh read và span/JFR đã chọn đều có trong raw. Native CSV dùng stack ID + stacks.csv, giữ nguyên sự kiện thuộc sáu loại được chọn và tối đa48 frame; JFR thô giữ local.

## 6. Mốc tải 100 của full load

| Lượt | Scenario | A1 mới p95 ms | F3 p95 ms | F3 workflow/s | Dropped F3 | Step F3 |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 67.60 | 9.94 | 100.02 | 0 | held |
| run-1 | contention | 97.21 | 38.92 | 100.02 | 0 | held |
| run-1 | race | 177.95 | 200.71 | 100.02 | 0 | broke |
| run-1 | book | 330.01 | 50.03 | 100.02 | 0 | held |
| run-2 | browse | 46.64 | 9.47 | 100.02 | 0 | held |
| run-2 | contention | 153.06 | 28.64 | 100.02 | 0 | held |
| run-2 | race | 139.86 | 359.26 | 100.02 | 0 | broke |
| run-2 | book | 183.23 | 40.06 | 100.02 | 0 | held |

| Lượt | Scenario | Endpoint | A1 mới ms | F3 ms | Giới hạn A1 mới ms | Mới | Giới hạn lịch sử ms | Lịch sử |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | showtimes | 71.47 | 9.46 | 78.61249 | PASS | 12.91785 | PASS |
| run-1 | browse | seatmap | 66.08 | 10.02 | 72.69317 | PASS | 34.22254 | PASS |
| run-1 | contention | hold | 97.21 | 38.92 | 168.36708 | PASS | 36.72889 | FAIL |
| run-1 | race | hold | 177.95 | 200.71 | 195.74531 | FAIL | 66.04123 | FAIL |
| run-1 | book | hold | 418.67 | 68.01 | 460.53354 | PASS | 145.32265 | PASS |
| run-1 | book | payment | 223.93 | 39.75 | 246.32668 | PASS | 90.23729 | PASS |
| run-2 | browse | showtimes | 28.38 | 8.43 | 78.61249 | PASS | 12.91785 | PASS |
| run-2 | browse | seatmap | 61.60 | 10.26 | 72.69317 | PASS | 34.22254 | PASS |
| run-2 | contention | hold | 153.06 | 28.64 | 168.36708 | PASS | 36.72889 | PASS |
| run-2 | race | hold | 139.86 | 359.26 | 195.74531 | FAIL | 66.04123 | FAIL |
| run-2 | book | hold | 396.34 | 46.35 | 460.53354 | PASS | 145.32265 | PASS |
| run-2 | book | payment | 109.44 | 31.34 | 246.32668 | PASS | 90.23729 | PASS |

Các giới hạn tính từ p95 cao nhất hai lượt của cùng baseline ×1,10, dùng giá trị chưa làm tròn. Thứ tự làm nóng giống A1 trong các bước bình thường; nếu50 FAIL,100 vẫn được đo để giữ dữ liệu bắt buộc. Kết quả A1 lịch sử và bộ F1/F2 cũ được giữ nguyên, không thay bằng baseline mới cho đẹp số liệu.

## 7. SQL mục tiêu và đối chiếu DB

| Lượt | Scenario | Layout calls A1 mới | Layout calls F3 | Giảm calls/workflow % | Giảm conflict rows/call % |
| --- | --- | --- | --- | --- | --- |
| run-1 | browse | 6001 | 0 | 100.00000 | — |
| run-1 | contention | 6002 | 1 | 99.98334 | 89.11246 |
| run-1 | race | 6001 | 0 | 100.00000 | — |
| run-1 | book | 6004 | 1 | 99.98337 | — |
| run-2 | browse | 6001 | 0 | 100.00000 | — |
| run-2 | contention | 5994 | 1 | 99.98334 | 89.12612 |
| run-2 | race | 6002 | 0 | 100.00000 | — |
| run-2 | book | 5979 | 1 | 99.98337 | — |

Layout giảm theo tỷ lệ calls/iterations; mục tiêu ≥90%. Conflict rows/call chỉ chấm contention, mục tiêu ≥80%; race có baseline gần1 row/call nên ghi riêng trong JSON. Occupancy browse vẫn được đọc mới từ DB, audit so calls với workflow. CSV gồm setup sau reset, HTTP phase:load loại setup; không dùng thời gian EXPLAIN thay số đo tải.

| Bản | Lượt | Hold | Paid | Booking | CONFIRMED | Ghế | PENDING | Trùng ghế | Booking dở | Sai giá |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| a1 | run-1 | 11968 | 11968 | 11968 | 11968 | 11968 | 0 | 0 | 0 | 0 |
| a1 | run-2 | 11958 | 11958 | 11958 | 11958 | 11958 | 0 | 0 | 0 | 0 |
| after | run-1 | 32952 | 32952 | 32952 | 32952 | 32952 | 0 | 0 | 0 | 0 |
| after | run-2 | 31984 | 31984 | 31984 | 31984 | 31984 | 0 | 0 | 0 | 0 |

Đối chiếu book gồm warm-up và mọi step của khách1–2000; trùng ghế/booking dở kiểm tra toàn DB. Full F3 có 16 kiểm tra contention/race; gate kiểm tra đơn nhiều ghế riêng trên PostgreSQL. Các ca đã audit phải khớp số giữ ghế/thanh toán/DB; audit exit0 xác nhận nhất quán, không biến step FAIL thành PASS.

## 8. Giới hạn tải và mọi step

| Lượt | Scenario | A1 mới target đạt cao nhất | F3 target đạt cao nhất | P95 F3 ms |
| --- | --- | --- | --- | --- |
| run-1 | browse | 150 | 200 | 11.84 |
| run-1 | contention | 100 | 200 | 117.32 |
| run-1 | race | 100 | 75 | 38.34 |
| run-1 | book | Chưa có step đạt | 100 | 50.03 |
| run-2 | browse | 150 | 400 | 86.17 |
| run-2 | contention | 75 | 200 | 151.67 |
| run-2 | race | 100 | 50 | 71.18 |
| run-2 | book | Chưa có step đạt | 100 | 40.06 |

Mức cao nhất đạt chỉ trong các target đã thử, không phải công suất production. Warm-up không dùng chọn capacity. Nếu có bước thấp FAIL nhưng mốc100 bắt buộc PASS, vẫn giữ cả hai và không suy khoảng chưa thử. Quá tải là phép tìm giới hạn, không bị xóa khỏi báo cáo.

| Bản | Lượt | Scenario | Target/s | Đạt/s | P95 ms | Dropped | Kết quả/lý do |
| --- | --- | --- | --- | --- | --- | --- | --- |
| a1 | run-1 | browse | 50 | 50.02 | 44.66 | 0 | Đạt |
| a1 | run-1 | browse | 100 | 100.02 | 67.60 | 0 | Đạt |
| a1 | run-1 | browse | 200 | 199.20 | 385.54 | 48 | p95 > 200ms; dropped iterations |
| a1 | run-1 | browse | 150 | 150.00 | 103.43 | 0 | Đạt |
| a1 | run-1 | contention | 50 | 50.00 | 68.49 | 0 | Đạt |
| a1 | run-1 | contention | 100 | 100.02 | 97.21 | 0 | Đạt |
| a1 | run-1 | contention | 200 | 197.98 | 1724.18 | 122 | p95 > 200ms; dropped iterations |
| a1 | run-1 | contention | 150 | 149.58 | 689.15 | 26 | p95 > 200ms; dropped iterations |
| a1 | run-1 | race | 50 | 50.00 | 82.89 | 0 | Đạt |
| a1 | run-1 | race | 100 | 100.00 | 177.95 | 0 | Đạt |
| a1 | run-1 | race | 200 | 185.13 | 4323.44 | 893 | p95 > 200ms; dropped iterations; achieved < 95% |
| a1 | run-1 | race | 150 | 145.62 | 3194.52 | 263 | p95 > 200ms; dropped iterations |
| a1 | run-1 | book | 50 | 49.58 | 144.97 | 26 | dropped iterations |
| a1 | run-1 | book | 100 | 99.87 | 330.01 | 9 | p95 > 200ms; dropped iterations |
| a1 | run-2 | browse | 50 | 50.02 | 58.90 | 0 | Đạt |
| a1 | run-2 | browse | 100 | 100.02 | 46.64 | 0 | Đạt |
| a1 | run-2 | browse | 200 | 199.47 | 523.09 | 33 | p95 > 200ms; dropped iterations |
| a1 | run-2 | browse | 150 | 150.02 | 100.39 | 0 | Đạt |
| a1 | run-2 | contention | 50 | 50.02 | 55.61 | 0 | Đạt |
| a1 | run-2 | contention | 100 | 99.88 | 153.06 | 8 | dropped iterations |
| a1 | run-2 | contention | 75 | 75.00 | 39.13 | 0 | Đạt |
| a1 | run-2 | race | 50 | 50.02 | 103.79 | 0 | Đạt |
| a1 | run-2 | race | 100 | 100.02 | 139.86 | 0 | Đạt |
| a1 | run-2 | race | 200 | 194.93 | 2959.11 | 305 | p95 > 200ms; dropped iterations |
| a1 | run-2 | race | 150 | 150.02 | 467.14 | 0 | p95 > 200ms |
| a1 | run-2 | book | 50 | 49.90 | 192.31 | 7 | dropped iterations |
| a1 | run-2 | book | 100 | 99.45 | 183.23 | 34 | dropped iterations |
| after | run-1 | browse | 50 | 50.02 | 10.37 | 0 | Đạt |
| after | run-1 | browse | 100 | 100.02 | 9.94 | 0 | Đạt |
| after | run-1 | browse | 200 | 200.02 | 11.84 | 0 | Đạt |
| after | run-1 | browse | 400 | 351.33 | 1621.39 | 2867 | p95 > 200ms; dropped iterations; achieved < 95% |
| after | run-1 | browse | 300 | 299.85 | 68.03 | 10 | dropped iterations |
| after | run-1 | contention | 50 | 50.02 | 30.25 | 0 | Đạt |
| after | run-1 | contention | 100 | 100.02 | 38.92 | 0 | Đạt |
| after | run-1 | contention | 200 | 200.00 | 117.32 | 0 | Đạt |
| after | run-1 | contention | 400 | 400.02 | 281.61 | 0 | p95 > 200ms |
| after | run-1 | contention | 300 | 300.00 | 233.81 | 0 | p95 > 200ms |
| after | run-1 | race | 50 | 50.02 | 44.11 | 0 | Đạt |
| after | run-1 | race | 100 | 100.02 | 200.71 | 0 | p95 > 200ms |
| after | run-1 | race | 75 | 75.02 | 38.34 | 0 | Đạt |
| after | run-1 | book | 50 | 50.00 | 33.91 | 0 | Đạt |
| after | run-1 | book | 100 | 100.02 | 50.03 | 0 | Đạt |
| after | run-1 | book | 200 | 199.25 | 562.80 | 46 | p95 > 200ms; dropped iterations |
| after | run-1 | book | 150 | 149.92 | 175.78 | 6 | dropped iterations |
| after | run-2 | browse | 50 | 50.00 | 11.41 | 0 | Đạt |
| after | run-2 | browse | 100 | 100.02 | 9.47 | 0 | Đạt |
| after | run-2 | browse | 200 | 200.00 | 9.10 | 0 | Đạt |
| after | run-2 | browse | 400 | 400.02 | 86.17 | 0 | Đạt |
| after | run-2 | browse | 800 | 538.05 | 2347.83 | 15717 | p95 > 200ms; dropped iterations; achieved < 95% |
| after | run-2 | browse | 600 | 597.30 | 404.75 | 163 | p95 > 200ms; dropped iterations |
| after | run-2 | contention | 50 | 50.02 | 37.16 | 0 | Đạt |
| after | run-2 | contention | 100 | 100.02 | 28.64 | 0 | Đạt |
| after | run-2 | contention | 200 | 200.00 | 151.67 | 0 | Đạt |
| after | run-2 | contention | 400 | 273.95 | 9329.11 | 7563 | p95 > 200ms; dropped iterations; achieved < 95% |
| after | run-2 | contention | 300 | 283.90 | 3285.71 | 967 | p95 > 200ms; dropped iterations; achieved < 95% |
| after | run-2 | race | 50 | 50.02 | 71.18 | 0 | Đạt |
| after | run-2 | race | 100 | 100.02 | 359.26 | 0 | p95 > 200ms |
| after | run-2 | race | 75 | 74.90 | 418.33 | 7 | p95 > 200ms; dropped iterations |
| after | run-2 | book | 50 | 50.02 | 50.71 | 0 | Đạt |
| after | run-2 | book | 100 | 100.02 | 40.06 | 0 | Đạt |
| after | run-2 | book | 200 | 189.02 | 1527.38 | 660 | p95 > 200ms; dropped iterations; achieved < 95% |
| after | run-2 | book | 150 | 144.00 | 994.82 | 361 | p95 > 200ms; dropped iterations |

Full F3: 35 step, 608,737 request phase:load, 28367 dropped gồm cả quá tải, 0 deadlock DB ghi nhận. Checks toàn bộ step100%: True; lỗi ngoài kỳ vọng0: True.

| Bản | Lượt | Warm-up50 | P95 ms | Dropped | Step |
| --- | --- | --- | --- | --- | --- |
| a1 | run-1 | browse | 399.61 | 17 | broke |
| a1 | run-1 | contention | 575.60 | 8 | broke |
| a1 | run-1 | race | 83.94 | 0 | held |
| a1 | run-1 | book | 45.91 | 0 | held |
| a1 | run-2 | browse | 32.48 | 0 | held |
| a1 | run-2 | contention | 209.31 | 0 | broke |
| a1 | run-2 | race | 54.64 | 0 | held |
| a1 | run-2 | book | 198.56 | 4 | broke |
| after | run-1 | browse | 13.80 | 0 | held |
| after | run-1 | contention | 38.72 | 0 | held |
| after | run-1 | race | 61.47 | 0 | held |
| after | run-1 | book | 35.02 | 0 | held |
| after | run-2 | browse | 11.31 | 0 | held |
| after | run-2 | contention | 43.98 | 0 | held |
| after | run-2 | race | 50.71 | 0 | held |
| after | run-2 | book | 27.71 | 0 | held |

## 9. Đánh giá hoàn thành

| Tiêu chí | Kết quả |
| --- | --- |
| Gate mới F3 154 test và baseline A1 128 test | PASS |
| Common100 đủ hai lượt/bốn scenario | PASS |
| Common100 đạt step, checks100%, lỗi/dropped0 | CHƯA ĐẠT |
| P95 endpoint ≤110% baseline mới | CHƯA ĐẠT |
| Giữ và đạt guardrail A1 lịch sử | CHƯA ĐẠT |
| Layout giảm ≥90% calls/workflow | PASS |
| Conflict contention giảm ≥80% rows/call | PASS |
| Tính đúng DB theo raw/audit | PASS |
| Kết luận kỹ thuật A4 | Cần sửa |

AT-01 có baseline/hash/profile/gate mới và lịch sử để chủ việc duyệt. AT-02/03/04/05 được chạy hồi quy trong154 test; AT-06 theo các tiêu chí trên. F2 đã được chủ việc nghiệm thu, A2/A3 giữ nghiệm thu cũ; A1/A4 chưa có xác nhận đóng. B/C và INT cần đo/kiểm thử lại trên commit tích hợp.

Khi B2 thay storage booking_item/booked_seat, rà lại các query fetch đủ ghế/Pending ID cùng hợp đồng domain, giữ rollback + fresh conflict read và chạy lại test snapshot/transaction. Các transaction quota/provider và thứ tự khóa chung thuộc B/C/INT, không được coi đã nghiệm thu bởi F3.

## 10. Tệp bàn giao và kiểm tra lại

- [Số liệu F3](2026-12-02-A4-F3-so-lieu.json), [bảng theo dõi](../../04-theo-doi-nghiem-thu.md), [báo cáo F2 đã nghiệm thu](2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md).
- [Công cụ F3](../../../../loadtest/f3/README.vi.md), [auditor focus](../../../../loadtest/f3/focus-audit.py), [auditor full](../../../../loadtest/f3/full-audit.py).
- Raw gốc theo target/a4-f3/run-index.json; bản tập hợp ở target/a4-f3/focus-evidence và full-evidence. Gói cinema-A4-F3-2026-12-02.zip có raw, fixture, gates/log, nguồn audit, metadata và manifest; tệp lớn giữ ngoài Git. JFR thô giữ local, checksum đi kèm.

Sau giải nén, kiểm tra manifest rồi dùng Python chuẩn:

```text
python verification/focus-audit.py replay-repo results/focus
python verification/full-audit.py replay-repo results/full
```

Hai audit kiểm tra tính nhất quán/coverage và tái tạo analysis.json; người duyệt vẫn phải đọc các cờ hiệu năng. Khi chạy tải mới, fixture phải còn suất tương lai, tên container mới và JAR/hash/plan mới đúng source. Xem hướng dẫn công cụ; không dùng nguyên fixture đã hết thời điểm như phép đo tương đương. Nền tảng declared query được đối chiếu [tài liệu Spring Data JPA](https://docs.spring.io/spring-data/jpa/reference/jpa/transactions.html) và đã kiểm thử trên đúng dependency của bản build.
