# A4-F2 · Protocol phân rã thời gian chờ tại tải 100

Đang thực hiện ngày 02/12/2026 trên phase2-a. F1 chưa đạt điều kiện đóng; A4 giữ Cần sửa.

## Protocol chốt trước phép đo chính

- JAR giữ nguyên SHA-256 `9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9`, mã ứng dụng `9732c4b33912fd831299433b6f3ca03d8dec18fe`; không sửa production/pool/SQL để làm F3.
- Tập trung contention (đường 409/INSERT thất bại) và book (201/200/commit). Hai mode theo thứ tự control rồi profile, mỗi mode hai lượt; mỗi scenario warm-up 50 workflow/s trong 60s rồi đo cố định 100/60s. Không có sweep quá tải trước đó. Browse/race không nằm trong protocol tập trung này.
- Cùng fixture chẩn đoán: từ snapshot F1, chỉ starts_at/ends_at 4.500 showtime dịch +24 giờ, UUID/giá/dữ liệu khác giữ nguyên. Snapshot mới SHA-256 `8ae0dabab577797cf7b0ee7aa373bf367bc334ba3e9bdbf990fdd59502afb3bb`. Dùng để đối chiếu hai mode F2; không thay baseline nghiệm thu A1/F1.
- Java 21, ActiveProcessorCount=4, CPU 0–3, heap 512–1536 MB, Hikari 10; PG17.11 2CPU/1536MB; k6 v2.3.0 CPU4–5, cache PT10M/256. App/DB phục hồi fixture trước mỗi lượt.
- Cả hai mode giữ telemetry chuẩn, thêm Hikari usage/idle/max/timeout, monitor JDBC PG 20Hz trên CPU6 với timestamp client trước/sau và server. Control không agent/JFR; profile có agent + JFR. Không native CPU/RAM sampler.
- Gắn request ID/endpoint/status và span Acquire, Usage, SQL, Commit, Rollback; ghi SQLSTATE kể cả lỗi, backend PID để ghép wait_event/blocker; JFR SocketRead/Park/Monitor và sample stack đồng bộ UTC. Dùng header chẩn đoán ở cả hai mode để loại setup khỏi request span.
- Kiểm tra công cụ riêng: calibration có acquire chờ có chủ đích, duplicate INSERT 23505, rollback/commit, PG transactionid với blocker. Bộ đo phải chứng minh coverage và sai số đồng hồ; giữ mọi kết quả, không chỉ ca chậm.
- Sau chạy: chấm lại summary bằng report.py, kiểm tra DB book/tranh ghế, phân rã cùng request (Usage chồng lấp SQL/transaction), so mode để thấy overhead; không cộng p95 thành tổng. Nếu không tái hiện được hoặc chưa tách được nguyên nhân cuối, ghi rõ phần còn mở, không suy đoán.

## Đầu ra

Sẽ bổ sung số liệu, bảng Hikari/JDBC/PG/JFR, ca tái hiện, tác động p95 và kết luận F2. Gate 148 test là kết quả A4 kế thừa cùng JAR; không chạy lại/build ứng dụng trong task chẩn đoán này. Công cụ ở [loadtest/f2](../../../../loadtest/f2/README.vi.md).
