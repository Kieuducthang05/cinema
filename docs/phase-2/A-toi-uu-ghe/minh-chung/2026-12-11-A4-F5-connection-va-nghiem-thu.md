# A4-F5 · Chẩn đoán connection và nghiệm thu lại phần A

Cập nhật 2026-12-11T02:27:12.090068+07:00. **Kết luận kỹ thuật: Đạt, chờ chủ việc xác nhận A1/A4.**

## Tổng quan kết quả

| Bản | Phase / bước đo / request phase:load | Tải chung 100 đạt | Giảm layout calls/workflow tối thiểu | Giảm contention rows/call tối thiểu |
| --- | --- | --- | ---: | ---: |
| A riêng | `full-f4` / 43 / 1,000,707 | 8/8 | 99.983% | 89.153% |
| A+C/benchmark | `full-after-retry-01` / 44 / 1,114,872 | 8/8 | 99.983% | 89.153% |

Tổng request chỉ cộng `phase:load` của các bước đo, không cộng warm-up; warm-up được ghi riêng. Đối soát book bao phủ cả warm-up và mọi bước tải. Bảng tổng quan không thay kết luận từng guardrail endpoint, chất lượng collector và đối soát book bên dưới. Bước quá tải vẫn giữ FAIL; đạt tải 100 không xác nhận mọi mức tới 800.

## Phạm vi và bản được đo

| Bản | JAR / source | Kiểm thử |
| --- | --- | --- |
| A1 trước tối ưu, schema V9 | `791388b2f86a6e2d54ec9eb761df2f49bf8456801567eebf7687aa7e56789de1` | 128 PASS; kế thừa gate của đúng JAR đã verify tại F4 |
| A đã có precheck F4, schema V9 | `f60316a2b3016a0cacf23d06ad5449f8299f1943d7b00d3a979804148e3067da` | 158 PASS; kế thừa gate của đúng JAR đã verify tại F4 |
| Mã hiện tại A+C, schema V10/benchmark | `aaa571cf55c48f20d9d665ea1ee7024b80a4cf2b3ab24c3b89c2325d465e71de` | 187 PASS; verify mới F5 |

Working tree gốc `80546f4c9b5944530620f56d0764577bf56677ac`, chưa commit/push. F5 bổ sung công cụ đo và kiểm tra chất lượng nghiệm thu; mọi thay đổi production mới nếu có phải gắn build/gate riêng. Xác nhận chủ việc được ghi riêng, không suy từ test PASS.

## Sửa readiness của profile benchmark

`full-before` dừng trước tải vì MailHealthIndicator kiểm tra SMTP localhost trong khi chế độ mail là memory và worker benchmark tắt. Health trả 503; log và metadata FAIL được giữ nguyên, không gán số đo hiệu năng cho phase này.
Thêm `management.health.mail.enabled=false` riêng trong `application-benchmark.yml`. Test HTTP thật `BenchmarkReadinessTest` với PostgreSQL và SMTP port 1 không chạy tái hiện RED 503 trước sửa; gate verify mới xác nhận GREEN 200 sau sửa. Profile production giữ cấu hình health của nó.
Đóng gói JAR `after` và đo mới `full-after` theo đúng workload/pool/durability/ngưỡng F5. Các helper runner/collector/auditor đã freeze không thay đổi.

## Môi trường

| Thành phần | Giá trị |
| --- | --- |
| Host | win32 10.0.26200; 13th Gen Intel(R) Core(TM) i5-13420H; 12 logical CPU; 15.53 GiB RAM |
| Java | OpenJDK 21.0.12.1; `JAVA_HOME` ghim trong run.ps1; 512m-1536m, ActiveProcessorCount=4 |
| PostgreSQL | PostgreSQL 17.11 on x86_64-pc-linux-musl; postgres:17-alpine, 2 CPU quota, 1536m RAM |
| Công cụ | v22.14.0 / k6.exe v2.3.0 (commit/e088784614, go1.26.8, windows/amd64) |
| Affinity | logical CPUs 0-3 (mask 15); logical CPUs 4-5 (mask 48) |
| Durability | fsync=on, synchronous_commit=on, full_page_writes=on, track_io_timing=on |

