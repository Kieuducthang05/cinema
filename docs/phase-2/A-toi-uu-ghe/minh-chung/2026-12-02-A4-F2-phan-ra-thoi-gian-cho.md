# A4-F2 · Phân rã Hikari, JDBC và PostgreSQL tại tải 100

Đã thực hiện trên `phase2-a` ngày 02/12/2026, protocol/công cụ ghim tại `3622f4c` trước phép đo chính. **Đây là kết quả chẩn đoán; A4 vẫn Cần sửa.** JAR ứng dụng giữ nguyên, F3 chưa thực hiện. Có 8 step đo với 71,627 HTTP request phase:load, hai mode control/profile, mỗi mode hai lượt contention/book. 4 đối chiếu DB book và 4 kiểm tra tranh ghế PASS. Gate 148 test PASS được kế thừa từ A4 cùng JAR, không chạy Maven mới.

## 1. Kết luận có bằng chứng và phần còn mở

**F2 đã hoàn thành phần phân rã kỹ thuật và có ca tái hiện ở tải 100; chủ việc A/C đã nghiệm thu ngày 02/12/2026 trong chat. A4 chưa đạt nghiệm thu.** Kết luận này giới hạn ở hai scenario và môi trường đo đã chốt.

1. **Chờ Hikari chiếm phần lớn đuôi chậm của book.** Trong nhóm request từ p95 trở lên, thời gian acquire sau loại trùng chiếm 87,23% / 86,93% của hold và 93,14% / 93,34% của payment ở hai lượt. JFR ThreadPark trong Hikari lần lượt cùng mức 87,19% / 86,90% và 93,07% / 93,27%. Pending peak đo được là 34 / 50; acquire span có max 2.457,26 / 2.676,72 ms. Đây là bằng chứng trực tiếp trên cùng request, không suy từ riêng p95 SQL.
2. **Có chờ PostgreSQL tại commit liên quan WAL.** Với book, ghép bảo thủ cùng PID/span xác nhận 1.321 / 769 mẫu Commit + LWLock/WALWrite và 714 / 568 mẫu Commit + IO/WalSync. Các mẫu này chỉ ra phần chờ phía DB tại những thời điểm cụ thể; chưa tách được nguyên nhân vật lý giữa storage, Docker, lịch CPU và tải nền.
3. **Contention cũng có đuôi chờ connection.** Trong nhóm 409 từ p95 trở lên, Acquire chiếm 52,50% / 67,71%, SQL 24,68% / 20,69%, commit+rollback 7,31% / 7,52%. Có 4.815 / 4.823 INSERT_SEAT lỗi 23505, rollback tương ứng và đọc xung đột mới. P95 của riêng INSERT lỗi là 10,05 / 7,01 ms, rollback 9,17 / 5,94 ms; chúng không giải thích toàn bộ đuôi request. Acquire p95 trên mọi lần borrow chỉ 0,009 / 0,0101 ms vẫn có max 971 / 1.166 ms: một request borrow nhiều lần, nên p95 theo call có thể che đuôi theo request. Poll pending lượt một thấy 0 nhưng JFR/interval vẫn bắt chờ ngắn giữa các tick.

Mỗi workflow book có 3 lần borrow ở hold và 2 lần ở payment trong cả hai lượt. Đây là số lần borrow, không đồng nghĩa với 5 transaction ghi dữ liệu; cần giữ ranh giới transaction/rollback đúng khi tối ưu.

**Mức đã chứng minh:** thành phần chờ trực tiếp, đường SQL lỗi/rollback/commit và ảnh hưởng đến đuôi p95 đã có số đo lặp lại. Bộ control không agent/JFR cũng tái hiện độ trễ cao (contention 232,77 / 157,20 ms; book 115,92 / 999,14 ms). Chi phí profiling và dao động theo thời điểm chưa được tách bằng thứ tự ngẫu nhiên, nên không dùng chênh lệch hai mode để tuyên bố tăng tốc hoặc overhead thuần.

**Phần còn mở cho F3:** kiểm chứng giả thuyết thời gian giữ connection trong các vòng JDBC/commit làm xuất hiện đợt xếp hàng ở pool 10. Ưu tiên đối chứng storage/WAL cùng workload, đo số transaction/borrow thực tế và thử giảm round-trip/transaction đọc dư, giữ nguyên tính nguyên tử, rollback và fresh read theo A2/B/C. Thay pool cần đối chứng với năng lực DB và độ bền dữ liệu. Chưa có thay đổi pool, SQL production, fsync hay synchronous_commit trong F2. Không quy toàn bộ SocketRead cho mạng; các mẫu idle/ClientRead đã được giữ riêng. F3 chưa thực hiện.

