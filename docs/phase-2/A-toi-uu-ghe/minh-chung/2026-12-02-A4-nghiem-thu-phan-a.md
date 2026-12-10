# A4 · Kết quả nghiệm thu hiệu năng và tính đúng phần A

Đã thực hiện A4 trên `phase2-a`, commit đo `9732c4b33912fd831299433b6f3ca03d8dec18fe`, ngày 02/12/2026. Mã nghiệp vụ giữ nguyên bản A3 `819aea9`; A4 bổ sung đối chiếu hậu tải trong runner và tài liệu. Chủ việc A/C đã nghiệm thu A2 ngày 01/12 và A3 ngày 02/12/2026. Trạng thái A4: **Cần sửa / xác minh độ trễ**.

**A4 chưa đủ điều kiện nghiệm thu hiệu năng.** Bộ đầy đủ còn vi phạm p95 ở tải 100. run-2/book có p95 HTTP 206.04 ms, vượt 200 ms. SQL xung đột trong contention giảm ít nhất **89.12% rows/call**; SQL sơ đồ tĩnh giảm ít nhất **99.98% calls/workflow** tại tải 100. Kết quả guardrail p95: **CHƯA ĐẠT**. Các kết quả quá tải và warm-up được giữ riêng để người duyệt thấy đầy đủ giới hạn phép đo.

> Cập nhật sau A4: [A4-F1 ngày 02/12/2026](2026-12-02-A4-F1-do-lai-khong-sampler.md) đã đo lại không native sampler/JFR; còn FAIL/thiếu dữ liệu, A4 giữ Cần sửa. Các bảng dưới là số liệu A4 gốc, được giữ nguyên.

## 1. Phạm vi và điều kiện nghiệm thu

Phép đo kiểm tra phần A trước tích hợp B/C. Luồng book dùng thanh toán giả lập pha 1 đang có trong repo. Những kiểm tra cần cổng thanh toán, hạn mức, xác minh email và commit tích hợp vẫn thuộc B/C/INT.

| Tiêu chí chốt tại A1 | Cách kiểm tra ở A4 | Kết quả |
| --- | --- | --- |
| A2: giảm ≥ 80% rows/call trong contention ở tải 100 | SQL cũ đọc toàn suất so với SQL mới lọc ghế yêu cầu | PASS |
| A3: giảm ≥ 90% calls/workflow sơ đồ ở tải 100 sau warm-up | Cùng snapshot, pg_stat_statements reset từng step | PASS |
| P95 từng endpoint ở tải 100 ≤ 110% giá trị cao nhất hai lượt A1 | Tách showtimes, seatmap, hold, payment | FAIL |
| Tải 100: đạt tiêu chí step, checks 100%, lỗi ngoài kỳ vọng 0, dropped 0, không ghế trùng | Raw summary và đối chiếu DB | FAIL |
| Step tăng tải | report.py: p95 ≤ 200 ms, lỗi ≤ 1%, checks ≥ 99%, không dropped và đạt ≥ 95% tốc độ mục tiêu | Giữ phân loại từng step ở bảng dưới |

Mỗi lượt có browse/contention/race/book theo đúng thứ tự A1. Mỗi kịch bản làm nóng 50 workflow/giây trong 60 giây; đo 50, 100, 200, 400, 800 đến khi vượt tiêu chí. Sau step vượt tiêu chí, thử thêm một mức giữa mức đạt gần nhất và mức vừa vượt. Đây là tìm khoảng giới hạn theo bộ chạy hiện có, chưa xác định chính xác năng lực tối đa.

## 2. Môi trường và tính tương đương của dữ liệu