## Đợt đo bị gián đoạn và chạy lại

`full-after` bị gián đoạn trong race/200 lượt một; chưa có book hoặc lượt hai. Khi kiểm tra lại không còn tiến trình tải và Docker Desktop đã tắt. Không gán finished hoặc PASS cho dữ liệu này; giữ nguyên raw và metadata gốc.
Chạy lại trọn hai lượt ở phase `full-after-retry-01` với cùng JAR đã qua 187 test, fixture, runner/collector/auditor đã freeze, pool, durability và ngưỡng. Không ghép lượt đo dở vào phase mới. Ghi nhận môi trường được khởi động lại; số đo A1/F4 trước gián đoạn và ngưỡng lịch sử vẫn được giữ để đối chiếu.

## Protocol và thay đổi công cụ

- Giữ workload k6, seed lõi, warm-up 50 rồi đo 50/100, tìm giới hạn đến 800, hai lượt, pool 10 và durability bật. Chỉ dịch starts_at/ends_at của 4.500 suất; hash fixture `aa0c017c8c4aa4fac22f93762691fc6661e9d42d2ed15ce1dc146095a03650b9`.
- Collector PostgreSQL dùng connection độc lập; collector HTTP chạy ở tiến trình riêng, ghi mẫu thiếu/khoảng cách. Không spawn docker exec định kỳ trong cửa sổ tải.
- Sau mỗi bước tải, ngoài cửa sổ đo, đợi hai lần quan sát không còn hàng chờ pool hoặc transaction ứng dụng đang hoạt động. Không reset dữ liệu giữa các scenario, không xóa lịch sử quá tải. Baseline và ứng viên dùng cùng protocol mới.
- Giữ book FAIL nếu có; chốt metadata và chạy tiếp lượt đã định trước. Cờ tổng bắt buộc baseline common100, đủ hai lượt và hai phase hoàn tất.
- A+C: migrate V9→V10 bình thường, xác minh khách seed trước tải, tắt rate/quota và worker mail cho benchmark; kiểm tra xác minh/khóa account vẫn hoạt động. Đây không phải nghiệm thu tải bảo mật C.

## Chẩn đoán book trước full

Đối chiếu **36006/36006 request client/server**, không có request client FAIL trong các bước đo. Hai lượt book đối soát DB PASS (11.966/11.966 và 12.002/12.002); warm-up lượt một vẫn giữ FAIL 37 dropped, không dùng để chốt SLA.

| Lượt | Endpoint tải 100 | p95 server ms | Acquire ở đuôi p95 | SQL | Commit |
| --- | --- | ---: | ---: | ---: | ---: |
| run-1 | hold/201 | 90.517 | 51.2% | 21.4% | 25.4% |
| run-1 | payment/200 | 59.914 | 57.8% | 6.1% | 34.2% |
| run-2 | hold/201 | 136.901 | 76.0% | 15.5% | 7.5% |
| run-2 | payment/200 | 84.322 | 84.9% | 5.3% | 9.0% |

Các phần được tính trên cùng request và loại trùng span lồng nhau. Mẫu PostgreSQL ghép PID/thời gian client với Commit có WALWrite/WalSync. Không đồng nhất số COMMIT API với số fsync; không kết luận duy nhất về storage vật lý. Docker clock có độ lệch, ghép mẫu bằng timestamp client trước/sau thay vì so UTC server trực tiếp. Hai probe lỗi công cụ được giữ riêng và loại khỏi kết luận chẩn đoán/nghiệm thu.


## Baseline F5 tại tải chung 100