| Điều kiện F2 | Bằng chứng | Trạng thái kỹ thuật |
| --- | --- | --- |
| Phân rã được phần chờ | Request/span đầy đủ, loại trùng khoảng thời gian; Hikari park, SQL và commit/rollback | Đạt |
| Có ca tái hiện | Hai lượt cố định tải 100 mỗi mode; calibration acquire/23505/transactionid có blocker | Đạt |
| Định lượng liên hệ với p95 | Phân rã chính tập đuôi ≥p95, bảng endpoint và request ID cụ thể | Đạt |
| Kết luận nguyên nhân vật lý duy nhất hoặc sửa hết A4 | Chưa được chứng minh; cần đối chứng và sửa theo F3 | Còn mở |


## 2. Protocol đã chốt và môi trường

- JAR giữ nguyên SHA-256 `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9`, mã ứng dụng `9732c4b33912fd831299433b6f3ca03d8dec18fe`; không sửa production/pool/SQL để làm F3.
- Tập trung contention (đường 409/INSERT thất bại) và book (201/200/commit). Hai mode theo thứ tự control rồi profile, mỗi mode hai lượt; mỗi scenario warm-up 50 workflow/s trong 60s rồi đo cố định 100/60s. Không có sweep quá tải trước đó. Browse/race không nằm trong protocol tập trung này.
- Cùng fixture chẩn đoán: từ snapshot F1, chỉ starts_at/ends_at 4.500 showtime dịch +24 giờ, UUID/giá/dữ liệu khác giữ nguyên. Snapshot mới SHA-256 `8ae0dabab577797cf7b0ee7aa373bf367bc334ba3e9bdbf990fdd59502afb3bb`. Dùng để đối chiếu hai mode F2; không thay baseline nghiệm thu A1/F1.
- Java 21, ActiveProcessorCount=4, CPU 0–3, heap 512–1536 MB, Hikari 10; PG17.11 2CPU/1536MB; k6 v2.3.0 CPU4–5, cache PT10M/256. App/DB phục hồi fixture trước mỗi lượt.
- Cả hai mode giữ telemetry chuẩn, thêm Hikari usage/idle/max/timeout, monitor JDBC PG 20Hz trên CPU6 với timestamp client trước/sau và server. Control không agent/JFR; profile có agent + JFR. Không native CPU/RAM sampler.
- Gắn request ID/endpoint/status và span Acquire, Usage, SQL, Commit, Rollback; ghi SQLSTATE kể cả lỗi, backend PID để ghép wait_event/blocker; JFR SocketRead/Park/Monitor và sample stack đồng bộ UTC. Dùng header chẩn đoán ở cả hai mode để loại setup khỏi request span.
- Kiểm tra công cụ riêng: calibration có acquire chờ có chủ đích, duplicate INSERT 23505, rollback/commit, PG transactionid với blocker. Bộ đo phải chứng minh coverage và sai số đồng hồ; giữ mọi kết quả, không chỉ ca chậm.
- Sau chạy: chấm lại summary bằng report.py, kiểm tra DB book/tranh ghế, phân rã cùng request (Usage chồng lấp SQL/transaction), so mode để thấy overhead; không cộng p95 thành tổng. Nếu không tái hiện được hoặc chưa tách được nguyên nhân cuối, ghi rõ phần còn mở, không suy đoán.

| Mode | Bắt đầu Asia/Bangkok | Kết thúc Asia/Bangkok | Agent | JFR |
| --- | --- | --- | --- | --- |
| control | 02/12/2026 08:11:47 | 02/12/2026 08:26:25 | False | False |
| profile | 02/12/2026 08:26:27 | 02/12/2026 08:40:51 | True | True |

JAR SHA-256: `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9`. Snapshot chẩn đoán: `8ae0dabab577797cf7b0ee7aa373bf367bc334ba3e9bdbf990fdd59502afb3bb`. Audit xác nhận đúng 4.500 dòng, chỉ starts_at/ends_at tăng 24 giờ; UUID, giá và dữ liệu khác không đổi. Seed-counts khớp, pastShowtimes=0 mỗi lượt. Các container nền giữ nguyên; không có native CPU/RAM sampler. Sau chạy cả hai DB test được dừng, dữ liệu giữ để đối soát.

