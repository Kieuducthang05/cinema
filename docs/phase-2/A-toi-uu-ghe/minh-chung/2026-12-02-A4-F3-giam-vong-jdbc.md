# A4-F3 · Giảm vòng JDBC ở đường đọc và đo lại

Đang thực hiện ngày 02/12/2026 trên phase2-a. Chủ việc A/C đã nghiệm thu F2 trong chat và yêu cầu tiếp tục F3. A4 giữ Cần sửa cho đến khi đủ tiêu chí.

## Quyết định trước triển khai và phép đo

- Sửa đường đọc dựa trên F2: scalar live Pending ID cho guard, fetch đủ booking/ghế trong một SELECT, query suất độc lập. Loại transaction bao ngoài chỉ ở các câu đọc độc lập đã lấy đủ dữ liệu; câu đọc vẫn là một snapshot statement và tham gia transaction của caller nếu đang có. Giữ transaction ghi, unique constraint, retry sau rollback, fresh conflict read, khóa suất và conditional confirm như cũ.
- Không thay API/schema, Hikari 10, CPU/heap/cache, fsync/synchronous_commit/storage; không gắn transaction bao toàn bộ BookingService. Phạm vi B/C/INT vẫn riêng; bộ B dùng được method cũ, method scalar mới có default tương thích adapter.
- Freeze JAR trước sửa SHA-256 9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9, ứng dụng 9732c4b. Giữ riêng gate 148 test đã chạy; bản sau sửa phải chạy Maven verify mới và test PostgreSQL cho số SELECT/transaction, đủ dữ liệu ghế, hết hạn và dữ liệu mới sau thay đổi.
- Dùng snapshot F2 SHA-256 8ae0dabab577797cf7b0ee7aa373bf367bc334ba3e9bdbf990fdd59502afb3bb, cùng UUID/giá/cardinality; chỉ lịch chiếu đã dịch +24h ở F2. Kiểm tra pastShowtimes=0 từng lượt. Không thay lịch thêm trong đợt F3 này.
- Đối chứng tập trung bằng công cụ F2 trước/sau: mỗi bản hai lượt contention/book; warm-up 50/60s, đo 100/60s; cùng agent/JFR/monitor, giữ mọi lần đo. Kiểm tra coverage và phân rã inclusive/exclusive, SQL lỗi 23505, rollback/commit. Dùng để định lượng cơ chế; không dùng thay full load.
- Full load: dựng lại baseline A1 17e6b66 trên cùng fixture và chạy bản F3; mỗi bản hai lượt browse/contention/race/book, warm-up 50/60s, giữ thứ tự warm-up → 50 → 100 của A1; luôn đo đủ 50 và 100 kể cả khi 50 FAIL. Sau đó dừng/tăng đôi đến 800 và midpoint theo grader gốc, tái dùng 50/100 đã đo. Refinement được chốt trước full load, thay kế hoạch 100-trước-50 ban đầu để giữ cùng lịch sử làm nóng A1; baseline và F3 dùng cùng thứ tự này. Không agent/JFR/native sampler; giữ telemetry chuẩn. Cùng Java21 CPU0–3/4CPU/heap512–1536MB, k6 CPU4–5, PG17.11 2CPU/1536MB, Hikari10, cache PT10M/256 cho bản A.
- Giữ kết quả A1 lịch sử và guardrail lịch sử, không thay ngưỡng sau đo. Báo cả so sánh cùng fixture mới và lịch sử; nếu thiếu mốc 100 hoặc có điểm không đạt thì ghi rõ và không tự chốt A4. SQL conflict ≥80% rows/call, layout ≥90% calls/workflow; tải 100 checks100%, lỗi/dropped0, p95 từng endpoint ≤110% mốc cao nhất hai lượt baseline.
- AT-01–AT-06 và kết quả hồi quy/cạnh tranh phải đủ bằng chứng. A1 còn chờ chủ việc xác nhận; A4 không tự coi đã nghiệm thu. Các giới hạn storage/WAL/máy dùng chung và những việc còn mở được ghi cuối báo cáo.

## Kết quả

Gate F3 mới: 154 test PASS, 0 failure/error/skipped; baseline A1 dựng mới 128 test PASS. Đối chứng tập trung đã chạy đủ trước/sau; đang audit dấu vết. Full load chưa bắt đầu tại thời điểm chốt refinement. Sẽ điền source/JAR hash, gate mới, đối chứng F2, full baseline/current, SQL/DB, các tiêu chí PASS/FAIL, gói raw và mã audit sau khi hoàn tất.