| Lượt | Scenario/endpoint | p95 ms | Workflow/s | Lỗi % / checks % / dropped |
| --- | --- | ---: | ---: | --- |
| run-1 | browse/showtimes | 7.793 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-1 | browse/seatmap | 19.479 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-1 | contention/hold | 33.021 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-1 | race/hold | 45.800 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-1 | book/hold | 95.481 | 100.00 | 0.0000 / 100.0000 / 0 |
| run-1 | book/payment | 57.557 | 100.00 | 0.0000 / 100.0000 / 0 |
| run-2 | browse/showtimes | 30.726 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-2 | browse/seatmap | 74.946 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-2 | contention/hold | 34.197 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-2 | race/hold | 48.309 | 100.02 | 0.0000 / 100.0000 / 0 |
| run-2 | book/hold | 76.753 | 100.00 | 0.0000 / 100.0000 / 0 |
| run-2 | book/payment | 41.869 | 100.00 | 0.0000 / 100.0000 / 0 |

## Kết quả nghiệm thu full

| Tiêu chí | A riêng | Mã hiện tại A+C/benchmark |
| --- | --- | --- |
| Full không profiler/JFR | PASS | PASS |
| Hai phase hoàn tất | PASS | PASS |
| Đủ hai lượt/bốn scenario | PASS | PASS |
| Baseline tải 100 đạt | PASS | PASS |
| Ứng viên tải 100 đạt | PASS | PASS |
| Guardrail lịch sử | PASS | PASS |
| Guardrail baseline mới | PASS | PASS |
| Layout giảm ≥90% calls/workflow | PASS | PASS |
| Contention giảm ≥80% rows/call | PASS | PASS |
| Đối soát book | PASS | PASS |
| Atomicity DB | PASS | PASS |
| Chất lượng collector độc lập | PASS | PASS |

### A riêng: endpoint tại tải 100

| Lượt | Scenario/endpoint | p95 ms | Ngưỡng lịch sử ms | Ngưỡng mới ms | Lịch sử / mới |
| --- | --- | ---: | ---: | ---: | --- |
| run-1 | browse/showtimes | 7.561 | 12.918 | 33.799 | PASS / PASS |
| run-1 | browse/seatmap | 9.011 | 34.223 | 82.441 | PASS / PASS |
| run-1 | contention/hold | 15.928 | 36.729 | 37.617 | PASS / PASS |
| run-1 | race/hold | 33.075 | 66.041 | 53.140 | PASS / PASS |
| run-1 | book/hold | 49.836 | 145.323 | 105.029 | PASS / PASS |
| run-1 | book/payment | 29.301 | 90.237 | 63.313 | PASS / PASS |
| run-2 | browse/showtimes | 7.096 | 12.918 | 33.799 | PASS / PASS |
| run-2 | browse/seatmap | 8.808 | 34.223 | 82.441 | PASS / PASS |
| run-2 | contention/hold | 17.549 | 36.729 | 37.617 | PASS / PASS |
| run-2 | race/hold | 29.650 | 66.041 | 53.140 | PASS / PASS |
| run-2 | book/hold | 73.370 | 145.323 | 105.029 | PASS / PASS |
| run-2 | book/payment | 46.836 | 90.237 | 63.313 | PASS / PASS |

### A riêng: SQL sơ đồ tĩnh trước/sau tại tải 100

| Lượt | Scenario | Calls A1 → ứng viên | Calls/workflow A1 → ứng viên | Giảm | SQL tổng ms A1 → ứng viên |
| --- | --- | --- | --- | ---: | --- |
| run-1 | browse | 6001 → 0 | 1.000000 → 0.000000 | 100.000% | 892.514 → 0.000 |
| run-1 | contention | 6002 → 1 | 1.000167 → 0.000167 | 99.983% | 991.348 → 0.109 |
| run-1 | race | 6002 → 0 | 1.000167 → 0.000000 | 100.000% | 1070.860 → 0.000 |
| run-1 | book | 6012 → 0 | 1.002000 → 0.000000 | 100.000% | 1203.206 → 0.000 |
| run-2 | browse | 6001 → 0 | 1.000000 → 0.000000 | 100.000% | 1151.686 → 0.000 |
| run-2 | contention | 6002 → 1 | 1.000167 → 0.000167 | 99.983% | 1024.557 → 0.142 |
| run-2 | race | 6002 → 0 | 1.000167 → 0.000000 | 100.000% | 1231.410 → 0.000 |
| run-2 | book | 6012 → 0 | 1.002000 → 0.000000 | 100.000% | 1211.478 → 0.000 |