Control có monitor PG và telemetry bổ sung ở step đo; không agent/JFR. Profile thêm agent/JFR. Warm-up không bật monitor PG/telemetry định kỳ như bộ chạy gốc; riêng mode profile vẫn có agent/JFR xuyên suốt tiến trình. Thứ tự control rồi profile cố định, không ngẫu nhiên hóa; so sánh hai mode là quan sát độ nhạy với instrumentation và thời điểm, chưa tách được overhead thuần.

## 3. Kiểm chứng công cụ và coverage

- Calibration trên DB riêng: chờ acquire tối đa 191.38 ms; INSERT lỗi 23505 tối đa 241.44 ms; có SQL pg_sleep ≥100 ms, commit/rollback, Usage; bắt 4 snapshot transactionid có blocker. Agent báo 0 lỗi và 0 loan còn giữ. Đây là ca kiểm chứng công cụ, không dùng thay phép tái hiện nghiệp vụ.
- Mỗi app profile đã transform đủ ApplicationFilterChain, HikariPool, ProxyConnection, PgStatement, PgConnection; không có lỗi Byte Buddy. SQL có backend PID, không UNKNOWN.
- Request có header X-F2-Phase=load; số request trong từng cửa sổ đo khớp chính xác http_reqs phase:load của k6. Setup không trộn vào request span. Từng request khớp tổng/count span Acquire/SQL/Commit/Rollback; không cộng percentile của nhiều loại span để tạo p95 request.
- Usage đo từ checkout đến close, bao SQL/transaction nên được báo riêng. Request span bắt đầu trong Tomcat filter, không gồm thời gian xếp hàng trước filter. Phần dư còn có Hibernate, xử lý Java/serialization/logging và API JDBC ngoài các method đang đo.

## 4. Độ trễ và độ nhạy với instrumentation

| Mode | Lượt | Scenario | Workflow/s | P95 HTTP ms | Hold p95 ms | Payment p95 ms | Dropped | Step |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| control | run-1 | contention | 100.00 | 232.77 | 232.77 | — | 0 | p95 > 200ms |
| control | run-1 | book | 99.77 | 115.92 | 144.46 | 83.50 | 15 | dropped iterations |
| control | run-2 | contention | 100.02 | 157.20 | 157.20 | — | 0 | Đạt |
| control | run-2 | book | 98.52 | 999.14 | 1142.09 | 833.50 | 90 | p95 > 200ms; dropped iterations |
| profile | run-1 | contention | 100.02 | 226.95 | 226.95 | — | 0 | p95 > 200ms |
| profile | run-1 | book | 99.40 | 389.97 | 487.72 | 305.77 | 36 | p95 > 200ms; dropped iterations |
| profile | run-2 | contention | 100.02 | 258.53 | 258.53 | — | 0 | p95 > 200ms |
| profile | run-2 | book | 99.18 | 507.68 | 604.17 | 391.87 | 49 | p95 > 200ms; dropped iterations |

Chấm step bằng report.py của repo: p95 ≤200 ms, lỗi ≤1%, checks ≥99%, dropped=0 và đạt ≥95% tốc độ mục tiêu. Hai mode cùng fixture mới, cùng profile và không sweep quá tải. Các giá trị này không thay kết quả/guardrail A1/F1. Toàn bộ step có checks 100%: True; lỗi ngoài kỳ vọng 0: True; tổng dropped: 190; deadlock: 0.

| Mode | Lượt | Warm-up (50/s) | P95 HTTP ms | Dropped |
| --- | --- | --- | --- | --- |
| control | run-1 | contention | 228.51 | 0 |
| control | run-1 | book | 56.30 | 0 |
| control | run-2 | contention | 57.74 | 0 |
| control | run-2 | book | 55.27 | 0 |
| profile | run-1 | contention | 95.10 | 0 |
| profile | run-1 | book | 50.53 | 0 |
| profile | run-2 | contention | 144.94 | 0 |
| profile | run-2 | book | 58.39 | 0 |

## 5. Hikari và phân rã theo request

| Lượt profile | Scenario | Active peak | Pending peak | Acquire mean ms | Acquire p95 ms | Usage mean ms | Usage p95 ms |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | 8 | 0 | 3.13 | 0.01 | 9.86 | 35.81 |
| run-1 | book | 10 | 34 | 22.86 | 129.04 | 14.09 | 42.48 |
| run-2 | contention | 9 | 17 | 5.28 | 0.01 | 7.88 | 24.55 |
| run-2 | book | 10 | 50 | 27.82 | 162.42 | 11.96 | 35.17 |

