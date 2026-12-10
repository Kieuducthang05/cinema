# A4-F1 · Kết quả đo lại khi tắt native sampler và JFR

**Đã thực hiện đủ phép đo theo protocol; chưa đạt điều kiện đóng F1. A4 tiếp tục Cần sửa.** Ngày 02/12/2026 trên `phase2-a`, giữ nguyên JAR A4/A3, không sửa production. Hai lượt đã chạy đủ browse/contention/race/book; runner kết thúc bình thường theo quy tắc dừng tăng tải. Có **35 step đo, 627.174 HTTP request phase:load**, thêm 8 warm-up với 36.007 request.

Hai điểm còn mở: **run-1/contention/hold tại tải 100: 39,0092 ms > 36,72889 ms**; **run-2/book dừng tại tải 50 do 7 dropped**, nên không có dữ liệu book 100 lượt hai. Không lấy warm-up hoặc lượt một thay cho điểm thiếu. F1 không đủ để kết luận native sampler là nguyên nhân duy nhất gây chậm.

> Cập nhật tiếp theo: [F2 đã phân rã kỹ thuật](2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md), chờ chủ việc duyệt; F3 chưa thực hiện. Các số liệu F1 dưới đây giữ nguyên.

## 1. Protocol đã chốt trước khi chạy

Protocol dưới đây được ghi tại commit `1b954f629729c28d45e07e1bce30f71f36f3ce4a` trước phép đo, giữ nguyên khi đánh giá:

- Giữ đúng JAR A4 trước: SHA-256 9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9, mã ứng dụng 9732c4b33912fd831299433b6f3ca03d8dec18fe, production giống A3 819aea9.
- Giữ snapshot đầu vào A1: SHA-256 d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77, cùng UUID và số lượng dữ liệu đầu lượt.
- Hai lượt browse/contention/race/book, mỗi scenario warm-up 50 workflow/giây trong 60 giây. Đo từ 50, tăng gấp đôi đến trần 800 hoặc dừng theo tiêu chí runner; giữ cả mức giữa, warm-up và step quá tải.
- Java 21, affinity CPU 0–3, ActiveProcessorCount=4, heap 512–1536 MB, Hikari 10; PostgreSQL 17.11 quota 2 CPU/1536 MB; k6 v2.3.0 affinity CPU 4–5.
- Không khởi động native resource sampler, không bật JFR hoặc tùy chọn JVM ghi profiler. Telemetry chuẩn, endpoint tags, pg_stat_statements và kiểm tra DB sau tải giữ nguyên.
- Giữ nguyên mục tiêu SQL và p95 của A1. Tải 100 phải đạt step (p95 HTTP ≤200 ms), checks 100%, lỗi ngoài kỳ vọng/dropped bằng 0; từng endpoint ≤110% mốc cao nhất hai lượt A1. SQL conflict giảm ≥80% rows/call; SQL layout giảm ≥90% calls/workflow.
- So với A4 trước ở cùng tải và cùng endpoint, báo cáo từng lượt. Do bộ chạy tăng tải thích ứng, nếu mức dừng thay đổi thì lịch sử tải trước scenario sau có thể khác; hai bộ không đủ để quy riêng mọi chênh lệch cho native sampler.

Phân biệt step và guardrail: step đạt khi p95 ≤200 ms, lỗi ≤1%, checks ≥99%, dropped=0 và tốc độ đạt ≥95% mục tiêu. Riêng nghiệm thu tải 100 yêu cầu checks=100%, lỗi ngoài kỳ vọng=0, dropped=0 và từng endpoint không vượt 110% mốc cao nhất hai lượt A1. Dùng số gốc chưa làm tròn để chấm.

## 2. Môi trường, dữ liệu và tính toàn vẹn

| Thuộc tính | Bằng chứng |
| --- | --- |
| Thời gian Asia/Bangkok | 02/12/2026 02:00:44 đến 02/12/2026 02:52:40 |
| Commit ứng dụng được đo | `9732c4b33912fd831299433b6f3ca03d8dec18fe`; mã production giống A3 `819aea9` |
| Commit tooling / protocol | `1b954f629729c28d45e07e1bce30f71f36f3ce4a` |
| JAR SHA-256 trước và sau | `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9` |
| Input snapshot SHA-256 | `d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77` |
| Java / pool / cache | Java 21, CPU 0–3, ActiveProcessorCount=4, heap 512–1536 MB; Hikari 10; PT10M/256 |
| PostgreSQL | 17.11, cùng image digest A1/A4; 2 CPU / 1536 MB |
| k6 / máy | v2.3.0, CPU 4–5; i5-13420H, 12 logical CPU, RAM 15,53 GiB |
| Dữ liệu đầu mỗi lượt | 6.001 account, 4.500 showtime, 1.440 seat, 0 booking; seed-counts khớp |
| Thời điểm suất chiếu | seed-timing.json: pastShowtimes=0 ở cả hai lượt; suất đầu 09:00 ngày 02/12/2026 |
| Native sampler / JFR F1 | Không khởi động / không bật; không có resource-samples.csv hoặc recording JFR trong bộ F1 |
| Telemetry chuẩn | Giữ Actuator, pg_stat_activity, pg_stat_statements và k6 endpoint metrics như A4 |
| Sau tải | Runner dừng app; container cinema-a4-f1 ở trạng thái exited, giữ DB để đối soát |