| Thuộc tính | Giá trị |
| --- | --- |
| Thời gian Asia/Bangkok | 02/12/2026 00:15:15 đến 02/12/2026 01:07:39 |
| Mốc A1 | `17e6b66ad0bda127113173d917faa91c47b98abc` |
| Commit A4 | `9732c4b33912fd831299433b6f3ca03d8dec18fe` |
| Java và pool | Java 21, ActiveProcessorCount=4, heap 512–1536 MB, affinity CPU 0–3, Hikari 10 |
| PostgreSQL | 17.11, cùng image digest A1, quota 2 CPU / RAM 1536 MB |
| k6 | v2.3.0, cùng phiên bản A1, affinity CPU 4–5 |
| Máy | Intel i5-13420H, 12 logical CPU, RAM 15,53 GiB, Windows |
| Cache A3 | PT10M, maximum-size 256; app khởi động lại trước mỗi lượt |
| Seed đầu mỗi lượt | 6.001 account, 4.500 showtime, 1.440 seat, 0 booking |
| Snapshot đầu vào SHA-256 | `d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77` |
| Seed script SHA-256 | `d07c5705af0822194d9d61e9acd76e94b8263ec9d69197c474f0b2b079627fa4` |
| JAR A4 SHA-256 | `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9` |

`source-comparison.json` xác nhận không đổi mã production so A3, không đổi k6/seed so mốc A1. Runner chỉ thêm kiểm tra book sau khi mọi step đã kết thúc, cùng seed-timing.json. Vì vậy các truy vấn đối chiếu mới không đi vào CSV thống kê SQL của step. Thu thập CPU/RAM đọc đúng tiến trình Java/k6 là con của runner A4.

Đã phục hồi đúng snapshot A1, giữ UUID và thứ tự suất chiếu. `seed-timing.json` xác nhận 0 suất đã qua giờ khi bắt đầu mỗi lượt. Suất đầu lúc 09:00 ngày 02/12/2026, dải dữ liệu đến 14/02/2027. Snapshot xuất lại có checksum khác vì bootstrap quay vòng mật khẩu Admin test và pg_dump sinh dump mới; checksum đầu vào được giữ riêng.

## 3. Đối chiếu AT-01 đến AT-06

| Ca | Bằng chứng thực thi | Kết quả kỹ thuật |
| --- | --- | --- |
| AT-01 | Đọc lại 37 raw summary A1 bằng report.py; kiểm tra checksum, profile và 18 đối chiếu DB cũ; giữ mục tiêu đã chốt | PASS; xác nhận chủ việc cho A1 vẫn theo bảng theo dõi |
| AT-02 | BookingPersistenceTest: 10 luồng giữ cùng ghế, đơn nhiều ghế rollback; BookingApiTest; SQL invariant từng step contention/race A4 | PASS: bên thắng/thua đúng, không booking ghi dở hoặc ghế trùng |
| AT-03 | JpaBookingRepositoryTest: chỉ đọc ghế request, giữ thứ tự lỗi, Clock hiện tại; PostgreSQL kiểm tra hết hạn/refunded và SQL đo A4 | PASS: danh sách xung đột đúng, rỗng hợp lệ khi ghế vừa được nhả |
| AT-04 | SeatLayoutCachePersistenceTest: hai suất chung phòng khác giá, Hold/abandon/pay, ngay trước hạn 1 microsecond và đúng expiresAt | PASS: giá riêng theo suất, trạng thái mới từ DB, cache không lẫn giá/trạng thái |
| AT-05 | Cache unit test và PostgreSQL transaction thật: cold/hot, commit/rollback, xóa/thất bại, TTL, eviction và nạp đồng thời | PASS theo chính sách cache một JVM đã nghiệm thu A3 |
| AT-06 | Hai lượt đủ bốn scenario, mốc 100 và bước quá tải, SQL/DB/raw summary đối chiếu độc lập | FAIL: còn tiêu chí hiệu năng chưa đạt; xem từng bảng |

Maven verify A4: **148 test, 0 failure, 0 error, 0 skipped**. Các ca business dùng dữ liệu in-memory/mock theo mục đích; các ca cạnh tranh, ràng buộc và rollback dùng PostgreSQL Testcontainers. A4 không thêm test business trùng với các ca A2/A3 đã có.

Cold/hot đã được chạy lại: reader cold có 2 prepared SQL để lấy phòng và ghế; hot trả danh sách bằng nhau với 0 SQL sơ đồ. TTL dùng Ticker điều khiển để kiểm tra đúng ranh giới; không phải đo thời gian chờ thực 10 phút. Giới hạn maximumSize và invalidation theo từng JVM giữ phạm vi đã được duyệt trong [báo cáo A3](2026-12-01-A3-cache-so-do-ghe.md).