Active/pending là đỉnh theo poll: runner chờ một giây sau khi hoàn thành HTTP/SQL của tick; thực tế chỉ có 20–26 tick ở các step profile nên có thể bỏ lỡ đợt ngắn. Acquire/Usage trong bảng dùng span trực tiếp, không lấy MAX rolling của Micrometer làm giá trị riêng của step. Acquire inclusive có thể bao SQL kiểm tra connection; Usage chồng lấp các thành phần bên trong.

| Lượt | Scenario | Endpoint | Status | n | Request p95 ms | Acquire mean | SQL mean | Commit mean | Rollback mean | Dư mean |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | hold | 409 | 5991 | 178.91 | 11.27 | 22.78 | 5.66 | 2.24 | 7.21 |
| run-1 | contention | hold | 201 | 10 | 184.57 | 0.01 | 17.41 | 36.40 | 0.00 | 3.27 |
| run-1 | book | hold | 201 | 5964 | 456.04 | 65.77 | 22.41 | 20.87 | 0.00 | 2.32 |
| run-1 | book | payment | 200 | 5964 | 297.69 | 48.52 | 8.62 | 16.57 | 0.00 | 1.52 |
| run-2 | contention | hold | 409 | 5991 | 234.89 | 19.06 | 18.86 | 5.08 | 1.72 | 4.60 |
| run-2 | contention | hold | 201 | 10 | 182.29 | 6.42 | 36.60 | 28.98 | 0.00 | 3.71 |
| run-2 | book | payment | 200 | 5951 | 379.64 | 56.95 | 7.73 | 12.54 | 0.00 | 1.33 |
| run-2 | book | hold | 201 | 5951 | 573.93 | 82.15 | 21.50 | 16.31 | 0.00 | 2.06 |

Các cột thành phần là **trung bình trên cùng tập request**, đơn vị ms. Đã chia khoảng thời gian để loại chồng lấp: SQL lồng trong Acquire được tính vào SQL, phần Acquire còn lại đứng riêng; rawInclusiveComponents và CSV gốc vẫn giữ số inclusive. Thứ tự phân bổ là SQL, Commit, Rollback, Acquire; phần dư là phần request còn lại. P95 request nằm trong filter, khác p95 HTTP k6 do ranh giới và truyền/nhận. Nhóm 201 của contention chỉ có 10 mẫu, khác nhóm book có hàng nghìn mẫu.

Tập đuôi là các request có thời gian ≥p95 của từng nhóm. Tỷ lệ tính bằng tổng thời gian thành phần / tổng thời gian request của chính tập đó:

| Lượt | Scenario | Endpoint | Status | n đuôi | Mean đuôi ms | Acquire % | SQL % | Commit+rollback % | Dư % | JDBC socket % |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | hold | 409 | 300 | 358.57 | 52.50 | 24.68 | 7.31 | 15.51 | 30.82 |
| run-1 | contention | hold | 201 | 1 | 250.73 | 0.00 | 13.82 | 85.20 | 0.97 | 98.31 |
| run-1 | book | hold | 201 | 299 | 780.07 | 87.23 | 7.66 | 4.85 | 0.26 | 12.29 |
| run-1 | book | payment | 200 | 299 | 567.26 | 93.14 | 2.32 | 4.26 | 0.27 | 6.43 |
| run-2 | contention | hold | 409 | 300 | 452.67 | 67.71 | 20.69 | 7.52 | 4.08 | 27.60 |
| run-2 | contention | hold | 201 | 1 | 206.34 | 0.01 | 22.80 | 75.83 | 1.36 | 98.03 |
| run-2 | book | payment | 200 | 298 | 676.54 | 93.34 | 2.73 | 3.74 | 0.19 | 6.19 |
| run-2 | book | hold | 201 | 298 | 967.94 | 86.93 | 8.55 | 4.31 | 0.20 | 12.68 |

SocketRead là thời gian sự kiện JFR ≥1 ms có frame PostgreSQL, nằm trong cùng request/thread; nó chồng lấp SQL/transaction và có thể nằm trong acquire/phần dư, nên không cộng cột socket vào các cột khác. Những thao tác ngắn dưới ngưỡng không nằm trong tổng socket.

## 6. SQL thành công/thất bại, rollback và commit

