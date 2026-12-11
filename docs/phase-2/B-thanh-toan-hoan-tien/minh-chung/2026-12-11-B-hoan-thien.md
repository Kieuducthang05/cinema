# B · Kết quả hoàn thiện và kiểm thử ngày 11/12/2026

Bản gốc main `815a0e8`; thực hiện trong worktree riêng nhánh `codex/complete-phase2-b`. Không sửa thay đổi chưa commit ở thư mục ban đầu.

## Kiểm thử tự động

`mvn -B verify "-DforkCount=0" "-Dopenapi.output=docs/openapi.json"`: **224 PASS, 0 failures, 0 errors, 0 skipped**. Có 8 contract test SePay theo tài liệu chính thức và 1 integration test PostgreSQL/Redis thật. Tooling Python/Node trên Linux và Docker Compose config PASS. Chart trong tooling được bỏ qua vì thiếu matplotlib. OpenAPI giữ 32 operations; đã sửa mô tả xác thực webhook theo provider và chạy lại 5 contract test PASS ngày 12/12. Giữ thứ tự JSON cũ để tránh diff không cần thiết. Probe cũng PASS kiểm tra không in credential và chặn callback IP riêng tư.

## Redis

Cache hit dùng một SQL snapshot nhỏ để kiểm tra quyền sở hữu, booking/attempt/refund và phiên bản trạng thái trước khi dùng cache. Kiểm thử tái hiện client thứ hai ghi lại snapshot cũ sau webhook, hủy suất không qua PaymentService, hoàn tiền xong, TTL và Redis dừng; tất cả PASS. Redis vẫn tùy chọn và mặc định tắt.

## Tải k6

`python loadtest/b/run.py --vus 5 --duration 15s` chạy trên PostgreSQL/Redis dùng một lần và JAR vừa verify; **8/8 lượt PASS**. Mỗi lượt checks 100%, lỗi HTTP ngoài dự kiến 0%; mỗi booking có đúng một payment_attempt, hàng đợi refund đạt SUCCEEDED. Các container do harness tạo đã được dọn.

| Scenario | Redis | VU / thời gian | HTTP requests | p95 HTTP (ms) | p95 quan sát hoàn tiền (ms) |
| --- | --- | --- | ---: | ---: | ---: |
| payment_poll | Tắt | 5 / 15s | 3398 | 55.25 | — |
| payment_idempotency | Tắt | 5 / 15s | 3338 | 300.94 | — |
| webhook_ingest | Tắt | 5 / 15s | 8120 | 23.04 | — |
| refund_drain | Tắt | 5 / 15s | 673 | 34.71 | 294.80 |
| payment_poll | Bật | 5 / 15s | 3123 | 63.33 | — |
| payment_idempotency | Bật | 5 / 15s | 3562 | 249.15 | — |
| webhook_ingest | Bật | 5 / 15s | 7640 | 25.48 | — |
| refund_drain | Bật | 5 / 15s | 664 | 65.56 | 781.20 |

HTTP metrics bao gồm setup/teardown; số SQL là tập payment-related đã thu, có cả setup. Đây là một lượt smoke cho mỗi cấu hình, không phải năng lực tối đa hay so sánh thống kê. Polling Redis p95 cao hơn trong lượt đo này; không tuyên bố Redis làm hệ thống nhanh hơn. Các giá trị SQL/query hash và ràng buộc DB nằm trong [số liệu JSON](2026-12-11-B-hoan-thien-so-lieu.json). Log/summary đầy đủ chỉ lưu cục bộ dưới target/b-load, không đưa fixture chứa JWT vào Git.

## SePay và phần chưa hoàn tất

Đã sửa contract checkout form/Base64, host REST/Basic Auth riêng, khóa IPN độc lập, payload nested, dedup ổn định, số tiền nguyên và 404 giữ UNKNOWN. Đây là contract test với HTTP mock, chưa phải sandbox thật.

Người dùng xác nhận chưa có tài khoản sandbox. Probe cấu hình chỉ đọc báo thiếu merchant/API secret/IPN secret/public callback; thu/hoàn thật CHƯA CHẠY. Không có hợp đồng refund Payment Gateway được xác minh: bỏ endpoint refund tự đặt, trả FAILED/manual review, không báo hoàn thành giả. API refund VA và void thẻ không được coi là thay thế tương đương. Người dùng chọn giữ SePay, chờ xác minh hợp đồng refund; còn tài khoản sandbox và người duyệt nghiệm thu.

[Hợp đồng/checklist sandbox](../sandbox-va-nghiem-thu.md) · [Hướng dẫn chạy lại](../../../../loadtest/b/README.vi.md).
