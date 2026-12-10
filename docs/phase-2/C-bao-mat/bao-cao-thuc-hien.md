# Báo cáo thực hiện C · Chống lạm dụng và nâng bảo mật

**Cập nhật 10/12/2026: đã triển khai C1–C3, full verify 186 PASS, 0 FAIL/ERROR/SKIPPED.** Có 24 ca nghiệm thu C bật đầy đủ kiểm soát, 3 ca filter và 1 ca SMTP cục bộ. Trạng thái bàn giao: **Chờ nghiệm thu**; chưa có xác nhận của người duyệt.

| Trường | Giá trị |
| --- | --- |
| Người thực hiện/kiểm thử | Codex theo yêu cầu chủ dự án |
| Nhánh / HEAD gốc | phase2-a / `80546f4c9b5944530620f56d0764577bf56677ac` |
| Nguồn kiểm thử | Working tree chưa commit, có sửa đổi A4/F4 từ trước; checksum nguồn trong JSON |
| Môi trường | Windows 11, Temurin 21.0.12.1, Maven 3.9.11, Spring Boot 4.1.1, PostgreSQL 17.11 Testcontainers |
| Lệnh / kết thúc | mvn verify; 17:27:14 +07:00 ngày 10/12/2026; 2 phút 57 giây, exit 0 |
| Bằng chứng mới nhất | [Lần 02](minh-chung/2026-12-10-C-kiem-thu-lan-02.md), [JSON](minh-chung/2026-12-10-C-ket-qua-lan-02.json) |
| Hướng dẫn | [Cấu hình, API, profile và cách chạy](van-hanh-va-kiem-thu.md) |
| PR / commit bàn giao / người duyệt | Chưa tạo / chưa commit / chưa chỉ định |

## C1 · Rate limit đăng nhập và đặt vé

Đã triển khai cửa sổ trượt dùng PostgreSQL với khóa băm, kiểm tra nguyên tử các bucket email/IP/JWT, TTL và giới hạn số khóa. Login bị chặn trước BCrypt; forwarded header không đổi IP bucket. Vượt ngưỡng trả 429 RATE_LIMITED và Retry-After theo bucket chặn lâu nhất. Kho counter lỗi chặn request bằng 503. Ngưỡng mặc định đúng kế hoạch: login 5/email và 20/IP mỗi 5 phút; booking 10/khách và 60/IP mỗi phút; resend 3/giờ.

CT-01–CT-03 PASS: dưới/vượt/qua cửa sổ, chuẩn hóa email, IP dùng chung/độc lập, request cạnh tranh lượt cuối, bucket riêng, giới hạn dung lượng, kho dùng chung và lỗi kho. File chính: SecurityRateFilter, RequestLimiter và JdbcRequestLimiter. Chưa đo tải limiter hoặc chốt ngưỡng production theo lưu lượng thật.

## C2 · Hạn mức tạo Hold

Đã thêm hold_created trong V10, không có FK tới booking để giữ lượt sau bỏ/hết/hủy Hold. Kiểm tra 3 Hold/30 phút và ghi lượt trong cùng transaction tạo booking; khóa suất → account → booking. Lỗi tranh ghế/lỗi SQL rollback không tiêu lượt. Có dọn lịch sử ngoài cửa sổ. Vượt quota trả 429 HOLD_QUOTA_EXCEEDED và Retry-After. Quy tắc pha 1 về 8 ghế, 10 phút và một Hold hoạt động được giữ.

CT-04–CT-05 PASS: bỏ Hold vẫn tính quota, qua ranh giới tạo lại được, quota cạnh tranh lượt cuối, lỗi lưu và tranh ghế không để lại lượt. File chính: HoldSecurity, JpaBookingRepository và migration V10. Transaction hiện tại dựa trên booking pha 1/A4; khi B2 thay đổi vòng đời booking cần giữ hợp đồng nguyên tử và thứ tự khóa này.

## C3 · Xác minh email

Đã thêm email_verified_at, token hash một lần/hạn 30 phút và outbox mã hóa; đăng ký lưu account/token/mail cùng transaction. Worker gửi ngoài transaction, có lease/retry; adapter memory cho dev/test và SMTP cho môi trường thật. API verify/resend, xoay token cũ nguyên tử, lỗi token chung, resend tài khoản đã xác minh trả 202 không gửi mới. GET /api/me có emailVerifiedAt. Hold mới bị chặn 403 EMAIL_NOT_VERIFIED trước xác minh; DB quyết định trạng thái, JWT hiện tại dùng được sau xác minh.

CT-06–CT-08 PASS: luồng cùng JWT, token sai/hết hạn/dùng lại/cạnh tranh/rotated, resend, hash/encryption/log, retry/lease, nâng cấp V9 có dữ liệu lên V10 và quyền đọc/thanh toán/bỏ booking cũ. File chính: JdbcEmailVerification, VerificationOutbox, TokenCipher, VerificationMailConfig, AccountController/AccountRepository và gate booking. SMTP đã thử cục bộ; cần cấu hình nhà cung cấp và thử nhận mail thật tại môi trường triển khai.

## Nhật ký thực hiện

| Ngày | Mã | Việc đã làm | Bằng chứng | Việc tiếp theo |
| --- | --- | --- | --- | --- |
| 10/12/2026 | C1–C3, lần 01 | Trước triển khai: 60 hồi quy PASS, 5 nghiệm thu FAIL | [Lần 01](minh-chung/2026-12-10-C-kiem-thu-lan-01.md) | Kết quả lịch sử được giữ nguyên |
| 10/12/2026 | C1–C3, lần 02 | Triển khai, 24 ca C/3 filter/1 SMTP; full verify cuối 186 PASS | [Lần 02](minh-chung/2026-12-10-C-kiem-thu-lan-02.md) | Duyệt commit bàn giao, cấu hình SMTP/ingress và đánh giá tải khi deploy |

Đã cập nhật OpenAPI, profile production/benchmark, seed khách đã xác minh và hướng dẫn phát triển. [Theo dõi chung](../04-theo-doi-nghiem-thu.md) giữ trạng thái Chờ nghiệm thu. Chưa commit/push hoặc triển khai ra ngoài; chưa nghiệm thu A4, thanh toán thật B hoặc tải production trong lượt này.


## Bàn giao Git ngày 11/12/2026

[Biên bản tích hợp](minh-chung/2026-12-11-C-tich-hop.md): verify mới 189 test PASS, migration V12 giữ V10/V11 đã công bố và mail/token cũ; A/C tách commit, chuẩn bị merge main. C1–C3 vẫn chờ chủ việc nghiệm thu.
