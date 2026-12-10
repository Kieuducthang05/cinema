# C · Kiểm thử lần 01 ngày 10/12/2026

**Bản ghi trước triển khai, giữ để truy nguyên.** Mã/test hiện tại đã được hoàn thiện trong [lần 02](2026-12-10-C-kiem-thu-lan-02.md); bộ C hiện chạy trong verify mặc định, không cần cờ bật riêng. Các lệnh và kết quả bên dưới mô tả đúng trạng thái lần 01.

## Kết luận và môi trường

**Chưa đạt nghiệm thu C.** Bộ hồi quy bảo mật hiện có: **60 PASS**. Bộ nghiệm thu bổ sung: **5 FAIL, 0 ERROR**. Checkout có bảo mật nền tảng pha 1 nhưng chưa có triển khai C1–C3 theo [kế hoạch](../ke-hoach.md). Hồi quy PASS không xác nhận rate limit, quota hay xác minh email đã hoàn thành.

| Thuộc tính | Giá trị |
| --- | --- |
| Ngày / người chạy | 10/12/2026 / Codex theo yêu cầu chủ dự án |
| Nhánh / HEAD gốc | `phase2-a` / `80546f4c9b5944530620f56d0764577bf56677ac` |
| Nguồn thực tế | Working tree chưa commit, gồm thay đổi A4/F4 có sẵn; không phải HEAD sạch |
| Công cụ | Windows 11 amd64, Temurin 21.0.12.1, Maven 3.9.11, Spring Boot 4.1.1, Surefire 3.5.6, Testcontainers 2.0.5 |
| Database | PostgreSQL `postgres:17-alpine`, container riêng; Flyway V1–V9 tạo DB rỗng |
| Cấu hình | Profile `default`, ghép `src/test/resources/config/application.yml`; chưa có cấu hình ngưỡng C |
| API | MockMvc qua Spring context/security filter thật và PostgreSQL; chưa thử HTTP mạng/proxy thật |
| Hồi quy kết thúc | 16:35:56 giờ Bangkok, exit 0, 1 phút 49 giây |
| Nghiệm thu kết thúc | 16:37:35 giờ Bangkok, exit 1, 1 phút 20 giây |

SHA-256 của `src/main/java/vn/edu/uet/cinema/persistence/booking/JpaBookingRepository.java` khi chạy: `6afab1ffc8d78ec1c91e9286a4eccb2dbabc9cd1fdf6ada7016218f3200d979a`. File này đã có thay đổi A4 từ trước. Lượt kiểm thử chỉ thêm test và tài liệu, không sửa production.

## Cách chạy lại

Cần JDK 21, Maven và Docker Desktop hoạt động. Chạy từ thư mục gốc bằng PowerShell:

```powershell
# Hồi quy: kỳ vọng exit 0.
mvn '-Dtest=AccountServiceTest,AuthenticationApiTest,RegistrationPasswordLimitTest,BookingServiceTest,BookingApiTest,ApiExceptionHandlerTest,OpenApiContractTest,ArchitectureTest' test '-Dstyle.color=never'

# Nghiệm thu C: hiện tại exit 1 với 5 assertion FAIL.
mvn '-Dphase2.c.acceptance=true' '-Dtest=Phase2CSecurityAcceptanceTest' test '-Dstyle.color=never'

# Không bật cờ: 5 SKIPPED, exit 0.
mvn '-Dtest=Phase2CSecurityAcceptanceTest' test '-Dstyle.color=never'
```

Lần đầu thử `.\mvnw.cmd` bị lỗi `Cannot index into a null array` tại xử lý `Target[0]` của wrapper. Các kết quả sau đó dùng Maven 3.9.11 đã cài, không phải bản 3.9.16 khai báo trong wrapper. Docker trong sandbox bị từ chối named pipe; chạy lại kiểm thử ngoài sandbox kết nối được. Không sửa wrapper/cấu hình ứng dụng.

[Test mới](../../../../src/test/java/vn/edu/uet/cinema/api/Phase2CSecurityAcceptanceTest.java) chỉ chạy khi bật `phase2.c.acceptance=true`; bình thường cả 5 ca SKIPPED có chủ đích. Cần chạy riêng bộ này khi đánh giá C. Sau khi có C3, fixture quota phải xác minh email trước khi thử C2. Nếu chốt route/định dạng mã lỗi khác đề xuất, cập nhật test cùng hợp đồng API trước khi nghiệm thu.

## Hồi quy phần đang có

| Lớp test | PASS | Phạm vi |
| --- | ---: | --- |
| AccountServiceTest | 6 | Chuẩn hóa email, hash, trùng email, đăng nhập, seed/đổi mật khẩu admin, dummy hash cho email lạ |
| AuthenticationApiTest | 11 | JWT hợp lệ/sai/thiếu, phân quyền, lỗi login đồng nhất, validation/response không phản chiếu mật khẩu, OpenAPI |
| RegistrationPasswordLimitTest | 2 | Giới hạn mật khẩu theo byte/Unicode |
| BookingServiceTest | 21 | Hold 10 phút, 1–8 ghế, một Hold hoạt động, hết hạn, quyền sở hữu, thanh toán giả lập, bỏ Hold |
| BookingApiTest | 9 | HTTP booking, tranh ghế, CUSTOMER-only và booking người khác trả 404 |
| ApiExceptionHandlerTest | 4 | Ánh xạ lỗi API |
| OpenApiContractTest | 5 | Hợp đồng OpenAPI hiện tại |
| ArchitectureTest | 2 | Ranh giới kiến trúc |
| **Tổng** | **60** | **0 failure, 0 error, 0 skipped** |