## 4. Mốc chung 100 workflow mỗi giây

| Lượt | Scenario | Đạt workflow/s | P95 HTTP ms | Checks | Lỗi ngoài kỳ vọng | Dropped | Step |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 100.02 | 14.55 | 100% | 0% | 0 | Đạt |
| run-1 | contention | 100.02 | 69.00 | 100% | 0% | 0 | Đạt |
| run-1 | race | 100.00 | 98.25 | 100% | 0% | 0 | Đạt |
| run-1 | book | 100.00 | 134.09 | 100% | 0% | 0 | Đạt |
| run-2 | browse | 100.00 | 19.58 | 100% | 0% | 0 | Đạt |
| run-2 | contention | 100.02 | 68.58 | 100% | 0% | 0 | Đạt |
| run-2 | race | 100.02 | 191.19 | 100% | 0% | 0 | Đạt |
| run-2 | book | 100.00 | 206.04 | 100% | 0% | 0 | Vượt tiêu chí |

P95 HTTP phase:load trong bảng gộp request theo cách chấm step của baseline. Bảng dưới tách từng endpoint; chỉ so cùng tải với A1.

| Lượt | Scenario | Endpoint | P95 A1 ms | P95 A4 ms | Giới hạn ms | Kết quả |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | showtimes | 11.74 | 12.46 | 12.92 | PASS |
| run-1 | browse | seatmap | 31.11 | 15.82 | 34.22 | PASS |
| run-1 | contention | hold | 33.39 | 69.00 | 36.73 | FAIL |
| run-1 | race | hold | 60.04 | 98.25 | 66.04 | FAIL |
| run-1 | book | hold | 132.11 | 157.51 | 145.32 | FAIL |
| run-1 | book | payment | 82.03 | 100.86 | 90.24 | FAIL |
| run-2 | browse | showtimes | 5.48 | 17.41 | 12.92 | FAIL |
| run-2 | browse | seatmap | 14.64 | 21.45 | 34.22 | PASS |
| run-2 | contention | hold | 31.09 | 68.58 | 36.73 | FAIL |
| run-2 | race | hold | 53.38 | 191.19 | 66.04 | FAIL |
| run-2 | book | hold | 65.02 | 242.97 | 145.32 | FAIL |
| run-2 | book | payment | 43.40 | 163.59 | 90.24 | FAIL |

Giới hạn tính từ giá trị cao nhất của hai lượt A1 × 1,10. Chỉ mô tả mức giảm p95 quan sát được khi khoảng hai lượt sau thấp hơn khoảng hai lượt trước; đạt guardrail chỉ chứng minh chưa vượt ngưỡng đã chốt.

## 5. SQL mục tiêu ở tải 100

### Sơ đồ ghế tĩnh

| Lượt | Scenario | Calls A1 → A4 | Calls/workflow A4 | Giảm | SQL ms A1 → A4 |
| --- | --- | --- | --- | --- | --- |
| run-1 | browse | 6001 → 0 | 0.00000 | 100.00% | 1104.78 → 0.00 |
| run-1 | contention | 6002 → 1 | 0.00017 | 99.98% | 1144.72 → 0.32 |
| run-1 | race | 6001 → 1 | 0.00017 | 99.98% | 1105.04 → 0.15 |
| run-1 | book | 6013 → 0 | 0.00000 | 100.00% | 1229.29 → 0.00 |
| run-2 | browse | 6001 → 0 | 0.00000 | 100.00% | 1114.94 → 0.00 |
| run-2 | contention | 6002 → 1 | 0.00017 | 99.98% | 1132.07 → 0.18 |
| run-2 | race | 6002 → 1 | 0.00017 | 99.98% | 1220.69 → 0.13 |
| run-2 | book | 6013 → 0 | 0.00000 | 100.00% | 1237.55 → 0.00 |

Calls/workflow = calls SQL / iteration thực tế. Mức giảm = `100 × (1 − (calls_A4 / iterations_A4) / (calls_A1 / iterations_A1))`. CSV bao gồm setup/preflight sau lần reset thống kê; HTTP phase:load đã loại chuẩn bị. Không có dòng SQL tương ứng trong CSV được tính là 0 call, mean SQL để trống khi chưa chạy.

