# Kiểm thử lại B và tích hợp A/B/C ngày 11/12/2026

## Nguồn tích hợp

- A: `origin/phase2-a` tại `44d86f1`.
- B: `origin/phase2-b` tại `9d9b011`.
- C: `origin/phase2-c` tại `42b64fa`.
- `main` trước tích hợp: `492adcd`, đã chứa A/C. Fetch lại origin trước khi làm.
- Thực hiện trong worktree riêng; giữ nguyên thay đổi chưa commit ở thư mục làm việc ban đầu.

## Test riêng nhánh B

`mvn -B clean verify "-DforkCount=0"`: **156 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.
Windows, Java 21.0.12.1, Docker 28.0.4, PostgreSQL 17 qua Testcontainers. Payment provider fake, Redis và payment workers tắt trong test.

## Test bản ghép A/B/C

`mvn -B clean verify "-DforkCount=0" "-Dopenapi.output=docs/openapi.json"`: **218 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

- Giữ tối ưu đọc/kiểm tra ghế theo tập ID của A, kiểm tra bảo mật/quota và ghi lịch sử Hold của C trong cùng transaction với booking/chiếm ghế của B.
- Giữ nguyên migration đã công bố V1–V12 trên main, chuyển migration thanh toán B sang `V13__add_payment_and_booking_history.sql`.
- Test nâng cấp dữ liệu pha 1 và dữ liệu/token/outbox C đã công bố đều chạy đến V13.
- Cập nhật các kỳ vọng cũ: checkout tạo mới trả 201; booking hết hạn/hủy còn lịch sử EXPIRED/CANCELLED.
- Thêm `integratedVerifiedHoldCheckoutWebhookCancellationAndRefundPreserveQuotaHistory`: bật rate limit, quota và xác minh email; giữ ghế, checkout, webhook lặp, ghế SOLD, hủy suất, hoàn tiền chạy hai lần; chỉ một yêu cầu hoàn, nhả ghế, giữ booking_item và hold_created.
- OpenAPI được xuất lại từ ứng dụng test, 32 operations, gồm thanh toán và API xác minh email.
- `docker compose --env-file .env.example config --quiet`: PASS.
- `python3 loadtest/test_loadtest.py` trong Linux image `cinema-publish-ci:20261211`: PASS, phần chart được script bỏ qua vì không có matplotlib. Các dòng FAIL SQL là fixture âm có chủ đích và suite kết thúc PASS.
- `git diff --check`: PASS.

[Bảng số liệu theo từng test class](2026-12-11-ABC-ket-qua-test.json). Log đầy đủ và XML cục bộ nằm trong `target/` của worktree tích hợp.

## Giới hạn nghiệm thu

Kết quả trên xác nhận kiểm thử tự động và tích hợp mã. Chưa chạy thu/hoàn trên SePay sandbox thật, SMTP thật hoặc tải k6 thanh toán mới; không thay thế xác nhận nghiệm thu của chủ việc.

V13 dành cho đường nâng cấp main/A/C đã công bố. CSDL từng chạy riêng migration thanh toán V10 của nhánh B cần kế hoạch chuyển đổi riêng; không tự sửa Flyway history hoặc áp dụng V13 trực tiếp trên CSDL đó.

Các báo cáo A/C trước đây và bằng chứng B ngày 08/12 được giữ làm lịch sử; số liệu hiện tại là 156 cho B và 218 cho bản ghép.
