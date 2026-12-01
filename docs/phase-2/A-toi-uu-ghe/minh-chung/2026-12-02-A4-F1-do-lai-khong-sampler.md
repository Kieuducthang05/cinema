# A4-F1 · Đo lại đầy đủ khi tắt native sampler và JFR

Đang thực hiện ngày 02/12/2026 trên phase2-a theo yêu cầu chủ việc A/C. Kết quả A4 trước vẫn được giữ; A4 hiện Cần sửa và chưa có kết luận mới cho F1.

## Protocol chốt trước khi chạy

- Giữ đúng JAR A4 trước: SHA-256 9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9, mã ứng dụng 9732c4b33912fd831299433b6f3ca03d8dec18fe, production giống A3 819aea9.
- Giữ snapshot đầu vào A1: SHA-256 d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77, cùng UUID và số lượng dữ liệu đầu lượt.
- Hai lượt browse/contention/race/book, mỗi scenario warm-up 50 workflow/giây trong 60 giây. Đo từ 50, tăng gấp đôi đến trần 800 hoặc dừng theo tiêu chí runner; giữ cả mức giữa, warm-up và step quá tải.
- Java 21, affinity CPU 0–3, ActiveProcessorCount=4, heap 512–1536 MB, Hikari 10; PostgreSQL 17.11 quota 2 CPU/1536 MB; k6 v2.3.0 affinity CPU 4–5.
- Không khởi động native resource sampler, không bật JFR hoặc tùy chọn JVM ghi profiler. Telemetry chuẩn, endpoint tags, pg_stat_statements và kiểm tra DB sau tải giữ nguyên.
- Giữ nguyên mục tiêu SQL và p95 của A1. Tải 100 phải đạt step (p95 HTTP ≤200 ms), checks 100%, lỗi ngoài kỳ vọng/dropped bằng 0; từng endpoint ≤110% mốc cao nhất hai lượt A1. SQL conflict giảm ≥80% rows/call; SQL layout giảm ≥90% calls/workflow.
- So với A4 trước ở cùng tải và cùng endpoint, báo cáo từng lượt. Do bộ chạy tăng tải thích ứng, nếu mức dừng thay đổi thì lịch sử tải trước scenario sau có thể khác; hai bộ không đủ để quy riêng mọi chênh lệch cho native sampler.

## Bằng chứng cần điền

Chưa có kết quả đo F1. Sẽ bổ sung metadata, checksum, bảng trước/sau, p95/throughput, SQL và DB, script audit và bộ dữ liệu thô sau khi runner kết thúc. Gate 148 test PASS của cùng JAR được kế thừa từ A4; F1 không sửa mã production hay dựng lại JAR.