### A riêng: SQL xung đột contention trước/sau tại tải 100

| Lượt | Rows/call A1 → ứng viên | SQL mean ms A1 → ứng viên | Giảm rows/call |
| --- | --- | --- | ---: |
| run-1 | 9.187308 → 0.996011 | 0.119732 → 0.058212 | 89.159% |
| run-2 | 9.186925 → 0.996478 | 0.125993 → 0.056315 | 89.153% |

Requested-seat SQL của ứng viên gồm precheck và fresh read sau rollback. SQL CSV gồm setup sau khi reset statistics; HTTP phase:load loại setup. Thời gian pg_stat_statements chỉ là thời gian statement trên DB, không thay thời gian acquire/HTTP/commit hoặc số fsync.

### A riêng: mức tải cao nhất đạt trong các bước đã thử

| Lượt | Scenario | Target/s | Workflow/s | p95 ms |
| --- | --- | ---: | ---: | ---: |
| run-1 | browse | 400 | 400.02 | 14.236 |
| run-1 | contention | 400 | 400.00 | 20.391 |
| run-1 | race | 200 | 200.02 | 34.161 |
| run-1 | book | 150 | 150.02 | 92.700 |
| run-2 | browse | 400 | 400.02 | 22.524 |
| run-2 | contention | 400 | 400.00 | 17.152 |
| run-2 | race | 400 | 400.02 | 113.886 |
| run-2 | book | 150 | 150.00 | 126.798 |

### A riêng: mọi bước tải và giới hạn đã thử

`held` = PASS theo grader baseline của bước tải; `broke` = FAIL, lý do được giữ nguyên. Guardrail endpoint lịch sử/mới được chấm riêng tại tải chung 100 ở bảng trên.

| Lượt | Scenario | Target/s | Đạt/s | p95 ms | Dropped | Lỗi % / checks % | Kết quả |
| --- | --- | ---: | ---: | ---: | ---: | --- | --- |
| run-1 | browse | 50 | 50.02 | 9.090 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 100 | 100.02 | 8.336 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 200 | 200.02 | 10.803 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 400 | 400.02 | 14.236 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 800 | 559.12 | 2459.802 | 14544 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | browse | 600 | 565.52 | 348.745 | 1668 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | contention | 50 | 50.02 | 18.285 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 100 | 100.02 | 15.928 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 200 | 200.02 | 16.201 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 400 | 400.00 | 20.391 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 800 | 747.02 | 2436.887 | 3181 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | contention | 600 | 597.45 | 1250.717 | 154 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-1 | race | 50 | 50.02 | 31.624 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 100 | 100.02 | 33.075 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 200 | 200.02 | 34.161 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 400 | 399.83 | 773.717 | 0 | 0.0000 / 100.0000 | broke p95 > 200ms |
| run-1 | race | 300 | 296.88 | 1141.758 | 188 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-1 | book | 50 | 50.02 | 28.125 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | book | 100 | 100.02 | 40.292 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | book | 200 | 196.67 | 915.932 | 200 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-1 | book | 150 | 150.02 | 92.700 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 50 | 50.02 | 10.233 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 100 | 100.00 | 8.098 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 200 | 200.02 | 7.805 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 400 | 400.02 | 22.524 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 800 | 597.87 | 2569.394 | 12140 | 0.0642 / 99.9572 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | browse | 600 | 548.43 | 969.775 | 3092 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | contention | 50 | 50.00 | 19.027 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 100 | 100.02 | 17.549 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 200 | 200.02 | 17.755 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 400 | 400.00 | 17.152 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 800 | 784.32 | 1659.585 | 942 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-2 | contention | 600 | 592.95 | 2252.908 | 424 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-2 | race | 50 | 50.02 | 30.467 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 100 | 100.02 | 29.650 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 200 | 200.02 | 26.007 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 400 | 400.02 | 113.886 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 800 | 559.85 | 5033.692 | 14411 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | race | 600 | 565.08 | 3341.955 | 2096 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | book | 50 | 50.02 | 30.200 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | book | 100 | 100.02 | 61.491 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | book | 200 | 200.02 | 225.043 | 0 | 0.0000 / 100.0000 | broke p95 > 200ms |
| run-2 | book | 150 | 150.00 | 126.798 | 0 | 0.0000 / 100.0000 | held  |