`execution-profile.json` được ghi trước START; `post-run-integrity.json` xác nhận JAR và source/workload sau tải. Input snapshot giữ UUID và thứ tự; file seed-snapshot.sql xuất lại có checksum khác vì bootstrap Admin và pg_dump, không thay đầu vào. Không dừng hoặc thay cấu hình các container nền trong environment.json.

Gate **148 test PASS, 0 skipped được kế thừa từ A4 của đúng JAR này** (`verify/`, `maven-verify.log`). F1 không dựng lại JAR và không chạy lại Maven. Không trình bày kết quả kế thừa như lần chạy test mới.

## 3. Tiêu chí đóng F1

| Điều kiện | Kết quả | Diễn giải |
| --- | --- | --- |
| Hai lượt đủ bốn scenario và lưu mọi step | Đã thực hiện | Cả hai có warm-up và đo chính thức; áp dụng đúng quy tắc dừng |
| Tải 100 đầy đủ 8 cặp lượt/scenario | CHƯA ĐỦ | Có 7/8, thiếu run-2/book vì step 50 bỏ 7 lượt |
| Từng endpoint tải 100 đạt guardrail ở cả hai lượt | CHƯA ĐẠT | 9/10 điểm đã đo PASS, 1 FAIL; thêm 2 endpoint book lượt hai chưa đo |
| Tải 100 đạt step, checks=100%, lỗi/dropped=0 | CHƯA ĐỦ | 7 điểm đã đo đều đạt; không đánh PASS tổng khi thiếu điểm thứ tám |
| SQL conflict contention giảm ≥80% rows/call | PASS | Cả hai lượt giảm ít nhất 89.12% |
| SQL layout giảm ≥90% calls/workflow ở đủ tải 100 | CHƯA ĐỦ | 7 điểm đã đo giảm ít nhất 99.98334%; thiếu book lượt hai |
| Kiểm tra DB contention/race và book | PASS | 19 kiểm tra step và 2 kiểm tra cuối lượt; không trùng ghế/booking dở/sai giá |
| Kết luận F1 / A4 | Chưa đạt điều kiện đóng / Cần sửa | Chưa chốt nghiệm thu phần A |

`executionComplete=true` trong số liệu chỉ xác nhận runner hoàn tất protocol. `closureCriteriaPassed=false`, `commonLoadComplete=false`, `p95GuardrailPassed=false`. `layoutGoalPassed=false` do thiếu dữ liệu bắt buộc, không phải đã đo thấy cache vượt mục tiêu; `observedLayoutGoalPassed=true` chỉ áp dụng 7 điểm hiện có.

## 4. Tải chung 100 và so sánh với A4 trước

| Lượt | Scenario | P95 A4 ms | P95 F1 ms | F1 workflow/s | Dropped F1 | Step F1 |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 14.55 | 12.80 | 100.02 | 0 | Đạt step |
| run-1 | contention | 69.00 | 39.01 | 100.02 | 0 | Đạt step |
| run-1 | race | 98.25 | 46.14 | 100.02 | 0 | Đạt step |
| run-1 | book | 134.09 | 53.15 | 100.02 | 0 | Đạt step |
| run-2 | browse | 19.58 | 11.36 | 100.02 | 0 | Đạt step |
| run-2 | contention | 68.58 | 30.34 | 100.02 | 0 | Đạt step |
| run-2 | race | 191.19 | 45.66 | 100.02 | 0 | Đạt step |
| run-2 | book | 206.04 | Chưa đo | — | — | Thiếu dữ liệu |

P95 trên là HTTP phase:load gộp theo bộ chấm step. Bảng endpoint dưới dùng cùng guardrail lịch sử A1; A4 trước là bộ đầy đủ `2026-12-01T17-15-15-725Z`, không dùng đối chứng JFR tập trung để thay thế.

