# Báo cáo thực hiện A · Tối ưu đặt và xem ghế

Báo cáo ghi những thay đổi thực tế và kết quả đã xác minh. Điền ngày, người thực hiện, commit và liên kết bằng chứng khi cập nhật. Trạng thái tổng hợp nằm trong [bảng theo dõi chung](../04-theo-doi-nghiem-thu.md).

## Thông tin cập nhật

| Trường | Giá trị |
| --- | --- |
| Lần cập nhật gần nhất | 11/12/2026 |
| Người phụ trách | Chủ việc A/C, chạy đo Codex |
| Nhánh hoặc PR | phase2-a |
| Commit được kiểm thử | F5 local gốc 80546f4, JAR hiện tại aaa571cf55c48f20d9d665ea1ee7024b80a4cf2b3ab24c3b89c2325d465e71de, source/gate 187 test lưu trong F5; A riêng giữ đúng JAR F4, chưa commit/push |
| Môi trường và cấu hình | Windows, Java 21, PostgreSQL 17.11, k6 v2.3.0. Cache PT10M/256 phòng; chi tiết trong bằng chứng A1, A2 và A3 |

## A1 · Đo baseline

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Verify, 2 lượt baseline browse/contention/race/book, thống kê SQL và telemetry, đối chiếu DB và checksum |
| File, API hoặc dữ liệu đã thay đổi | Thêm loadtest/a1-baseline.mjs, hướng dẫn chạy lại và báo cáo minh chứng |
| Quyết định thiết kế và lý do | Cùng snapshot seed, profile có giới hạn CPU/RAM, chọn tải 100 workflow/giây để so A2/A3. SQL rows/call và calls/workflow là chỉ số chính |
| PR và commit | Nhánh phase2-a, commit ứng dụng được đo 17e6b66 |
| Ca cần đối chiếu | AT-01 |
| Kết quả kiểm thử và ngày chạy | 01/12/2026. 128 test PASS, 37 step, 616.491 request được đo, 18 kiểm tra SQL PASS. Book giữ lại có 100% checks |
| Liên kết bằng chứng | [Báo cáo A1](minh-chung/2026-12-01-A1-baseline.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chờ người phụ trách duyệt mốc so sánh. Ghi nhận dao động p95 trên máy dùng chung. Lỗi offset bộ đo đã sửa và số liệu book cũ đã được thay thế |
| Bước tiếp theo và người nhận | Người phụ trách A/C duyệt AT-01, sau đó dùng mốc SQL để thực hiện A2 |

## A2 · Tối ưu truy vấn tranh ghế

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Truy vấn theo showtimeId và seatIds sau rollback, đọc thời điểm hiện tại, giữ thứ tự lỗi và đồng bộ điều kiện ghế đang bị chiếm |
| File, API hoặc dữ liệu đã thay đổi | BookingEntityRepository, JpaBookingRepository, Clock trong BusinessConfig, 5 test mới và 2 ca được bổ sung, chế độ chọn scenario/container của runner |
| Quyết định thiết kế và lý do | Trả UUID của tập ghế yêu cầu, dùng index unique hiện có, cùng seed/profile A1 và hai lượt tại tải 100 |
| PR và commit | Nhánh phase2-a, mã A2 188a54c |
| Ca cần đối chiếu | AT-02, AT-03 |
| Kết quả kiểm thử và ngày chạy | 01/12/2026. 133 test PASS, 8 step và 36.005 request được đo, 8 đối chiếu SQL PASS. Giảm 89,12% rows/call trong contention, đạt giới hạn p95 tại 100 |
| Liên kết bằng chứng | [Báo cáo A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chủ việc A/C đã nghiệm thu AT-02/AT-03 ngày 01/12/2026 trong chat. Kết quả độ trễ thuộc môi trường đo dùng chung |
| Bước tiếp theo và người nhận | Tiếp theo A3 theo kế hoạch cache sơ đồ tĩnh trên phase2-a |

## A3 · Cache sơ đồ ghế tĩnh

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Cổng đọc sơ đồ tĩnh, cache bất biến theo phòng, TTL và giới hạn số phòng, vô hiệu hóa sau commit và bỏ qua cache trong transaction |
| File, API hoặc dữ liệu đã thay đổi | SeatLayoutReader, CachedSeatLayoutReader, SeatLayoutChanged, SeatLayoutCacheConfig, ShowtimeService, JpaAuditoriumRepository, application.yml và 15 test mới; không thêm migration/API |
| Quyết định thiết kế và lý do | Caffeine 3.2.4, PT10M/256 phòng; giá tính theo suất và occupancy đọc DB; save/delete thành công phát sự kiện AFTER_COMMIT; rollback không làm bẩn cache |
| PR và commit | Nhánh phase2-a, mã ứng dụng A3 819aea9 |
| Ca cần đối chiếu | AT-04, AT-05 |
| Kết quả kiểm thử và ngày chạy | 01/12/2026. 148 test PASS; 8 step và 54.011 request được đo; 4 đối chiếu SQL PASS; giảm ít nhất 100.00% calls/workflow sơ đồ ở tải 100; guardrail p95 PASS |
| Liên kết bằng chứng | [Báo cáo A3](minh-chung/2026-12-01-A3-cache-so-do-ghe.md), [số liệu](minh-chung/2026-12-01-A3-so-lieu.json) |
| Phần còn thiếu hoặc lỗi cần sửa | Chủ việc A/C đã nghiệm thu A3 ngày 02/12/2026 trong chat; cache theo từng JVM và chính sách maximumSize/maintenance được ghi trong báo cáo |
| Bước tiếp theo và người nhận | Đã chốt A3, thực hiện A4 trên phase2-a |

## A4 · Đo lại và nghiệm thu

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Full verify, hai lượt browse/contention/race/book cùng snapshot/profile A1, chấm lại baseline, kiểm tra SQL/DB và tài nguyên |
| File, API hoặc dữ liệu đã thay đổi | Runner bổ sung kiểm tra book sau tải, seed-timing; báo cáo A4, số liệu JSON và biên bản kỹ thuật. Không đổi production so A3 |
| Quyết định thiết kế và lý do | Giữ mốc 100 và ngưỡng A1; tăng tải đến 800 hoặc dừng theo report.py; giữ cả warm-up và step quá tải |
| PR và commit | phase2-a, commit đo 9732c4b33912fd831299433b6f3ca03d8dec18fe |
| Ca cần đối chiếu | AT-01 đến AT-06 |
| Kết quả kiểm thử và ngày chạy | 02/12/2026. 148 test PASS; 33 step, 444.436 request; 16 kiểm tra SQL và 2 kiểm tra book PASS; p95 guardrail FAIL |
| Liên kết bằng chứng | [Báo cáo A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md), [số liệu](minh-chung/2026-12-02-A4-so-lieu.json), [biên bản](minh-chung/2026-12-02-A4-bien-ban.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Xác minh/đo lại p95 tải 100 ở book/hold, book/payment, browse/showtimes, contention/hold, race/hold; xem báo cáo và đối chứng A1/A4. Chưa chốt phần A |
| Bước tiếp theo và người nhận | Chủ việc A/C review kết quả và trạng thái Cần sửa; tích hợp B/C theo dõi riêng |

## A4-F1 · Đo lại không native sampler/JFR

Đã thực hiện ngày 02/12/2026, cùng JAR A4/A3 và snapshot/profile A1, hai lượt đủ bốn scenario. Có 35 step, 627.174 request, 19 kiểm tra tranh ghế và 2 kiểm tra book PASS. Gate 148 test kế thừa từ đúng JAR A4, không chạy lại Maven.

**F1 chưa đạt điều kiện đóng; A4 Cần sửa.** Contention/hold run-1 ở 100 đạt p95 39,0092 ms > guardrail 36,72889 ms. Book run-2 dừng tại 50 vì 7 dropped nên chưa đo 100. 7/8 điểm tải 100 và 10/12 endpoint có dữ liệu; thiếu dữ liệu không đánh PASS. Không xác nhận sampler là nguyên nhân duy nhất; F2/F3 chưa thực hiện.

Bằng chứng: [báo cáo F1](minh-chung/2026-12-02-A4-F1-do-lai-khong-sampler.md), [số liệu F1](minh-chung/2026-12-02-A4-F1-so-lieu.json). Bộ ZIP F1 có raw, tham chiếu A1/A4, audit và manifest; giữ ngoài Git theo quy ước.

## A4-F2 · Phân rã thời gian chờ

Đã hoàn thành phần phân rã kỹ thuật, chờ chủ việc duyệt. Hai mode control/profile, mỗi mode hai lượt contention/book ở tải 100: 8 step, 71.627 request; 4 kiểm tra tranh ghế và 4 kiểm tra book PASS. Giữ nguyên JAR, gate 148 test kế thừa A4. Fixture chẩn đoán chỉ dịch lịch chiếu +24 giờ, không thay baseline nghiệm thu.

Đuôi ≥p95 của book dành khoảng 87% thời gian cho acquire ở hold và 93% ở payment, có ThreadPark Hikari đối chiếu; pending peak 34/50. Có mẫu PG WALWrite/WalSync ghép đúng Commit. Đã đo INSERT lỗi 23505, rollback và fresh conflict read; nguyên nhân vật lý WAL và giả thuyết gây xếp hàng cần đối chứng F3. F3 chưa thực hiện; A4/AT-06 giữ Cần sửa.

Bằng chứng: [báo cáo F2](minh-chung/2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md), [số liệu](minh-chung/2026-12-02-A4-F2-so-lieu.json), [công cụ](../../../loadtest/f2/README.vi.md). JFR thô giữ local; ZIP chứa CSV dùng từ điển stack và audit có thể chạy lại.

## A4-F3 · Giảm vòng JDBC và đo lại

Chủ việc A/C đã nghiệm thu F2 ngày 02/12/2026 trong chat. F3 triển khai guard Pending bằng UUID và đọc booking đủ ghế/suất bằng một SELECT, bỏ transaction bao ngoài cho các câu đọc độc lập. Không đổi schema/API/pool/durability. Commit ứng dụng 37b8916 trên phase2-a; protocol full 8bf5088.

Sáu test PostgreSQL mới; Maven verify mới **154 test PASS**. Baseline A1 dựng mới 128 test PASS. Focus trước/sau xác nhận giảm SQL/COMMIT API; full mỗi bản hai lượt đủ browse/contention/race/book, có 8 điểm common100. F3: 35 step, 608,737 request phase:load; mọi dữ liệu/SQL/DB được audit. **Hiệu năng còn FAIL; A4/AT-06 giữ Cần sửa.** Không coi số lần gọi COMMIT API là số WAL fsync; nguyên nhân vật lý WAL chưa được cô lập.

Bằng chứng: [báo cáo F3](minh-chung/2026-12-02-A4-F3-giam-vong-jdbc.md), [số liệu](minh-chung/2026-12-02-A4-F3-so-lieu.json), [công cụ](../../../loadtest/f3/README.vi.md). ZIP ngoài Git chứa raw/gates/fixture/audit/manifest; giữ mọi bước FAIL và quá tải. Báo cáo chỉ rõ từng điểm chưa đạt và phương án cần thử tiếp. A1/A4 chưa có xác nhận nghiệm thu; B/C và INT theo dõi riêng.

## A4-F4 · Chẩn đoán race và thử đọc ghế trước khi ghi

Ngày 04/12/2026, giữ nhánh phase2-a và mã chưa commit/push. Thêm precheck hẹp sau khóa suất/cleanup trong transaction tạo booking; unique constraint và rollback → fresh read giữ nguyên. Bốn test mới và toàn bộ **158 test PASS**; A1 archive dựng/verify mới **128 test PASS**.

Hai lượt chẩn đoán trước/sau đã audit đủ hold/abandon và phân rã cùng request. SQL lỗi race giảm 2.923→1.286 và 2.580→977, contention 4.825→4 và 4.825→3; nhưng cải thiện này không đủ để nghiệm thu full. Fixture chẩn đoán +7 ngày giữ riêng; fixture full +2 ngày được chốt trước tải để tương thích browse hôm nay/ngày mai. Chỉ đổi starts_at/ends_at, giữ mọi cột khác.

Full ứng viên có **29 step, 362.242 request phase:load**, đủ tám điểm common100 qua hai phase. Run-1 dừng sau book vì đối soát workflow FAIL: 8.606 hold/8.434 payment được client ghi nhận; DB có 8.612 booking, 8.595 CONFIRMED, 17 PENDING, không phát hiện trùng ghế/đơn thiếu ghế/lệch giá. Log có Hikari timeout trên 30 giây, pool active 10/10 và hàng chờ tới 189. Giữ nguyên raw/metadata chưa hoàn tất của phase đó. Protocol chạy tiếp được ghi trước khi chạy riêng run-2 trên DB/app mới, cùng JAR/fixture/cấu hình; run-2 book đối soát PASS 11.224/11.224. Không coi đây là hai lượt liền mạch, không thay thế lượt FAIL.

**A4/AT-06 vẫn Cần sửa.** Browse hai endpoint vượt guardrail cả hai lượt; contention lượt hai vượt; race/hold 866,87 và 585,60 ms >66,04 ms; book còn quá tải và workflow lượt một FAIL. Mục tiêu SQL và kiểm tra atomicity từ DB đạt, audit nhất quán không đồng nghĩa nghiệm thu PASS. Cần tái hiện/phân rã chính các ca full còn FAIL và chốt môi trường đối chứng trước thay đổi tiếp; chưa cô lập nguyên nhân vật lý storage. Giữ pool/durability/ngưỡng và trạng thái nghiệm thu A1/A4, B/C/INT riêng.

Bằng chứng: [báo cáo F4](minh-chung/2026-12-04-A4-F4-race-precheck.md), [số liệu](minh-chung/2026-12-04-A4-F4-so-lieu.json), [công cụ](../../../loadtest/f4/README.vi.md). Raw/JAR/JFR/gate/manifest ở loadtest/results và target/a4-f4 ngoài Git; ứng viên còn chờ đánh giá, chưa nghiệm thu.

## A4-F5 · Collector độc lập, readiness và nghiệm thu lại

Ngày 10–11/12/2026, dùng đúng JAR A1/F4 đã verify để đo A riêng, giữ workload, pool 10, durability và ngưỡng. Collector PostgreSQL dùng connection độc lập, HTTP sampler ở tiến trình riêng; sau mỗi bước, ngoài cửa sổ đo, chờ pool/transaction hết hàng chờ. Focus book đối chiếu 36.006/36.006 request client/server; có bằng chứng acquire và WALWrite/WalSync, chưa cô lập duy nhất nguyên nhân storage vật lý.

`full-before` phát hiện readiness 503 vì probe SMTP không dùng trong memory benchmark. Sửa riêng `application-benchmark.yml` (`management.health.mail.enabled=false`), thêm `BenchmarkReadinessTest` RED 503 → GREEN 200. Verify mới **187 test PASS**, lưu JAR/source/gate. `full-after` bị gián đoạn ở race/200 lượt một; giữ FAIL do thiếu dữ liệu và chạy lại trọn hai lượt ở `full-after-retry-01`, không ghép dữ liệu. Ghi nhận host/Docker khởi động lại, không coi chênh lệch p95 là hiệu quả duy nhất của sửa mã.

**Kỹ thuật AT-01–AT-06 PASS.** A riêng: 43 bước/1,000,707 request, layout giảm tối thiểu 99.983%, contention rows/call giảm 89.153%. A+C/benchmark: 44 bước/1,114,872 request, giảm 99.983% và 89.153%. Mỗi bản đủ hai lượt, bốn scenario và 8/8 common100; guardrail lịch sử/mới, collector và book/atomicity đều đạt. Book A riêng 32,804 và 33,004; mã hiện tại 32,865 và 54,996, mọi lượng hold/payment/booking/confirmed/ghế bằng nhau, không đơn dở hoặc ghế trùng. Giữ mọi bước quá tải FAIL.

A4 chuyển **Chờ nghiệm thu**, A1 vẫn **Chờ nghiệm thu**; A2/A3/F2 giữ xác nhận cũ. Chủ việc A/C cần duyệt bản local theo JAR/source hash và chốt commit bàn giao khi được phép commit. Chưa có xác nhận mới, chưa commit/push. Benchmark mã hiện tại tắt rate/quota C, vẫn kiểm tra xác minh/khóa account; B/C/INT được nghiệm thu riêng.

Bằng chứng: [báo cáo F5](minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md), [số liệu](minh-chung/2026-12-11-A4-F5-so-lieu.json), [biên bản](minh-chung/2026-12-11-A4-F5-bien-ban.md), [công cụ](../../../loadtest/f5/README.vi.md). Raw/JAR/JFR/source/gate/protocol/manifest giữ local ngoài Git. Các kết luận A4–F4 phía trên là lịch sử theo ngày, không bị thay số liệu.

## Nhật ký thực hiện

Thêm một dòng mỗi lần có thay đổi hoặc kết quả mới. Dùng link đến tệp trong `minh-chung/` nếu cần mô tả chi tiết.

| Ngày | Mã việc | Việc đã làm và kết quả | Người thực hiện | PR hoặc bằng chứng | Việc còn lại |
| --- | --- | --- | --- | --- | --- |
| 01/12/2026 | A1 | Đã chạy verify và hai lượt baseline, đối chiếu 32.995 vé với DB cuối lượt | Codex | [Báo cáo](minh-chung/2026-12-01-A1-baseline.md) | Chờ nghiệm thu AT-01 |
| 01/12/2026 | A2 | Thu hẹp SQL và giữ đúng xung đột, giảm 89,12% rows/call tại tải 100 | Codex | [Báo cáo A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) | Chờ nghiệm thu AT-02/AT-03 |
| 01/12/2026 | A2 | Chủ việc A/C xác nhận nghiệm thu task A2 trong chat | Chủ việc A/C | [Báo cáo A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) | Hoàn thành A2, tiếp theo A3 |
| 01/12/2026 | A3 | Cache sơ đồ theo phòng, 148 test PASS, giảm SQL ít nhất 100.00% tại tải 100 | Codex | [Báo cáo A3](minh-chung/2026-12-01-A3-cache-so-do-ghe.md) | Chờ nghiệm thu AT-04/AT-05; tiếp theo A4 |
| 02/12/2026 | A3 | Chủ việc A/C xác nhận nghiệm thu task A3 trong chat | Chủ việc A/C | [Báo cáo A3](minh-chung/2026-12-01-A3-cache-so-do-ghe.md) | Hoàn thành A3, tiếp theo A4 |
| 02/12/2026 | A4 | Bắt đầu full verify và hai lượt đo bốn scenario, cùng snapshot/profile A1 | Codex | [Báo cáo A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) | Đang thực hiện AT-01 đến AT-06 |
| 02/12/2026 | A4 | Hoàn tất phép đo 33 step và đối chiếu; p95 guardrail FAIL | Codex | [Báo cáo A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) | Cần sửa: Xác minh/đo lại p95 tải 100 ở book/hold, book/payment, browse/showtimes, contention/hold, race/hold; xem báo cáo và đối chứng A1/A4. Chưa chốt phần A |
| 02/12/2026 | A4-F1 | Đã đo hai lượt không native sampler/JFR, kiểm tra độc lập PASS về tính nhất quán; chưa đạt điều kiện đóng | Codex | [Báo cáo F1](minh-chung/2026-12-02-A4-F1-do-lai-khong-sampler.md) | F2 chưa thực hiện; A4 Cần sửa |
| 02/12/2026 | A4-F2 | Đã phân rã request/Hikari/JDBC/PG, kiểm tra coverage và calibration PASS | Codex | [Báo cáo F2](minh-chung/2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md) | Chờ duyệt F2; F3 chưa làm, A4 Cần sửa |
| 02/12/2026 | A4-F2 | Chủ việc A/C xác nhận nghiệm thu F2 trong chat | Chủ việc A/C | [Báo cáo F2](minh-chung/2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md) | Triển khai F3; A4 vẫn mở |
| 02/12/2026 | A4-F3 | Giảm vòng JDBC, 154 test PASS mới, full/focus có audit tái chạy | Codex | [Báo cáo F3](minh-chung/2026-12-02-A4-F3-giam-vong-jdbc.md) | Còn FAIL độ trễ; A4 Cần sửa, chưa đóng phần A |
| 04/12/2026 | A4-F4 | Precheck ghế, 158 test PASS mới, 29 step full qua hai phase; audit giữ mọi FAIL và giới hạn chạy tiếp | Codex | [Báo cáo F4](minh-chung/2026-12-04-A4-F4-race-precheck.md) | Chưa commit/push; còn FAIL hiệu năng/book workflow, A4 Cần sửa |
| 11/12/2026 | A4-F5 | Collector độc lập; sửa readiness benchmark, 187 test PASS; full A riêng và A+C/benchmark đủ hai lượt, toàn bộ tiêu chí kỹ thuật PASS | Codex | [F5](minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md), [biên bản](minh-chung/2026-12-11-A4-F5-bien-ban.md) | Chủ việc duyệt A1/A4 và chốt commit bàn giao; chưa commit/push |