### A riêng: warm-up giữ nguyên

| Lượt | Scenario | p95 ms | Dropped | Lỗi ngoài dự kiến |
| --- | --- | ---: | ---: | ---: |
| run-1 | browse | 10.865 | 0 | 0.00000 |
| run-1 | contention | 22.465 | 0 | 0.00000 |
| run-1 | race | 31.262 | 0 | 0.00000 |
| run-1 | book | 29.203 | 0 | 0.00000 |
| run-2 | browse | 24.864 | 0 | 0.00000 |
| run-2 | contention | 22.063 | 0 | 0.00000 |
| run-2 | race | 32.568 | 0 | 0.00000 |
| run-2 | book | 24.318 | 0 | 0.00000 |

### A riêng: đối soát DB

| Lượt | Hold / payment | Booking / confirmed / pending | Ghế trùng / đơn dở / sai giá | Kết quả |
| --- | --- | --- | --- | --- |
| run-1 | 32804 / 32804 | 32804 / 32804 / 0 | 0 / 0 / 0 | PASS |
| run-2 | 33004 / 33004 | 33004 / 33004 / 0 | 0 / 0 / 0 | PASS |

### A riêng: đối soát tranh ghế tại tải 100

| Lượt | Scenario | Tạo / nhả booking | 409 đã phân loại | Ghế còn / ghế phân biệt |
| --- | --- | --- | ---: | --- |
| run-1 | contention | 10 / 0 | 5991 | 10 / 10 |
| run-1 | race | 2705 / 2705 | 3296 | 0 / 0 |
| run-2 | contention | 10 / 0 | 5991 | 10 / 10 |
| run-2 | race | 2655 / 2655 | 3346 | 0 / 0 |

### A+C/benchmark: endpoint tại tải 100

| Lượt | Scenario/endpoint | p95 ms | Ngưỡng lịch sử ms | Ngưỡng mới ms | Lịch sử / mới |
| --- | --- | ---: | ---: | ---: | --- |
| run-1 | browse/showtimes | 5.766 | 12.918 | 33.799 | PASS / PASS |
| run-1 | browse/seatmap | 7.106 | 34.223 | 82.441 | PASS / PASS |
| run-1 | contention/hold | 19.874 | 36.729 | 37.617 | PASS / PASS |
| run-1 | race/hold | 27.122 | 66.041 | 53.140 | PASS / PASS |
| run-1 | book/hold | 37.796 | 145.323 | 105.029 | PASS / PASS |
| run-1 | book/payment | 24.332 | 90.237 | 63.313 | PASS / PASS |
| run-2 | browse/showtimes | 6.163 | 12.918 | 33.799 | PASS / PASS |
| run-2 | browse/seatmap | 7.614 | 34.223 | 82.441 | PASS / PASS |
| run-2 | contention/hold | 19.181 | 36.729 | 37.617 | PASS / PASS |
| run-2 | race/hold | 26.510 | 66.041 | 53.140 | PASS / PASS |
| run-2 | book/hold | 37.476 | 145.323 | 105.029 | PASS / PASS |
| run-2 | book/payment | 22.078 | 90.237 | 63.313 | PASS / PASS |

### A+C/benchmark: SQL sơ đồ tĩnh trước/sau tại tải 100