| Lượt | Scenario | Endpoint | A4 ms | F1 ms | Giới hạn A1 ×1,10 ms | Kết quả F1 |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | showtimes | 12.46 | 10.07 | 12.91785 | PASS |
| run-1 | browse | seatmap | 15.82 | 13.89 | 34.22254 | PASS |
| run-1 | contention | hold | 69.00 | 39.01 | 36.72889 | FAIL |
| run-1 | race | hold | 98.25 | 46.14 | 66.04123 | PASS |
| run-1 | book | hold | 157.51 | 62.64 | 145.32265 | PASS |
| run-1 | book | payment | 100.86 | 45.21 | 90.23729 | PASS |
| run-2 | browse | showtimes | 17.41 | 7.88 | 12.91785 | PASS |
| run-2 | browse | seatmap | 21.45 | 12.75 | 34.22254 | PASS |
| run-2 | contention | hold | 68.58 | 30.34 | 36.72889 | PASS |
| run-2 | race | hold | 191.19 | 45.66 | 66.04123 | PASS |
| run-2 | book | hold | 242.97 | Chưa đo | 145.32265 | CHƯA ĐỦ |
| run-2 | book | payment | 163.59 | Chưa đo | 90.23729 | CHƯA ĐỦ |

P95 các endpoint đã đo thấp hơn A4 trước ở các cặp quan sát. Đây là kết quả của hai lần chạy local với thời điểm và lịch sử tải thích ứng khác nhau; chưa chứng minh phần chênh lệch do riêng sampler. Không thay ngưỡng hoặc bỏ step FAIL để làm kết quả đạt.

## 5. SQL và dữ liệu nghiệp vụ

| Lượt | Scenario | Calls layout A1 → F1 | Calls/workflow F1 | Giảm |
| --- | --- | --- | --- | --- |
| run-1 | browse | 6001 → 0 | 0.00000 | 100.00% |
| run-1 | contention | 6002 → 1 | 0.00017 | 99.98% |
| run-1 | race | 6001 → 0 | 0.00000 | 100.00% |
| run-1 | book | 6013 → 0 | 0.00000 | 100.00% |
| run-2 | browse | 6001 → 0 | 0.00000 | 100.00% |
| run-2 | contention | 6002 → 1 | 0.00017 | 99.98% |
| run-2 | race | 6002 → 0 | 0.00000 | 100.00% |

Giảm = `100 × (1 − (calls_F1 / iterations_F1) / (calls_A1 / iterations_A1))`. Các CSV gồm setup/preflight sau reset; HTTP phase:load loại chuẩn bị. Không có query tương ứng được tính 0 call. Browse tại tải 100 vẫn đọc occupancy từ DB theo workflow; cache chỉ chứa sơ đồ tĩnh, không chứa giá/trạng thái ghế.

| Lượt contention 100 | Rows/call A1 | Rows/call F1 | Calls A1 → F1 | Mean A1 ms | Mean F1 ms | Giảm |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | 9.187 | 1.000 | 4239 → 4236 | 0.1501 | 0.0791 | 89.12% |
| run-2 | 9.187 | 1.000 | 4239 → 4238 | 0.1559 | 0.0748 | 89.12% |

Mục tiêu rows/call áp dụng contention. Race có baseline gần một row/call nên không áp kỳ vọng giảm 80% của contention. Toàn bộ số liệu từng step có trong JSON và CSV.

| Lượt | Hold | Paid | Booking | CONFIRMED | Ghế | PENDING | Trùng ghế | Booking dở | Sai giá | Kết quả |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | 31896 | 31896 | 31896 | 31896 | 31896 | 0 | 0 | 0 | 0 | PASS |
| run-2 | 5994 | 5994 | 5994 | 5994 | 5994 | 0 | 0 | 0 | 0 | PASS |

Đối chiếu book bao gồm warm-up và mọi step của nhóm khách book 1–2000; ghế trùng và booking dở kiểm tra toàn DB. Luồng tải dùng một ghế/đơn, thanh toán giả pha 1. Test rollback nhiều ghế và cache/transaction thuộc gate 148 test kế thừa. F1 có 100% checks, lỗi HTTP ngoài kỳ vọng 0 ở toàn bộ step và deadlock DB 0. Điều đó không bù cho dropped hoặc dữ liệu tải 100 còn thiếu.

## 6. Giới hạn tải và mọi step đo