### Truy vấn xung đột ghế

| Lượt | Scenario | Rows/call A1 → A4 | Calls A1 → A4 | Mean SQL ms A1 → A4 | Mục tiêu |
| --- | --- | --- | --- | --- | --- |
| run-1 | contention | 9.187 → 1.000 | 4239 → 4236 | 0.1501 → 0.0688 | Giảm 89.12% |
| run-1 | race | 1.036 → 0.997 | 3146 → 3162 | 0.1282 → 0.0787 | Tham khảo |
| run-2 | contention | 9.187 → 1.000 | 4239 → 4234 | 0.1559 → 0.0705 | Giảm 89.12% |
| run-2 | race | 1.047 → 0.995 | 3125 → 3088 | 0.1411 → 0.0781 | Tham khảo |

SQL cũ là findOccupiedSeats đọc toàn suất; SQL mới là findOccupiedSeatIds lọc tập UUID yêu cầu. Mục tiêu giảm 80% rows/call áp dụng contention, mỗi request một ghế. Race có đặc điểm bên thắng nhanh nhả ghế nên rows/call baseline gần 1; ghi số đo riêng và không áp cùng kỳ vọng giảm của contention.

Đọc trạng thái ghế vẫn lấy từ DB ở browse:

| Lượt | Workflow | Calls occupancy |
| --- | --- | --- |
| run-1 | 6001 | 6001 |
| run-2 | 6000 | 6000 |

[Execution plan hậu tải](2026-12-02-A4-so-lieu.json) được tham chiếu trong bộ dữ liệu thô. Plan là chẩn đoán riêng trên DB sau tải, không dùng thời gian EXPLAIN thay cho số đo pg_stat_statements. Các ràng buộc unique ghế/suất và một Hold của khách được giữ nguyên.

## 6. Mức tải cao nhất đạt và các bước quá tải

| Lượt | Scenario | Mức cao nhất đạt A1 | Mức cao nhất đạt A4 | Thực tế A4 workflow/s | P95 A4 ms |
| --- | --- | --- | --- | --- | --- |
| run-1 | browse | 200 | 300 | 300.02 | 105.45 |
| run-1 | contention | 150 | 150 | 150.03 | 87.32 |
| run-1 | race | 150 | 100 | 100.00 | 98.25 |
| run-1 | book | 100 | 100 | 100.00 | 134.09 |
| run-2 | browse | 400 | 300 | 300.00 | 136.24 |
| run-2 | contention | 200 | 100 | 100.02 | 68.58 |
| run-2 | race | 200 | 150 | 150.00 | 187.94 |
| run-2 | book | 150 | 75 | 75.00 | 72.36 |

Mức cao nhất đạt là target của step đã PASS, kèm tốc độ thực tế. Nếu đạt trần 800, kết luận là ít nhất 800 trong cấu hình thử. Nếu step giữa không đạt, khoảng chưa được thử vẫn chưa có kết luận. Không dùng tốc độ thực tế của step FAIL làm throughput đạt.