| Lượt | Scenario | Calls A1 → ứng viên | Calls/workflow A1 → ứng viên | Giảm | SQL tổng ms A1 → ứng viên |
| --- | --- | --- | --- | ---: | --- |
| run-1 | browse | 6001 → 0 | 1.000000 → 0.000000 | 100.000% | 892.514 → 0.000 |
| run-1 | contention | 6002 → 1 | 1.000167 → 0.000167 | 99.983% | 991.348 → 0.144 |
| run-1 | race | 6002 → 0 | 1.000167 → 0.000000 | 100.000% | 1070.860 → 0.000 |
| run-1 | book | 6012 → 0 | 1.002000 → 0.000000 | 100.000% | 1203.206 → 0.000 |
| run-2 | browse | 6001 → 0 | 1.000000 → 0.000000 | 100.000% | 1151.686 → 0.000 |
| run-2 | contention | 6002 → 1 | 1.000167 → 0.000167 | 99.983% | 1024.557 → 0.168 |
| run-2 | race | 6002 → 0 | 1.000167 → 0.000000 | 100.000% | 1231.410 → 0.000 |
| run-2 | book | 6012 → 0 | 1.002000 → 0.000000 | 100.000% | 1211.478 → 0.000 |

### A+C/benchmark: SQL xung đột contention trước/sau tại tải 100

| Lượt | Rows/call A1 → ứng viên | SQL mean ms A1 → ứng viên | Giảm rows/call |
| --- | --- | --- | ---: |
| run-1 | 9.187308 → 0.995072 | 0.119732 → 0.060465 | 89.169% |
| run-2 | 9.186925 → 0.996476 | 0.125993 → 0.054343 | 89.153% |

Requested-seat SQL của ứng viên gồm precheck và fresh read sau rollback. SQL CSV gồm setup sau khi reset statistics; HTTP phase:load loại setup. Thời gian pg_stat_statements chỉ là thời gian statement trên DB, không thay thời gian acquire/HTTP/commit hoặc số fsync.

### A+C/benchmark: mức tải cao nhất đạt trong các bước đã thử

| Lượt | Scenario | Target/s | Workflow/s | p95 ms |
| --- | --- | ---: | ---: | ---: |
| run-1 | browse | 400 | 400.03 | 6.464 |
| run-1 | contention | 600 | 600.02 | 39.560 |
| run-1 | race | 600 | 600.02 | 168.995 |
| run-1 | book | 150 | 150.02 | 43.339 |
| run-2 | browse | 800 | 800.02 | 78.315 |
| run-2 | contention | 600 | 600.02 | 37.216 |
| run-2 | race | 400 | 400.02 | 40.551 |
| run-2 | book | 200 | 200.02 | 154.711 |

### A+C/benchmark: mọi bước tải và giới hạn đã thử

`held` = PASS theo grader baseline của bước tải; `broke` = FAIL, lý do được giữ nguyên. Guardrail endpoint lịch sử/mới được chấm riêng tại tải chung 100 ở bảng trên.

| Lượt | Scenario | Target/s | Đạt/s | p95 ms | Dropped | Lỗi % / checks % | Kết quả |
| --- | --- | ---: | ---: | ---: | ---: | --- | --- |
| run-1 | browse | 50 | 50.02 | 8.579 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 100 | 100.02 | 6.579 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 200 | 200.02 | 5.705 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 400 | 400.03 | 6.464 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | browse | 800 | 800.02 | 244.224 | 0 | 0.0000 / 100.0000 | broke p95 > 200ms |
| run-1 | browse | 600 | 600.02 | 244.290 | 0 | 0.0000 / 100.0000 | broke p95 > 200ms |
| run-1 | contention | 50 | 50.02 | 19.043 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 100 | 100.02 | 19.874 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 200 | 200.07 | 16.472 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 400 | 400.02 | 17.232 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | contention | 800 | 725.43 | 3208.303 | 4475 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-1 | contention | 600 | 600.02 | 39.560 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 50 | 50.02 | 34.233 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 100 | 100.02 | 27.122 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 200 | 199.98 | 25.240 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 400 | 400.00 | 47.802 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | race | 800 | 769.13 | 2253.045 | 1853 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-1 | race | 600 | 600.02 | 168.995 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | book | 50 | 50.02 | 32.296 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | book | 100 | 100.02 | 33.879 | 0 | 0.0000 / 100.0000 | held  |
| run-1 | book | 200 | 197.68 | 233.943 | 140 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations |
| run-1 | book | 150 | 150.02 | 43.339 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 50 | 50.00 | 8.097 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 100 | 100.02 | 6.881 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 200 | 200.00 | 6.238 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 400 | 400.00 | 6.392 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | browse | 800 | 800.02 | 78.315 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 50 | 50.02 | 19.126 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 100 | 100.02 | 19.181 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 200 | 199.97 | 16.185 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 400 | 400.02 | 14.663 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | contention | 800 | 800.00 | 856.444 | 0 | 0.0000 / 100.0000 | broke p95 > 200ms |
| run-2 | contention | 600 | 600.02 | 37.216 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 50 | 50.02 | 30.168 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 100 | 100.00 | 26.510 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 200 | 200.02 | 24.228 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 400 | 400.02 | 40.551 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | race | 800 | 757.45 | 2771.740 | 2553 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | race | 600 | 600.00 | 259.863 | 0 | 0.0000 / 100.0000 | broke p95 > 200ms |
| run-2 | book | 50 | 50.02 | 25.982 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | book | 100 | 100.02 | 33.536 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | book | 200 | 200.02 | 154.711 | 0 | 0.0000 / 100.0000 | held  |
| run-2 | book | 400 | 259.63 | 8922.459 | 8426 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |
| run-2 | book | 300 | 256.90 | 4561.093 | 2586 | 0.0000 / 100.0000 | broke p95 > 200ms; dropped iterations; achieved < 95% |