| Lượt | Scenario | A1 target đạt | A4 target đạt | F1 target đạt | F1 thực tế/s | F1 p95 ms |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 200 | 300 | 400 | 400.02 | 95.72 |
| run-1 | contention | 150 | 150 | 200 | 200.02 | 126.40 |
| run-1 | race | 150 | 100 | 150 | 150.02 | 135.04 |
| run-1 | book | 100 | 100 | 100 | 100.02 | 53.15 |
| run-2 | browse | 400 | 300 | 200 | 200.02 | 12.70 |
| run-2 | contention | 200 | 100 | 200 | 200.02 | 110.90 |
| run-2 | race | 200 | 150 | 200 | 200.00 | 109.74 |
| run-2 | book | 150 | 75 | Chưa có step đạt | — | — |

“Chưa có step đạt” ở run-2/book nghĩa là step thấp nhất 50 đã FAIL. Không suy ra năng lực bằng 0 hoặc dưới 50: F1 chưa đo tải thấp hơn và warm-up không dùng để chọn capacity. Mức cao nhất đạt chỉ trong những target đã thử, chưa phải công suất production.

| Lượt | Scenario | Target/s | Thực tế/s | P95 ms | Dropped | Kết quả / lý do |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | browse | 50 | 50.02 | 16.43 | 0 | Đạt |
| run-1 | browse | 100 | 100.02 | 12.80 | 0 | Đạt |
| run-1 | browse | 200 | 200.02 | 11.99 | 0 | Đạt |
| run-1 | browse | 400 | 400.02 | 95.72 | 0 | Đạt |
| run-1 | browse | 800 | 597.10 | 2821.49 | 12175 | p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | browse | 600 | 537.75 | 1497.89 | 3736 | p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | contention | 50 | 50.02 | 33.60 | 0 | Đạt |
| run-1 | contention | 100 | 100.02 | 39.01 | 0 | Đạt |
| run-1 | contention | 200 | 200.02 | 126.40 | 0 | Đạt |
| run-1 | contention | 400 | 360.37 | 5160.52 | 2378 | p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | contention | 300 | 287.03 | 3041.26 | 779 | p95 > 200ms; dropped iterations |
| run-1 | race | 50 | 50.02 | 103.90 | 0 | Đạt |
| run-1 | race | 100 | 100.02 | 46.14 | 0 | Đạt |
| run-1 | race | 200 | 200.02 | 362.67 | 0 | p95 > 200ms |
| run-1 | race | 150 | 150.02 | 135.04 | 0 | Đạt |
| run-1 | book | 50 | 50.02 | 43.83 | 0 | Đạt |
| run-1 | book | 100 | 100.02 | 53.15 | 0 | Đạt |
| run-1 | book | 200 | 181.55 | 2849.06 | 1108 | p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | book | 150 | 150.02 | 208.47 | 0 | p95 > 200ms |
| run-2 | browse | 50 | 50.00 | 13.78 | 0 | Đạt |
| run-2 | browse | 100 | 100.02 | 11.36 | 0 | Đạt |
| run-2 | browse | 200 | 200.02 | 12.70 | 0 | Đạt |
| run-2 | browse | 400 | 393.30 | 419.68 | 403 | p95 > 200ms; dropped iterations |
| run-2 | browse | 300 | 298.60 | 126.52 | 85 | dropped iterations |
| run-2 | contention | 50 | 50.02 | 33.61 | 0 | Đạt |
| run-2 | contention | 100 | 100.02 | 30.34 | 0 | Đạt |
| run-2 | contention | 200 | 200.02 | 110.90 | 0 | Đạt |
| run-2 | contention | 400 | 384.52 | 3073.46 | 930 | p95 > 200ms; dropped iterations |
| run-2 | contention | 300 | 300.02 | 825.15 | 0 | p95 > 200ms |
| run-2 | race | 50 | 50.02 | 63.36 | 0 | Đạt |
| run-2 | race | 100 | 100.02 | 45.66 | 0 | Đạt |
| run-2 | race | 200 | 200.00 | 109.74 | 0 | Đạt |
| run-2 | race | 400 | 357.85 | 5601.05 | 2529 | p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | race | 300 | 296.25 | 1919.24 | 226 | p95 > 200ms; dropped iterations |
| run-2 | book | 50 | 49.88 | 44.00 | 7 | dropped iterations |

Tổng dropped ở các step đo, gồm cả quá tải: **24,356**. Riêng run-2/book/50: đạt 49,8833 workflow/s, p95 43,99925 ms, checks 100%, lỗi 0, dropped 7. Do dropped phải bằng 0, runner dừng và không thử 100. Không đủ bằng chứng hiện tại để quy 7 lượt này cho ứng dụng, k6 hay lịch hệ điều hành.

Warm-up ghi riêng, không gộp để chọn step đạt:

| Lượt | Scenario | Thực tế/s (target 50) | P95 ms | Dropped |
| --- | --- | --- | --- | --- |
| run-1 | browse | 50.00 | 64.20 | 0 |
| run-1 | contention | 50.00 | 50.30 | 0 |
| run-1 | race | 50.02 | 38.77 | 0 |
| run-1 | book | 50.00 | 41.36 | 0 |
| run-2 | browse | 50.02 | 24.22 | 0 |
| run-2 | contention | 50.02 | 42.73 | 0 |
| run-2 | race | 50.02 | 44.10 | 0 |
| run-2 | book | 50.02 | 36.58 | 0 |

## 7. Diễn giải và việc còn lại

Bộ A4 đầy đủ trước có native sampler và không bật JFR; F1 bỏ native sampler, tiếp tục không bật JFR. Metadata A4 cũ chưa có khóa jfrEnabled; cấu hình JFR trong báo cáo A4 thuộc các đối chứng tập trung riêng. Không diễn giải F1 như phép so “có JFR → không JFR” của bộ đầy đủ.

Hai bộ giữ cùng JAR, input, profile, thứ tự và quy tắc tăng tải, nhưng lượng tải thực tế khác: F1 browse lượt một đi đến 800/600, còn A4 trước dừng 400/300; contention/race cũng thay đổi mốc dừng. Lịch sử tải của scenario sau, trạng thái GC/cache, thời điểm và tải nền trên máy dùng chung không được cô lập. Không có số CPU/RAM native mới ở F1 vì sampler đã tắt. Các giới hạn này ngăn kết luận nhân quả hoặc cam kết năng lực production.

Đã kiểm chứng rằng bỏ native sampler **chưa đủ để đóng F1/A4**. Bước còn lại trong đề xuất là **A4-F2**: phân rã Hikari acquire/usage, PostgreSQL wait_event và JDBC (kể cả INSERT thất bại, rollback, commit), đồng bộ thời gian ở tải 100; dùng bằng chứng để tái hiện và xác định nguyên nhân. F2/F3 chưa được thực hiện trong task F1. Không tự đổi ngưỡng, sửa Hikari/SQL hoặc chạy thêm lượt để chọn kết quả đẹp.

A1 vẫn chờ chủ việc xác nhận; A2/A3 giữ trạng thái đã nghiệm thu. B/C và INT theo phạm vi riêng. A4 và phần A chưa được chốt.

## 8. Tệp bàn giao và kiểm tra lại

- [Số liệu F1](2026-12-02-A4-F1-so-lieu.json): metadata, protocol, kiểm tra độc lập, mọi step, SQL và endpoint; dữ liệu thiếu giữ null/danh sách thiếu.
- [Báo cáo A4 trước](2026-12-02-A4-nghiem-thu-phan-a.md) và [bảng theo dõi](../../04-theo-doi-nghiem-thu.md): giữ lịch sử, cập nhật F1 chưa đóng.
- Raw local: `loadtest/results/a1/2026-12-01T19-00-44-378Z/` (tên UTC). Có profile trước chạy, kiểm tra sau tải, snapshot, summary/SQL/telemetry và DB proofs.
- Gói `cinema-A4-F1-2026-12-02.zip`: raw F1, tham chiếu A1/A4, gate XML/log kế thừa, mã audit và manifest SHA-256. Tệp lớn lưu ngoài Git theo quy ước repo.

Trong thư mục giải nén, chạy Python chuẩn:

```text
python verification/a4-f1-check.py replay-repo results
```

Audit kiểm tra 35 summary F1 bằng report.py, chấm lại 37 A1 và 33 A4 trước, checksum/profile, 19 invariant tranh ghế và 2 đối chiếu book. Exit code 0 nghĩa bằng chứng nhất quán; vẫn phải đọc closureCriteriaPassed=false. Gói bàn giao có manifest SHA-256 cho mọi tệp; kiểm tra checksum trước khi chạy audit vì audit ghi lại hai tệp JSON tổng hợp.

Muốn tái chạy tải: xem [hướng dẫn runner](../../../../loadtest/a1-baseline.vi.md) và `verification/a4-f1-run.ps1` trong ZIP. Script lưu lại đúng lệnh đã chạy, có đường dẫn/container cố định của máy gốc; cần chỉnh repo, snapshot và tên container chưa tồn tại. Giữ đúng JAR SHA-256, hai lượt, toàn bộ profile, A1_MIN_RATE=50, A1_MAX_RATE=800, A1_DURATION=60; không bật A1_JFR_DIR hoặc sampler. Kiểm tra snapshot còn suất tương lai; nếu phải đổi fixture, cần baseline tương ứng và ghi quyết định. Không chạy nguyên snapshot đã hết thời điểm như một phép đo tương đương.
