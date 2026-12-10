# C · Thực hiện và kiểm thử sau sửa ngày 10/12/2026

## Kết quả và phiên bản

Đã triển khai C1–C3 trong working tree trên nhánh `phase2-a`, HEAD gốc `80546f4c9b5944530620f56d0764577bf56677ac`. Chưa commit/push. Working tree có sửa đổi A4/F4 từ trước; không coi kết quả này là kết quả của HEAD sạch. Lượt này giữ nguyên các thay đổi có sẵn ở A4, chỉ gắn thêm bảo mật vào transaction tạo Hold và cập nhật test constructor tương ứng.

**Full verify cuối: 186 PASS, 0 FAIL/ERROR/SKIPPED, exit 0; 2 phút 57 giây, kết thúc 17:27:14 +07:00 ngày 10/12/2026.**

Kết quả cuối được ghi trong [JSON đã lọc](2026-12-10-C-ket-qua-lan-02.json). [Lần 01](2026-12-10-C-kiem-thu-lan-01.md) vẫn giữ 5 FAIL trước khi có triển khai; không thay số liệu cũ bằng kết quả mới. [Hướng dẫn vận hành](../van-hanh-va-kiem-thu.md) mô tả toàn bộ cấu hình, API, profile và hành vi lỗi.

## Thay đổi đã thực hiện

| Mục | Thay đổi thực tế |
| --- | --- |
| C1 | Sliding window dùng PostgreSQL, khóa băm và thao tác nhiều bucket nguyên tử; login trước BCrypt; booking theo JWT CUSTOMER/IP; resend riêng; 429/Retry-After; giới hạn số bucket, TTL; DB lỗi chặn request bằng 503 |
| C2 | `hold_created` độc lập với xóa booking; khóa suất → account → booking; kiểm tra quota và ghi lịch sử cùng transaction; rollback không tiêu lượt; dọn lịch sử ngoài cửa sổ |
| C3 | email_verified_at nullable; token 32 byte ngẫu nhiên, chỉ lưu hash; rotate/consume nguyên tử; outbox mã hóa AES-GCM; worker lease/retry; adapter memory và SMTP; API verify/resend; gate đọc DB và GET /api/me bổ sung trạng thái |
| Tích hợp | V10 mới, dependency mail, OpenAPI 30 operation và lỗi bảo mật, seed khách đã xác minh; production SMTP và benchmark tắt rate/quota được cấu hình rõ |

File chính: `api/SecurityRateFilter.java`, `business/security/`, `persistence/security/`, `config/VerificationMailConfig.java`, `persistence/booking/JpaBookingRepository.java`, các controller account/booking và `db/migration/V10__security_limits_and_email_verification.sql`. Business layer vẫn chỉ phụ thuộc JDK; các thao tác JDBC/SMTP nằm ngoài business.

## Môi trường và cách chạy

Windows 11 amd64, Eclipse Temurin 21.0.12.1, Maven 3.9.11, Spring Boot 4.1.1, Surefire 3.5.6, PostgreSQL 17.11 qua image `postgres:17-alpine`, Testcontainers 2.0.5. Docker Desktop dùng container DB riêng cho test; SMTP test dùng ServerSocket loopback, không gửi email ra ngoài.

```powershell
# Từ thư mục gốc, cần Docker hoạt động.
mvn '-Dtest=Phase2CSecurityAcceptanceTest,SecurityRateFilterTest,VerificationMailConfigTest,OpenApiContractTest,ArchitectureTest' test
mvn verify '-Dstyle.color=never'
```

Không còn phải bật `phase2.c.acceptance`; C được chạy trong verify thông thường. Test cũ dùng cấu hình tắt các kiểm soát C mới để giữ fixture/ý nghĩa pha 1. Riêng `Phase2CSecurityAcceptanceTest` bật limiter, quota và yêu cầu xác minh; dùng đồng hồ Primary kiểm soát được và DB thật. Không bỏ qua ca C để làm xanh build.

## Đối chiếu CT-01–CT-08