| Lượt | Scenario | Target | Thực tế workflow/s | P95 ms | Checks | Lỗi | Dropped | Kết quả / lý do |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 50 | 50.02 | 51.74 | 100% | 0% | 0 | Đạt |
| run-1 | browse | 100 | 100.02 | 14.55 | 100% | 0% | 0 | Đạt |
| run-1 | browse | 200 | 200.02 | 51.40 | 100% | 0% | 0 | Đạt |
| run-1 | browse | 400 | 394.25 | 1061.09 | 100% | 0% | 363 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-1 | browse | 300 | 300.02 | 105.45 | 100% | 0% | 0 | Đạt |
| run-1 | contention | 50 | 50.02 | 41.84 | 100% | 0% | 0 | Đạt |
| run-1 | contention | 100 | 100.02 | 69.00 | 100% | 0% | 0 | Đạt |
| run-1 | contention | 200 | 200.02 | 437.99 | 100% | 0% | 0 | Vượt tiêu chí: p95 > 200ms |
| run-1 | contention | 150 | 150.03 | 87.32 | 100% | 0% | 0 | Đạt |
| run-1 | race | 50 | 50.02 | 82.07 | 100% | 0% | 0 | Đạt |
| run-1 | race | 100 | 100.00 | 98.25 | 100% | 0% | 0 | Đạt |
| run-1 | race | 200 | 197.80 | 1854.90 | 100% | 0% | 133 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-1 | race | 150 | 150.00 | 341.13 | 100% | 0% | 0 | Vượt tiêu chí: p95 > 200ms |
| run-1 | book | 50 | 50.02 | 45.30 | 100% | 0% | 0 | Đạt |
| run-1 | book | 100 | 100.00 | 134.09 | 100% | 0% | 0 | Đạt |
| run-1 | book | 200 | 101.57 | 12565.82 | 100% | 0% | 5910 | Vượt tiêu chí: p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | book | 150 | 146.73 | 2413.86 | 100% | 0% | 197 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-2 | browse | 50 | 50.02 | 14.22 | 100% | 0% | 0 | Đạt |
| run-2 | browse | 100 | 100.00 | 19.58 | 100% | 0% | 0 | Đạt |
| run-2 | browse | 200 | 200.02 | 81.95 | 100% | 0% | 0 | Đạt |
| run-2 | browse | 400 | 392.43 | 710.67 | 100% | 0% | 454 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-2 | browse | 300 | 300.00 | 136.24 | 100% | 0% | 0 | Đạt |
| run-2 | contention | 50 | 50.02 | 50.17 | 100% | 0% | 0 | Đạt |
| run-2 | contention | 100 | 100.02 | 68.58 | 100% | 0% | 0 | Đạt |
| run-2 | contention | 200 | 198.88 | 1041.28 | 100% | 0% | 68 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-2 | contention | 150 | 148.75 | 365.29 | 100% | 0% | 75 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-2 | race | 50 | 50.02 | 54.74 | 100% | 0% | 0 | Đạt |
| run-2 | race | 100 | 100.02 | 191.19 | 100% | 0% | 0 | Đạt |
| run-2 | race | 200 | 191.43 | 3303.08 | 100% | 0% | 514 | Vượt tiêu chí: p95 > 200ms; dropped iterations |
| run-2 | race | 150 | 150.00 | 187.94 | 100% | 0% | 0 | Đạt |
| run-2 | book | 50 | 50.02 | 51.72 | 100% | 0% | 0 | Đạt |
| run-2 | book | 100 | 100.00 | 206.04 | 100% | 0% | 0 | Vượt tiêu chí: p95 > 200ms |
| run-2 | book | 75 | 75.00 | 72.36 | 100% | 0% | 0 | Đạt |

Có 33 step đo, 444.436 HTTP request phase:load; 16 kiểm tra SQL contention/race và 2 đối chiếu DB book PASS. Toàn bộ step có checks 100%: có; lỗi HTTP ngoài kỳ vọng đều bằng 0: có. Tổng dropped ở các step đo gồm cả quá tải: 7.714; deadlock được DB ghi nhận: 0. Mốc tải 100 còn ca chưa đạt tiêu chí step, xem bảng mốc chung.

Warm-up chạy cùng rate/thời lượng A1 và được ghi riêng dưới đây, không gộp vào các step đo hoặc dùng để chọn throughput đạt. Mọi dao động/dropped ở pha làm nóng vẫn được giữ trong raw summary.

| Lượt | Scenario | Rate | Thực tế workflow/s | P95 ms | Checks | Lỗi | Dropped |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 50 | 50.00 | 15.39 | 100% | 0% | 0 |
| run-1 | contention | 50 | 49.90 | 118.41 | 100% | 0% | 6 |
| run-1 | race | 50 | 50.00 | 58.49 | 100% | 0% | 0 |
| run-1 | book | 50 | 50.00 | 62.69 | 100% | 0% | 0 |
| run-2 | browse | 50 | 50.00 | 52.18 | 100% | 0% | 0 |
| run-2 | contention | 50 | 50.02 | 88.36 | 100% | 0% | 0 |
| run-2 | race | 50 | 50.00 | 42.13 | 100% | 0% | 0 |
| run-2 | book | 50 | 50.02 | 45.25 | 100% | 0% | 0 |