Đây là bộ chọn lọc liên quan bảo mật/booking; **không chạy full verify**, không xác nhận toàn bộ persistence/hiệu năng A4. Test dummy hash xác nhận có gọi phép so sánh, không chứng minh thời gian thực thi hai đường login bằng nhau.

## Các phép thử C trực tiếp

| Ca JUnit | Thao tác | Mong đợi | Thực tế | Kết quả |
| --- | --- | --- | --- | --- |
| ct01SixthLoginForNormalizedEmailIsRateLimited | 5 lần login email lạ nhận 401; lần 6 cùng email viết hoa/IP 192.0.2.10 | 429, Retry-After, RATE_LIMITED | Lần 6 vẫn 401 | FAIL C1 |
| ct01TwentyFirstLoginFromSameIpIsRateLimited | 20 email lạ khác nhau cùng IP 192.0.2.11 nhận 401; lần 21 email mới | 429, Retry-After, RATE_LIMITED | Lần 21 vẫn 401 | FAIL C1 |
| ct04FourthHoldAfterThreeAbandonsExceedsQuota | Cùng khách/ghế: tạo/bỏ Hold 3 lần, tạo lần 4 ngay trong 30 phút | 429, HOLD_QUOTA_EXCEEDED | 3 lần đầu 201/204, lần 4 vẫn 201 | FAIL C2 |
| ct06UnverifiedCustomerCannotCreateHold | Đăng ký/login mới, không xác minh, tạo Hold hợp lệ | 403, EMAIL_NOT_VERIFIED | 201 | FAIL C3 |
| ct07InvalidVerificationTokenIsBadRequest | POST token sai tới /api/auth/email-verification | 400 theo đề xuất của test | 404 | FAIL C3 |

Assertion dừng tại status đầu tiên sai; **chưa đánh giá được** header, mã lỗi hoặc Content-Type của 429/403. IP là fixture MockMvc, không phải thử proxy. Với token sai, kế hoạch yêu cầu lỗi đồng nhất nhưng chưa chốt status; test dùng đề xuất 400. Bằng chứng hiện tại là route trả 404, không suy ra vòng đời token từ phép thử này.

## Đối chiếu CT-01–CT-08

| Ca | Trạng thái | Bằng chứng / phần còn thiếu |
| --- | --- | --- |
| CT-01 | FAIL phần đã chạy | Hai nhánh vượt ngưỡng sai; chưa thử login thành công dưới ngưỡng, phục hồi sau cửa sổ, TTL/số khóa hoặc limiter trước BCrypt |
| CT-02 | Chưa chạy | Chưa có limiter booking; cần thử JWT/IP, chung IP, khách độc lập và forwarded header giả |
| CT-03 | Chưa chạy | Chưa có counter/resend; cần cạnh tranh lượt cuối, bucket riêng và Retry-After nhiều giới hạn |
| CT-04 | FAIL phần đã chạy | Lần 4 vẫn tạo Hold; chưa thử qua ranh giới cửa sổ/Retry-After |
| CT-05 | Chưa chạy | Chưa có lịch sử quota; cần thử lượt cuối cạnh tranh và rollback bằng PostgreSQL. Một Hold hoạt động chỉ được hồi quy riêng |
| CT-06 | FAIL phần đã chạy | Chưa xác minh vẫn giữ ghế; chưa thử mail giả lập, cùng JWT sau xác minh và GET /api/me |
| CT-07 | FAIL kiểm tra route; phần còn lại chưa chạy | Route trả 404; chưa thử hết hạn/dùng lại/token cạnh tranh/resend/thu hồi token cũ/log token |
| CT-08 | Chưa chạy | Chưa có migration/trạng thái email; chưa thử dữ liệu pha 1 và quyền xử lý booking cũ |

Rà `src/main`: không có RATE_LIMITED, HOLD_QUOTA_EXCEEDED, EMAIL_NOT_VERIFIED, Retry-After, email_verified_at hoặc luồng quota/verification. AccountController chỉ có register/login/me; DTO chưa có trạng thái xác minh; V1–V9 chưa có token/lịch sử quota. BookingService.book và JpaBookingRepository.insert chưa kiểm tra xác minh/lưu quota. Đây là bằng chứng rà nguồn, không tính thành ca chạy PASS.

## Bằng chứng và việc tiếp theo

[JSON đã lọc](2026-12-10-C-ket-qua-lan-01.json) giữ tên test, số ca, thời gian và assertion từ Surefire; không sao chép JWT, mật khẩu, request/response hoặc system-out. Log thô ở `target/c-security-baseline.log` (wrapper lỗi), `target/c-security-baseline-maven.log`, `target/c-security-acceptance.log`, `target/c-security-opt-in-check.log`. XML ở `target/surefire-reports/`; lượt chạy sau ghi đè XML cùng lớp, nên lỗi nghiệm thu được trích từ summary log của lượt bật cờ vào JSON trước khi bàn giao. `target/` bị gitignore, có thể bị xóa khi clean; JSON là bằng chứng lưu trong repo.

Tiếp theo: triển khai C1/hợp đồng 429; migration/quota C2 trong transaction; token/mail adapter/gate C3. Bổ sung fixture đã xác minh, đồng hồ điều khiển, ca cạnh tranh/cửa sổ/dữ liệu pha 1 để chạy đủ CT-01–CT-08, rồi full verify trên commit bàn giao. Chưa chỉ định người nhận sửa/người duyệt nghiệm thu trong lượt này.