| Lượt | Scenario | Loại | Thao tác | SQLSTATE | n | Mean ms | P95 ms | Max ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | Commit | commit | Thành công | 28839 | 1.19 | 4.67 | 208.47 |
| run-1 | contention | Rollback | rollback | Thành công | 4815 | 2.79 | 9.17 | 89.95 |
| run-1 | contention | SQL | CONFLICT_READ | Thành công | 4815 | 2.96 | 9.00 | 113.67 |
| run-1 | contention | SQL | INSERT_BOOKING | Thành công | 4825 | 3.22 | 9.38 | 464.19 |
| run-1 | contention | SQL | INSERT_SEAT | Thành công | 10 | 3.17 | 7.34 | 9.87 |
| run-1 | contention | SQL | INSERT_SEAT | 23505 | 4815 | 3.68 | 10.05 | 464.14 |
| run-1 | contention | SQL | LOCK_SHOWTIME | Thành công | 4825 | 2.82 | 8.87 | 86.81 |
| run-1 | book | Commit | commit | Thành công | 59640 | 3.74 | 15.89 | 450.31 |
| run-1 | book | SQL | INSERT_BOOKING | Thành công | 5964 | 3.13 | 8.14 | 402.50 |
| run-1 | book | SQL | INSERT_SEAT | Thành công | 5964 | 3.02 | 7.36 | 401.03 |
| run-1 | book | SQL | LOCK_SHOWTIME | Thành công | 5964 | 3.04 | 7.99 | 399.76 |
| run-2 | contention | Commit | commit | Thành công | 28847 | 1.06 | 2.91 | 230.02 |
| run-2 | contention | Rollback | rollback | Thành công | 4823 | 2.14 | 5.94 | 108.17 |
| run-2 | contention | SQL | CONFLICT_READ | Thành công | 4823 | 2.32 | 6.12 | 228.89 |
| run-2 | contention | SQL | INSERT_BOOKING | Thành công | 4833 | 2.79 | 6.89 | 230.44 |
| run-2 | contention | SQL | INSERT_SEAT | Thành công | 10 | 5.60 | 12.13 | 12.65 |
| run-2 | contention | SQL | INSERT_SEAT | 23505 | 4823 | 2.71 | 7.01 | 163.21 |
| run-2 | contention | SQL | LOCK_SHOWTIME | Thành công | 4833 | 2.70 | 6.66 | 108.58 |
| run-2 | book | Commit | commit | Thành công | 59510 | 2.88 | 11.61 | 684.42 |
| run-2 | book | SQL | INSERT_BOOKING | Thành công | 5951 | 2.84 | 7.07 | 175.89 |
| run-2 | book | SQL | INSERT_SEAT | Thành công | 5951 | 2.77 | 6.59 | 684.50 |
| run-2 | book | SQL | LOCK_SHOWTIME | Thành công | 5951 | 3.01 | 7.47 | 291.43 |

SQL đo PgStatement.execute(CachedQuery,ParameterList,int), giữ cả đường ném exception. Commit/Rollback đo API PgConnection, gồm cả lời gọi không phải gửi thêm lệnh DB. JDBC duration gồm driver, truyền/nhận và phía DB; không gọi toàn bộ giá trị này là thời gian xử lý SQL trên server.

| Lượt contention | Thao tác | Lần gọi JDBC | JDBC lỗi | Calls pg_stat_statements |
| --- | --- | --- | --- | --- |
| run-1 | INSERT_BOOKING | 4825 | 0 | 4825 |
| run-1 | INSERT_SEAT | 4825 | 4815 | 10 |
| run-2 | INSERT_BOOKING | 4833 | 0 | 4833 |
| run-2 | INSERT_SEAT | 4833 | 4823 | 10 |

CSV pg_stat_statements còn gồm setup/preflight sau reset; request spans đã loại setup. Các đường INSERT lỗi được thể hiện riêng trong agent thay vì suy từ mean của các lần thực thi có mặt trong pg_stat_statements. Phần SQL rows/calls của A2/A3 và kết luận F1 được giữ nguyên.

Phân loại theo exception SQL quan sát được trên cùng request (không suy tên constraint từ thông báo có dữ liệu):

| Lượt | Scenario | Endpoint | Status | Đường thực thi | n | P95 request ms | SQL mean ms | Dư mean ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | hold | 409 | 409 without SQL exception | 1176 | 106.16 | 11.54 | 5.10 |
| run-1 | contention | hold | 409 | INSERT_SEAT 23505 | 4815 | 196.65 | 25.52 | 7.73 |
| run-1 | contention | hold | 201 | successful | 10 | 184.57 | 17.41 | 3.27 |
| run-1 | book | hold | 201 | successful | 5964 | 456.04 | 22.41 | 2.32 |
| run-1 | book | payment | 200 | successful | 5964 | 297.69 | 8.62 | 1.52 |
| run-2 | contention | hold | 409 | INSERT_SEAT 23505 | 4823 | 249.87 | 21.36 | 5.04 |
| run-2 | contention | hold | 409 | 409 without SQL exception | 1168 | 178.00 | 8.52 | 2.80 |
| run-2 | contention | hold | 201 | successful | 10 | 182.29 | 36.60 | 3.71 |
| run-2 | book | payment | 200 | successful | 5951 | 379.64 | 7.73 | 1.33 |
| run-2 | book | hold | 201 | successful | 5951 | 573.93 | 21.50 | 2.06 |