Các step quá tải là bằng chứng tìm giới hạn. Chúng vẫn nằm trong results.json, được chấm theo report.py và liệt kê lý do; không bị xóa để làm đẹp số liệu. Tiêu chí không dropped/lỗi tại mốc nghiệm thu 100 được kiểm tra riêng.

## 7. Đối chiếu DB và số tiền

| Lượt | Hold / thanh toán | Booking / CONFIRMED / ghế | PENDING book | Ghế trùng | Booking dở | Sai giá | Kết quả |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | 26899 / 26899 | 26899 / 26899 / 26899 | 0 | 0 | 0 | 0 | PASS |
| run-2 | 16502 / 16502 | 16502 / 16502 / 16502 | 0 | 0 | 0 | 0 | PASS |

Đối chiếu book lấy tổng check giữ ghế/thanh toán thành công từ summary của warm-up và mọi step. Nhóm khách book 1–2000 phải có đúng số booking và ghế tương ứng, CONFIRMED khớp thanh toán, không PENDING còn sót. Kiểm tra ghế trùng và booking thiếu/thừa ghế trên toàn DB; kiểm tra giá ghế theo basePrice/loại trên các booking book. Kịch bản tải tạo một ghế/đơn; rollback đơn nhiều ghế được kiểm tra trong test PostgreSQL riêng.

## 8. Tài nguyên và giới hạn diễn giải

| Lượt | Scenario | Target | Kết quả | Java CPU mean % | k6 CPU mean % | Java peak MB | k6 peak MB |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 300 | Đạt | 16.79 | 23.80 | 749.74 | 215.37 |
| run-1 | browse | 400 | Vượt tiêu chí | 19.28 | 28.33 | 743.90 | 366.54 |
| run-1 | contention | 150 | Đạt | 11.57 | 5.20 | 783.91 | 126.39 |
| run-1 | contention | 200 | Vượt tiêu chí | 15.14 | 6.58 | 783.24 | 154.23 |
| run-1 | race | 100 | Đạt | 10.10 | 4.55 | 785.81 | 134.55 |
| run-1 | race | 200 | Vượt tiêu chí | 15.92 | 7.63 | 786.07 | 227.21 |
| run-1 | book | 100 | Đạt | 10.74 | 6.31 | 783.41 | 566.62 |
| run-1 | book | 200 | Vượt tiêu chí | 9.35 | 23.56 | 783.41 | 4512.91 |
| run-2 | browse | 300 | Đạt | 16.18 | 23.92 | 742.66 | 202.68 |
| run-2 | browse | 400 | Vượt tiêu chí | 20.04 | 28.12 | 731.22 | 378.75 |
| run-2 | contention | 100 | Đạt | 10.23 | 3.35 | 749.82 | 97.89 |
| run-2 | contention | 200 | Vượt tiêu chí | 13.74 | 6.40 | 752.23 | 178.05 |
| run-2 | race | 150 | Đạt | 12.89 | 6.25 | 755.63 | 164.65 |
| run-2 | race | 200 | Vượt tiêu chí | 14.06 | 7.35 | 755.49 | 269.89 |
| run-2 | book | 75 | Đạt | 9.33 | 4.28 | 759.32 | 422.00 |
| run-2 | book | 100 | Vượt tiêu chí | 11.17 | 5.43 | 758.12 | 541.98 |

CPU affinity % chuẩn hóa theo 4 logical CPU của Java hoặc 2 của k6, từ chênh lệch CPU time khoảng mỗi 3 giây. Đỉnh CPU là quan sát theo khoảng lấy mẫu. Đây là Java native, PostgreSQL trong Docker và k6 trên cùng máy dùng chung; các container nền được giữ trong environment.json.

Mốc SQL là bằng chứng chính cho tối ưu A2/A3. P95 và throughput bị ảnh hưởng bởi CPU/GC, Docker và k6; hai lượt local chưa đủ để cam kết công suất production hoặc tách riêng mức tăng tốc của từng thay đổi. Khi triển khai nhiều JVM, cần cơ chế invalidation chung; khi B/C thêm transaction, quota hoặc API thanh toán, cần chạy lại phép đo với fixture tích hợp.

### Đối chứng bổ sung và dấu vết thời gian chờ