| Ca | Kiểm chứng đã chạy | Kết quả |
| --- | --- | --- |
| CT-01 | Login lần 6/email chuẩn hóa và 21/IP trả 429; login hoạt động đúng ranh giới cửa sổ; Retry-After chờ mọi bucket đang chặn; lỗi login cũ vẫn đồng nhất | PASS |
| CT-02 | Giới hạn booking 10/khách, 60/IP qua nhiều account; khách/IP độc lập vẫn qua; X-Forwarded-For giả không đổi bucket; qua cửa sổ vẫn giữ lỗi nghiệp vụ 409 khi còn Hold | PASS |
| CT-03 | 8 request đồng thời vào một lượt còn lại chỉ 1 qua; bucket login/booking/resend độc lập; hai adapter dùng chung DB thấy cùng counter; đầy khóa không đuổi bucket hoạt động, TTL giải phóng; kiểm tra filter trước controller và kho lỗi 503 | PASS |
| CT-04 | Tạo/bỏ 3 Hold, lần 4 nhận HOLD_QUOTA_EXCEEDED/Retry-After 1800; lịch sử còn sau xóa booking; đúng ranh giới 30 phút tạo được Hold mới | PASS |
| CT-05 | Tranh ghế không tiêu quota; lỗi SQL sau tạo booking rollback cả booking/lịch sử; request đồng thời ở lượt quota cuối chỉ một Hold, tổng lịch sử đúng 3 và chỉ một PENDING | PASS |
| CT-06 | Khách mới bị chặn 403, xác minh thành công 204 rồi dùng cùng JWT đặt được; GET /api/me thay đổi emailVerifiedAt | PASS |
| CT-07 | Token sai/hết hạn/rotated trả lỗi chung; dùng lại bị từ chối; hai consumer chỉ một thắng; resend 3/giờ, phục hồi sau cửa sổ, tài khoản verified nhận 202 không tạo mail; hash/encryption; retry sau lỗi và lease; không ghi token thô vào output | PASS |
| CT-08 | Migrate schema V9 có account/booking lên V10 giữ dữ liệu, email mặc định chưa xác minh; giả lập khách cũ unverified bị chặn Hold mới nhưng vẫn đọc/thanh toán/bỏ Hold cũ | PASS |

C có 24 ca trong `Phase2CSecurityAcceptanceTest`, thêm 3 ca `SecurityRateFilterTest` và 1 ca `VerificationMailConfigTest`. Các ca cũ về JWT, phân quyền, quyền sở hữu và lỗi an toàn vẫn được hồi quy. OpenAPI contract và ArchitectureTest nằm trong full verify.

## Nhật ký kiểm thử và sửa lỗi

1. Lượt focused đầu: 26 ca, 2 FAIL. Fixture đã login một lần khi tạo khách nên phép thử login đếm thiếu lượt khởi tạo; thanh toán dùng Instant.now thay vì Clock test, khiến Hold bị xem là hết hạn. Đã sửa fixture và thống nhất Clock trong BookingController, không đổi ngưỡng nghiệm thu.
2. Full verify lần đầu sau sửa: 184 PASS, 0 FAIL/ERROR/SKIPPED; kết thúc 17:23:38 +07:00, 3 phút 39 giây.
3. Bổ sung kiểm tra token không ra log và quyền bỏ Hold cũ; thêm kiểm tra lease vào kịch bản retry, chạy full verify cuối. Kết quả cuối 186 PASS, không lỗi/không bỏ qua; 2 phút 57 giây, kết thúc 17:27:14 +07:00.

Log lần đầu ở `target/c-implementation-focused.log`; full đầu ở `target/c-implementation-verify.log`; full cuối ở `target/c-implementation-verify-final.log`; Surefire XML ở `target/surefire-reports/`. JSON lưu tên ca, trạng thái, thời gian, checksum nguồn/log; không sao chép system-out, mật khẩu, token hoặc nội dung mail. XML bị ghi đè khi chạy lại, JSON là bằng chứng giữ trong repo.

## Giới hạn của kết luận

Đã kiểm chứng logic và tích hợp cục bộ bằng PostgreSQL thật/MockMvc/SMTP loopback; chưa thử tài khoản SMTP của nhà cung cấp hoặc triển khai nhiều tiến trình thật. Phép thử hai adapter xác nhận counter cùng DB, không thay thế phép đo tải nhiều instance. Chưa đo chi phí advisory lock chung hoặc xác nhận ngưỡng phù hợp lưu lượng production, và chưa nghiệm thu lại A4/hiệu năng tích hợp. Thanh toán thật phần B vẫn ngoài phạm vi.

Người vận hành cần cấu hình SMTP và khóa outbox cho profile production, kiểm tra IP thực sau ingress và thử nhận email trên môi trường deploy. Trạng thái C1–C3 là **Chờ nghiệm thu** để người duyệt xác nhận working tree/commit bàn giao; không tự ghi xác nhận của người duyệt.