## 7. PostgreSQL wait_event và ghép thời gian

| Lượt profile | Scenario | Tick | Active snapshot | Có blocker | RTT p50 ms | RTT p95 ms | Server-client median ms | Active wait (số snapshot) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | 1178 | 181 | 24 | 3.43 | 17.97 | 794.91 | none/none: 141; Lock/transactionid: 24; Client/ClientRead: 10; LWLock/WALWrite: 4; IO/WalSync: 1; LWLock/BufferContent: 1 |
| run-1 | book | 1165 | 2819 | 0 | 4.02 | 25.86 | 569.65 | LWLock/WALWrite: 1641; IO/WalSync: 886; none/none: 250; IO/WalWrite: 19; Client/ClientRead: 18; IO/WalInitWrite: 4; LWLock/BufferContent: 1 |
| run-2 | contention | 1211 | 200 | 15 | 3.43 | 17.83 | 616.13 | none/none: 164; Lock/transactionid: 15; LWLock/BufferContent: 9; Client/ClientRead: 7; IO/WalSync: 4; LWLock/WALWrite: 1 |
| run-2 | book | 1149 | 2134 | 0 | 3.82 | 25.50 | 529.84 | LWLock/WALWrite: 1030; IO/WalSync: 840; none/none: 240; Client/ClientRead: 18; IO/WalWrite: 4; IO/DataFileExtend: 2 |

Mỗi tick dùng connection JDBC riêng ngoài Hikari, ghi giờ client trước/sau query và giờ server. Khoảng client trước/sau là biên bảo thủ cho thời điểm chụp, không giả định hai đồng hồ hoàn toàn bằng nhau. Bảng sau chỉ ghép khi cùng backend PID và toàn bộ khoảng query monitor nằm trong một SQL/transaction span; state idle được giữ để tránh quy mọi thời gian JDBC cho DB đang chạy:

| Lượt | Scenario | Span operation | SQLSTATE | PG state | Wait type/event | Lệnh PG tại mẫu | Số mẫu |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | commit | OK | idle | Client/ClientRead | COMMIT | 110 |
| run-1 | contention | SELECT_BOOKING | OK | idle in transaction | Client/ClientRead | OTHER | 89 |
| run-1 | contention | SELECT_SHOWTIME | OK | idle in transaction | Client/ClientRead | OTHER | 71 |
| run-1 | contention | INSERT_SEAT | 23505 | idle in transaction (aborted) | Client/ClientRead | INSERT_SEAT | 54 |
| run-1 | contention | INSERT_BOOKING | OK | idle in transaction | Client/ClientRead | INSERT_BOOKING | 51 |
| run-1 | contention | DELETE_LAPSED | OK | idle in transaction | Client/ClientRead | DELETE_BOOKING | 48 |
| run-1 | contention | rollback | OK | idle | Client/ClientRead | ROLLBACK | 46 |
| run-1 | contention | LOCK_SHOWTIME | OK | idle in transaction | Client/ClientRead | LOCK_SHOWTIME | 44 |
| run-1 | book | commit | OK | active | LWLock/WALWrite | COMMIT | 1321 |
| run-1 | book | commit | OK | active | IO/WalSync | COMMIT | 714 |
| run-1 | book | commit | OK | idle | Client/ClientRead | COMMIT | 197 |
| run-1 | book | SELECT_BOOKING | OK | idle in transaction | Client/ClientRead | OTHER | 74 |
| run-1 | book | SELECT_SHOWTIME | OK | idle in transaction | Client/ClientRead | OTHER | 37 |
| run-1 | book | DELETE_LAPSED | OK | idle in transaction | Client/ClientRead | DELETE_BOOKING | 29 |
| run-1 | book | LOCK_SHOWTIME | OK | idle in transaction | Client/ClientRead | LOCK_SHOWTIME | 21 |
| run-1 | book | INSERT_SEAT | OK | idle in transaction | Client/ClientRead | INSERT_SEAT | 20 |
| run-2 | contention | SELECT_BOOKING | OK | idle in transaction | Client/ClientRead | OTHER | 83 |
| run-2 | contention | commit | OK | idle | Client/ClientRead | COMMIT | 81 |
| run-2 | contention | SELECT_SHOWTIME | OK | idle in transaction | Client/ClientRead | OTHER | 46 |
| run-2 | contention | LOCK_SHOWTIME | OK | idle in transaction | Client/ClientRead | LOCK_SHOWTIME | 45 |
| run-2 | contention | DELETE_LAPSED | OK | idle in transaction | Client/ClientRead | DELETE_BOOKING | 37 |
| run-2 | contention | INSERT_SEAT | 23505 | idle in transaction (aborted) | Client/ClientRead | INSERT_SEAT | 34 |
| run-2 | contention | rollback | OK | idle | Client/ClientRead | ROLLBACK | 29 |
| run-2 | contention | INSERT_BOOKING | OK | idle in transaction | Client/ClientRead | INSERT_BOOKING | 27 |
| run-2 | book | commit | OK | active | LWLock/WALWrite | COMMIT | 769 |
| run-2 | book | commit | OK | active | IO/WalSync | COMMIT | 568 |
| run-2 | book | commit | OK | idle | Client/ClientRead | COMMIT | 86 |
| run-2 | book | SELECT_BOOKING | OK | idle in transaction | Client/ClientRead | OTHER | 47 |
| run-2 | book | INSERT_SEAT | OK | idle in transaction | Client/ClientRead | INSERT_SEAT | 21 |
| run-2 | book | SELECT_SHOWTIME | OK | idle in transaction | Client/ClientRead | OTHER | 18 |
| run-2 | book | UPDATE_BOOKING | OK | idle in transaction | Client/ClientRead | UPDATE_BOOKING | 14 |
| run-2 | book | LOCK_SHOWTIME | OK | idle in transaction | Client/ClientRead | LOCK_SHOWTIME | 13 |