A1 được dựng lại từ git archive commit 17e6b66 và chạy lại 128 test PASS; bản dựng có checksum JAR riêng được lưu trong a4-baseline-build.json. Đối chứng dùng browse/contention, hai lượt mỗi phiên bản, warm-up 50/60 giây rồi chỉ đo 100/60 giây. Hai phiên bản cùng seed/profile và cùng cấu hình JFR. Bộ này không có lịch sử tăng tải quá ngưỡng và không có native resource sampler như bộ đầy đủ.

| Lượt | Scenario | Endpoint | A1 dựng lại p95 ms | Bản A p95 ms |
| --- | --- | --- | --- | --- |
| run-1 | browse | showtimes | 62.64 | 54.56 |
| run-1 | browse | seatmap | 84.66 | 50.34 |
| run-1 | contention | hold | 45.21 | 37.26 |
| run-2 | browse | showtimes | 40.91 | 13.06 |
| run-2 | browse | seatmap | 52.62 | 15.80 |
| run-2 | contention | hold | 163.46 | 49.87 |

P95 sau thấp hơn trước ở các cặp quan sát trên, nhưng độ dao động vẫn lớn và protocol khác bộ chính. Không dùng ngưỡng của đối chứng mới để thay guardrail lịch sử hoặc đổi kết quả FAIL của A4. Chưa thể tách riêng ảnh hưởng của môi trường, lịch sử tải và instrumentation từ các bộ dữ liệu này.

JFR được lọc theo request thread và cửa sổ START/RESULT của step, có cả setup. Bảng sau chỉ gồm contention; cột chờ hiển thị số sự kiện / p95 ms của các sự kiện chậm ≥10 ms. Đây không phải p95 HTTP. Tổng thời gian chờ cộng trên nhiều request đồng thời không phải thời gian đồng hồ.

| Phiên bản | Lượt | Đọc socket JDBC: count / p95 | Hikari borrow: count / p95 | Logging lock count | File write count |
| --- | --- | --- | --- | --- | --- |
| after | run-1 | 258 / 57.77 | 33 / 58.79 | 0 | 0 |
| after | run-2 | 490 / 39.26 | 49 / 47.15 | 0 | 0 |
| before | run-1 | 367 / 23.91 | 16 / 21.66 | 0 | 0 |
| before | run-2 | 1531 / 39.57 | 1206 / 63.23 | 0 | 0 |

Các dấu vết chỉ ra chờ đọc socket JDBC và lấy connection là hai đường cần phân rã tiếp. Chờ socket có thể gồm xử lý phía DB và truyền/nhận; chưa đủ cơ sở quy hết cho mạng. Không ghi nhận sự kiện khóa logging/ghi file trên 10 ms trong các cửa sổ chọn không có nghĩa mọi chi phí logging bằng 0. Tệp thô JFR giữ local; bộ chia sẻ chỉ có tổng hợp duration và method, cùng mã phân tích.

### Những việc chưa hoàn thành

| Mã đề xuất | Việc cần làm | Điều kiện đóng |
| --- | --- | --- |
| A4-F1 | Đã thực hiện hai lượt theo protocol; [F1 chưa đạt điều kiện đóng](2026-12-02-A4-F1-do-lai-khong-sampler.md): contention/hold lượt một vượt guardrail, book lượt hai thiếu tải 100 do 7 dropped ở 50. Giữ JAR/seed/profile/ngưỡng; tắt native sampler và JFR | Hai lượt đủ bốn scenario; tải 100 đạt step và guardrail; mọi kết quả cũ vẫn được giữ |
| A4-F2 | Đã phân rã Hikari/JDBC/PG tại 100, có ca tái hiện và tỷ lệ đuôi p95; [báo cáo F2](2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md). Chủ việc A/C đã nghiệm thu F2 ngày 02/12/2026; nguyên nhân vật lý WAL vẫn còn mở sau đối chứng F3 | Xác định được phần chờ bằng số đo, có ca tái hiện và ảnh hưởng tới p95 |
| A4-F3 | [Đã giảm vòng JDBC và chạy verify/full](2026-12-02-A4-F3-giam-vong-jdbc.md): 154 test mới PASS, có A1 dựng mới cùng fixture và guard lịch sử; vẫn còn FAIL độ trễ. Nguyên nhân vật lý WAL chưa được cô lập | AT-01–AT-06 PASS theo tiêu chí được chốt; chủ việc xác nhận A1/A4 trước khi đóng phần A |