### A+C/benchmark: warm-up giữ nguyên

| Lượt | Scenario | p95 ms | Dropped | Lỗi ngoài dự kiến |
| --- | --- | ---: | ---: | ---: |
| run-1 | browse | 11.294 | 0 | 0.00000 |
| run-1 | contention | 23.962 | 0 | 0.00000 |
| run-1 | race | 33.525 | 0 | 0.00000 |
| run-1 | book | 27.130 | 0 | 0.00000 |
| run-2 | browse | 9.859 | 0 | 0.00000 |
| run-2 | contention | 20.659 | 0 | 0.00000 |
| run-2 | race | 92.087 | 0 | 0.00000 |
| run-2 | book | 28.796 | 0 | 0.00000 |

### A+C/benchmark: đối soát DB

| Lượt | Hold / payment | Booking / confirmed / pending | Ghế trùng / đơn dở / sai giá | Kết quả |
| --- | --- | --- | --- | --- |
| run-1 | 32865 / 32865 | 32865 / 32865 / 0 | 0 / 0 / 0 | PASS |
| run-2 | 54996 / 54996 | 54996 / 54996 / 0 | 0 / 0 / 0 | PASS |

### A+C/benchmark: đối soát tranh ghế tại tải 100

| Lượt | Scenario | Tạo / nhả booking | 409 đã phân loại | Ghế còn / ghế phân biệt |
| --- | --- | --- | ---: | --- |
| run-1 | contention | 10 / 0 | 5991 | 10 / 10 |
| run-1 | race | 2860 / 2860 | 3141 | 0 / 0 |
| run-2 | contention | 10 / 0 | 5991 | 10 / 10 |
| run-2 | race | 2870 / 2870 | 3130 | 0 / 0 |

## Giới hạn và bàn giao

Máy Windows/Docker dùng chung; dịch vụ nền không bị dừng. Chênh lệch F4/F5 không được diễn giải thành mức tăng tốc production do một thay đổi duy nhất. Giữ raw của mọi bước quá tải, mẫu thiếu, probe bị hủy và số đo lịch sử. Công suất chỉ áp dụng các mức đã thử.

A2/A3 giữ nghiệm thu đã có; AT-02–AT-05 chạy hồi quy trong verify hiện tại. AT-01/AT-06 và xác nhận A1/A4 phải đối chiếu đúng JAR/source ở trên. B và INT vẫn theo dõi riêng.

[Số liệu đầy đủ](2026-12-11-A4-F5-so-lieu.json), [công cụ và cách chạy lại](../../../../loadtest/f5/README.vi.md). Raw ở `loadtest/results/f5/`, build/source/gate/JFR/protocol ở `target/a4-f5/`, ngoài Git. Audit exit 0 chỉ xác nhận nhất quán; đọc cờ tổng và từng tiêu chí. Không commit/push/merge trong đợt này.