Ảnh chụp 20Hz không phải duration chính xác của mọi wait. Không thấy lock không chứng minh lock bằng 0. ClientRead khi idle nghĩa PG đang chờ client; đó không phải bằng chứng DB đang bận. Theo [tài liệu PostgreSQL 17](https://www.postgresql.org/docs/17/monitoring-stats.html#MONITORING-PG-STAT-ACTIVITY-VIEW), state và wait_event phải được đọc cùng nhau.

## 8. Request chậm cụ thể và cách tái hiện

| Lượt | Scenario | Request ID nội bộ | Endpoint | Status | Request ms | Acquire ms | SQL ms | Tx ms | Dư ms | Socket ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | 6772 | hold | 409 | 1136.25 | 971.27 | 117.52 | 17.62 | 29.83 | 133.58 |
| run-1 | contention | 6781 | hold | 409 | 1085.90 | 1000.85 | 59.11 | 22.76 | 3.18 | 80.33 |
| run-1 | contention | 6767 | hold | 409 | 1038.16 | 887.62 | 78.15 | 69.81 | 2.58 | 146.88 |
| run-1 | book | 24326 | hold | 201 | 2498.68 | 2457.26 | 27.51 | 12.16 | 1.74 | 37.85 |
| run-1 | book | 24398 | hold | 201 | 2152.74 | 2126.22 | 10.75 | 13.57 | 2.20 | 20.93 |
| run-1 | book | 16323 | hold | 201 | 2038.74 | 1948.74 | 62.65 | 25.93 | 1.42 | 86.46 |
| run-2 | contention | 3267 | hold | 409 | 1402.15 | 1199.53 | 164.10 | 33.99 | 4.52 | 196.18 |
| run-2 | contention | 3264 | hold | 409 | 1361.49 | 1221.56 | 107.06 | 16.53 | 16.34 | 121.10 |
| run-2 | contention | 3311 | hold | 409 | 1237.65 | 980.58 | 78.25 | 5.27 | 173.55 | 81.12 |
| run-2 | book | 19457 | hold | 201 | 2832.82 | 2802.82 | 10.06 | 18.26 | 1.68 | 27.06 |
| run-2 | book | 19408 | hold | 201 | 2811.48 | 2778.30 | 15.94 | 15.77 | 1.47 | 30.33 |
| run-2 | book | 23757 | hold | 201 | 2530.97 | 2507.74 | 12.16 | 9.05 | 2.02 | 18.93 |

ID trong bảng chỉ có nghĩa trong app/run tương ứng. Dùng requests.csv lọc id, rồi spans.csv cùng id; ghép backendPid với waits.csv trong khoảng span, đối chiếu JFR native event theo thread/start/end. Đây là các ca thực tế trong tải đã chốt, giữ cả đuôi và mọi mẫu còn lại trong raw CSV. Calibration là ca tái hiện xác định cho acquire/transactionid/duplicate INSERT, được tách riêng khỏi traffic nghiệp vụ.

Để tái chạy thí nghiệm nghiệp vụ, làm theo [bộ F2](../../../../loadtest/f2/README.vi.md): cùng JAR/profile, cùng fixture còn tương lai, hai lượt contention/book tại 100, control rồi profile. Kết quả thời gian local có thể dao động; không chọn lọc lượt hay thay fixture/threshold sau khi nhìn kết quả.

## 9. Tính đúng và phạm vi nghiệm thu

| Mode | Lượt | Hold | Paid | Booking | CONFIRMED | PENDING | Ghế trùng | Booking dở | Sai giá |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| control | run-1 | 8987 | 8987 | 8987 | 8987 | 0 | 0 | 0 | 0 |
| control | run-2 | 8912 | 8912 | 8912 | 8912 | 0 | 0 | 0 | 0 |
| profile | run-1 | 8965 | 8965 | 8965 | 8965 | 0 | 0 | 0 | 0 |
| profile | run-2 | 8952 | 8952 | 8952 | 8952 | 0 | 0 | 0 | 0 |

4 kiểm tra contention invariant PASS; 4 đối chiếu book gồm warm-up và đo chính thức PASS. Test nghiệp vụ/transaction/cache 148 PASS là gate A4 kế thừa đúng JAR, 0 skipped; F2 không build hoặc chạy Maven lại. F2 bổ sung công cụ chẩn đoán và calibration thật, không đổi source production, migration, pool hay chính sách lỗi. F3 chưa thực hiện.

A1 vẫn chờ chủ việc xác nhận; A2/A3 đã được chủ việc nghiệm thu. **A4/AT-06 giữ Cần sửa**, các điểm FAIL/thiếu dữ liệu F1 chưa được phép đo tập trung F2 này đóng thay. B/C và INT theo dõi riêng.

## 10. Tệp bàn giao và audit

- [Số liệu F2](2026-12-02-A4-F2-so-lieu.json): metadata, mỗi step, phân rã request/span/SQL/PG, mẫu chậm và kiểm tra độc lập.
- [Bộ công cụ F2](../../../../loadtest/f2/README.vi.md), [agent](../../../../loadtest/f2/F2Agent.java), [monitor](../../../../loadtest/f2/F2Monitor.java), [audit](../../../../loadtest/f2/audit.py).
- Raw local được tập hợp tại `target/a4-f2-evidence/`; kết quả runner gốc giữ trong loadtest/results/a1 theo run-index.json.
- Native CSV dùng stack ID và stacks.csv, giữ nguyên các sự kiện thuộc 6 loại đã chọn và stack tối đa 48 frame như bản xuất ban đầu. Bản CSV chưa nén từ điển và JFR gốc vẫn giữ local. Chuyển mã/export và sửa audit diễn ra sau tải, không thay agent đã đo.
- `cinema-A4-F2-2026-12-02.zip` gồm raw summary/SQL/telemetry/wait samples, CSV JFR đã lọc trường, calibration, fixture và log/XML gate kế thừa, nguồn công cụ, mã audit và manifest SHA-256. JFR thô giữ local trong target/a4-f2-tools/jfr-profile; checksum từng recording có trong dữ liệu. Tệp lớn không đưa vào Git.

Sau giải nén, kiểm tra manifest trước rồi chạy Python chuẩn:

```text
python verification/a4-f2-audit.py replay-repo results
```

Audit exit 0 xác nhận tính nhất quán của dữ liệu và coverage; không biến các step FAIL thành PASS hoặc tự nghiệm thu A4. Exporter dùng [RecordingFile của Java 21](https://docs.oracle.com/en/java/javase/21/docs/api/jdk.jfr/jdk/jfr/consumer/RecordingFile.html); bản chia sẻ chỉ chứa các trường chẩn đoán đã chọn, không có bind parameter, token hay URL chứa UUID.

## Cập nhật sau F3 ngày 02/12/2026

Chủ việc A/C đã nghiệm thu F2 trong chat. [F3](2026-12-02-A4-F3-giam-vong-jdbc.md) đã triển khai giảm vòng JDBC, verify mới 154 test PASS và đo lại hai lượt đầy đủ với A1 dựng mới. Kết quả SQL/DB nhất quán nhưng còn FAIL độ trễ/guardrail. A4/AT-06 giữ **Cần sửa**; chưa nghiệm thu A1/A4 hoặc phần A. Các bảng và kết luận lịch sử phía trên được giữ nguyên theo thời điểm chạy.