F1 đã hoàn tất phép đo nhưng chưa đạt điều kiện đóng. Chủ việc A/C đã nghiệm thu F2 ngày 02/12/2026. F3 đã sửa mã ứng dụng và đo lại; [kết quả F3](2026-12-02-A4-F3-giam-vong-jdbc.md) vẫn còn FAIL nên A4/AT-06 giữ Cần sửa. Các bảng A4 gốc phía trên và các ngưỡng được giữ nguyên. B/C và INT tiếp tục có phạm vi nghiệm thu riêng.


## 9. Tệp bàn giao và cách chạy lại

- [Số liệu A4](2026-12-02-A4-so-lieu.json): metadata, SQL, endpoint, capacity, phân loại step và kiểm tra độc lập.
- [Biên bản kỹ thuật phần A](2026-12-02-A4-bien-ban.md): kết quả AT-01 đến AT-06, trạng thái duyệt và phần còn mở.
- Dữ liệu thô local: `loadtest/results/a1/2026-12-01T17-15-15-725Z/`, tên thư mục theo UTC.
- `cinema-A4-2026-12-02.zip`: raw A4, tham chiếu A1, snapshot, XML test, log, CPU/RAM, plan, script đối chiếu và manifest SHA-256. Tệp lớn giữ ngoài Git theo quy ước repo.

```powershell
.\mvnw.cmd verify
Remove-Item Env:A1_JAR,Env:A1_APPLICATION_COMMIT,Env:A1_JFR_DIR,Env:A1_JFR_SETTINGS,Env:A1_RESUME_OUTPUT -ErrorAction SilentlyContinue
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
$env:A1_CONTAINER = 'cinema-a4-repeat-01'
$env:A1_MEASUREMENT = 'A4'
$env:A1_SCENARIOS = 'browse,contention,race,book'
$env:A1_MIN_RATE = '50'
$env:A1_MAX_RATE = '800'
$env:A1_DURATION = '60'
$env:A1_SEED_SNAPSHOT = (Resolve-Path '<thu-muc-giai-nen-A4>/results/input-seed-snapshot.sql').Path
node loadtest/a1-baseline.mjs
```

Tên container cần chưa tồn tại; kiểm tra snapshot còn suất tương lai. Runner tự dừng app/container sau khi xong và giữ DB test để đối soát. Hướng dẫn chi tiết ở [bộ chạy baseline](../../../../loadtest/a1-baseline.vi.md).

Trong bộ ZIP, `results/input-seed-snapshot.sql` là đầu vào gốc có checksum A1; `results/seed-snapshot.sql` là bản xuất lại sau bootstrap. Dùng đúng tệp đầu vào khi đối chiếu checksum và UUID.

## 10. Trạng thái bàn giao

| Hạng mục | Trạng thái | Việc tiếp theo |
| --- | --- | --- |
| A1 / AT-01 | Bằng chứng kỹ thuật PASS, chờ chủ việc xác nhận | Duyệt baseline và mốc so sánh trong bộ bàn giao A4 |
| A2 / AT-02, AT-03 | Chủ việc đã nghiệm thu 01/12/2026 | Kết quả hồi quy A4 và SQL được ghi trong báo cáo này |
| A3 / AT-04, AT-05 | Chủ việc đã nghiệm thu 02/12/2026 | Giữ phạm vi cache/transaction đã chốt |
| A4 / AT-06 | Cần sửa / xác minh độ trễ | Giữ kết quả FAIL, xác minh nguyên nhân và đo lại guardrail; chưa chốt phần A |
| B/C và INT | Theo dõi riêng | Chạy lại trên commit tích hợp với fixture và API tương ứng |

Phần A chỉ được đóng khi chủ việc xác nhận các hạng mục còn chờ duyệt trong [bảng theo dõi](../../04-theo-doi-nghiem-thu.md). Tài liệu này ghi kết quả kỹ thuật của bản A; nghiệm thu B/C và INT có bộ tiêu chí riêng.
