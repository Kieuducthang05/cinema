# C · Cấu hình, vận hành và kiểm thử

## Phạm vi triển khai

C1 dùng PostgreSQL làm kho bộ đếm chung cho các instance. C2 ghi lịch sử Hold cùng transaction tạo booking. C3 ghi token và outbox cùng transaction đăng ký, rồi gửi email ngoài transaction. Giữ nguyên migration đã công bố `V10__create_hold_history.sql` và `V11__add_email_verification.sql`; bổ sung `V12__harden_security_and_migrate_verification_outbox.sql`. Không sửa checksum V1–V11.

## Giới hạn và phản hồi

| Cấu hình Spring | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `app.security.rate.enabled` | true | Bật rate limit API |
| `app.security.rate.login-email` | 5 | Yêu cầu login / email chuẩn hóa |
| `app.security.rate.login-ip` | 20 | Yêu cầu login / IP |
| `app.security.rate.login-window` | PT5M | Cửa sổ trượt login |
| `app.security.rate.booking-account` | 10 | Yêu cầu POST booking / tài khoản |
| `app.security.rate.booking-ip` | 60 | Yêu cầu POST booking / IP |
| `app.security.rate.booking-window` | PT1M | Cửa sổ trượt booking |
| `app.security.rate.resend-account` | 3 | Yêu cầu resend / tài khoản |
| `app.security.rate.resend-window` | PT1H | Cửa sổ trượt resend |
| `app.security.rate.maximum-keys` | 100000 | Số bucket tối đa |
| `app.security.rate.cleanup-ms` | 30000 | Khoảng nghỉ giữa hai lần dọn bucket hết hạn (ms) |
| `app.security.hold.quota-enabled` | true | Bật quota Hold thành công |
| `app.security.hold.limit` | 3 | Hold thành công / tài khoản |
| `app.security.hold.window` | PT30M | Cửa sổ trượt quota |
| `app.security.hold.verification-required` | true | Bắt buộc email đã xác minh khi tạo Hold mới |
| `app.security.hold.cleanup-ms` | 60000 | Chu kỳ dọn lịch sử quota hết cửa sổ |
| `app.email.delivery` | memory | `memory` cho dev/test; `smtp` để gửi thật |
| `app.email.token-ttl` | PT30M | Thời hạn token một lần |
| `app.email.worker-enabled` | true | Bật worker gửi mail |
| `app.email.poll-ms` | 5000 | Chu kỳ lấy email đang chờ |
| `app.email.from` | no-reply@cinema.local | Địa chỉ gửi |
| `app.email.outbox-key` | Khóa suy ra từ app.jwt.secret | Khóa mã hóa outbox, tối thiểu 32 byte; production yêu cầu EMAIL_OUTBOX_KEY riêng |

Ví dụ biến môi trường tương ứng: `APP_SECURITY_RATE_LOGIN_EMAIL=5`, `APP_SECURITY_HOLD_LIMIT=3`, `APP_EMAIL_DELIVERY=smtp` theo cơ chế cấu hình Spring. Các instance dùng cùng DB, cùng cửa sổ/ngưỡng và đồng hồ UTC đồng bộ. Khi đổi tăng cửa sổ quota, dữ liệu đã dọn trước đó không thể khôi phục: cần triển khai thay đổi retention trước và chờ đủ cửa sổ mới.

Bucket dùng khóa SHA-256 thay email/IP thô. Kiểm tra tất cả bucket của một request trong một transaction với advisory lock theo từng khóa, lấy theo thứ tự cố định. Nếu vượt một bucket thì không tăng các bucket còn lại. Retry-After lấy thời gian tối đa cần đợi trong các bucket đang chặn. Cửa sổ loại lượt có timestamp bằng đúng `now - window`. Khi đầy giới hạn số khóa, trả 429 với Retry-After 1 giây, giữ bucket đang hoạt động; sau TTL có thể nhận khóa mới. Đây là hành vi bảo toàn hạn mức, không cam kết luôn có chỗ sau một giây.

V16 khởi tạo bộ đếm `api_rate_capacity` từ dữ liệu cũ. Trigger cập nhật bộ đếm theo số dòng thêm hoặc xóa trong cùng transaction. Mỗi lần dọn định kỳ xử lý tối đa 5.000 khóa hết hạn. Khi vượt sức chứa, request thử thu hồi tối đa 256 khóa hết hạn chưa bị khóa trước khi từ chối. Dừng các instance cũ trước khi chạy Flyway V16 và khởi động đồng bộ bản mới vì hai phiên bản sử dụng cách khóa khác nhau.

Login được kiểm tra trước BCrypt, kể cả JSON lỗi vẫn tính IP. Body login tối đa 8 KiB; quá mức trả 400 chung. Booking chỉ tính rate limit khi JWT CUSTOMER hợp lệ; request tạo booking thất bại vẫn tính lượt API. Đọc/bỏ/thanh toán booking không dùng bucket tạo Hold. Địa chỉ IP lấy từ kết nối; ứng dụng đặt `server.forward-headers-strategy=none` và bỏ qua X-Forwarded-For. Sau reverse proxy, bucket IP sẽ là IP proxy nếu connector không được cấu hình lấy IP thực một cách tin cậy; cần kiểm tra mô hình ingress trước khi chọn ngưỡng dùng chung mạng.

```json
{"type":"about:blank","title":"Too Many Requests","status":429,"detail":"Request limit exceeded; try again later","code":"RATE_LIMITED"}
```

Header `Retry-After` là số giây dương. Quota Hold dùng cùng cấu trúc với code `HOLD_QUOTA_EXCEEDED`. Chưa xác minh email trả 403 `EMAIL_NOT_VERIFIED`. Kho counter lỗi trả 503 `SECURITY_STORE_UNAVAILABLE` và chặn request; không cho request vượt qua khi DB lỗi. Không có chế độ counter trong RAM cho production.

Quota khóa theo thứ tự suất → account → booking. Kiểm tra xác minh và lịch sử, ghi booking/ghế rồi ghi `hold_created` trong cùng transaction. Lịch sử không có FK tới booking để việc bỏ/hết Hold hoặc hủy suất không xóa lượt thành công. Request rollback không để lại quota; dọn lịch sử chỉ xóa lượt ngoài cửa sổ cấu hình. Một Hold 10 phút, tối đa 8 ghế và một Hold đang hoạt động tiếp tục áp dụng.

## Luồng email và tài khoản cũ

1. `POST /api/auth/register` vẫn trả 201; account mặc định chưa xác minh, token/outbox được lưu cùng commit.
2. Login vẫn được phép. `GET /api/me` có `emailVerifiedAt` nullable và giữ `emailVerified` boolean để client cũ tiếp tục đọc trạng thái.
3. `POST /api/auth/email-verification` nhận `{"token":"..."}`. Thành công trả 204; token sai/hết hạn/đã dùng/đã bị thay thế cùng trả 400 `INVALID_VERIFICATION_TOKEN` với thông báo chung.
4. `POST /api/me/email-verification/resend` yêu cầu JWT CUSTOMER, trả 202. Token cũ bị thay thế nguyên tử; tài khoản đã xác minh vẫn nhận 202 nhưng không tạo email. Mọi request resend vẫn chịu hạn mức.
5. Sau xác minh, JWT hiện có dùng được để tạo Hold. DB là nguồn trạng thái xác minh, không lấy từ claim cũ trong JWT.

Token dùng 32 byte SecureRandom, bảng verification chỉ lưu SHA-256. Outbox lưu token mã hóa AES-GCM, xóa sau gửi thành công, sau xác minh hoặc hết hạn. Worker claim lease 120 giây, gửi ngoài transaction; lỗi gửi giữ công việc và thử lại sau 60 giây, tối đa đến hạn token. Worker dừng sau claim có thể được nhận lại khi lease hết. Delivery là at-least-once: mail có thể lặp nếu worker dừng sau SMTP nhưng trước xóa outbox; token vẫn chỉ dùng được một lần. Mail cũ đang gửi khi resend/verify xảy ra có thể tới muộn nhưng token cũ đã mất hiệu lực.

Dev/test dùng `MemoryMailSender`, hộp thư tối đa 1000 người nhận, không có HTTP endpoint hoặc log để đọc token. Test đọc qua adapter trong tiến trình. Mode này không gửi ra hộp thư thật. SMTP timeout mỗi thao tác là 10 giây. Production dùng profile `production`, yêu cầu SMTP_HOST và EMAIL_OUTBOX_KEY:

```powershell
$env:SPRING_PROFILES_ACTIVE='production'
$env:SMTP_HOST='smtp.example.com'
$env:SMTP_PORT='587'
$env:SMTP_AUTH='true'
$env:SMTP_STARTTLS='true'
# Đặt SMTP_USERNAME, SMTP_PASSWORD, EMAIL_OUTBOX_KEY và các secret DB/JWT qua kho cấu hình của môi trường.
mvn spring-boot:run
```

Khóa outbox phải giống nhau giữa các instance và giữ ổn định khi còn công việc. Đổi khóa khiến email cũ không giải mã được; dùng resend để tạo token/outbox mới bằng khóa mới. Không log mật khẩu/token hoặc bật mail debug ở môi trường thật.

Migration không tự xác minh tài khoản pha 1. Khách cũ cần xác minh trước Hold mới, vẫn có thể xem/bỏ/thanh toán booking cũ theo quyền và trạng thái. Trên main đã tích hợp phần B, endpoint thanh toán tạo hoặc dùng lại lần thanh toán qua cổng. Mặc định dùng cổng fake. [Kết quả kiểm thử tích hợp](../2026-12-11-ABC-tich-hop.md)

## Profile, seed và kiểm thử

- Mặc định/sandbox: các kiểm soát C bật theo ngưỡng trên. Dùng `production` khi cần SMTP thật.
- `benchmark`: tắt rate limit và quota cho phép đo riêng A, vẫn yêu cầu xác minh email. Ghi rõ profile này trong mọi kết quả tải; không dùng để nghiệm thu C.
- `loadtest/seed.sql` sau V12 tạo khách đã xác minh. Không dùng bản seed mới trên schema V9. Khi tái hiện baseline cũ, dùng seed và JAR đúng commit baseline.
- Cấu hình chung của test cũ tắt limiter/quota/gate để giữ các kịch bản hồi quy pha 1. `Phase2CSecurityAcceptanceTest` luôn chạy trong verify và bật đủ cả ba kiểm soát bằng properties riêng; không còn cờ bật riêng của lần kiểm thử 01.

```powershell
mvn '-Dtest=Phase2CSecurityAcceptanceTest,SecurityRateFilterTest,VerificationMailConfigTest,OpenApiContractTest,ArchitectureTest' test
mvn verify
```

Bộ C dùng PostgreSQL thật và đồng hồ điều khiển được. Có kiểm thử chia sẻ counter giữa hai adapter dùng cùng DB, cạnh tranh request/quota/token, rollback, ranh giới cửa sổ, mail retry, SMTP cục bộ và nâng cấp schema V9 có dữ liệu lên V12, cùng hai ca nâng cấp V11 giữ token/outbox với khóa cũ suy từ JWT hoặc khóa Base64 riêng. Xem kết quả thực tế trong [báo cáo thực hiện](bao-cao-thuc-hien.md); không suy ra PASS từ danh sách ca.

Các tài khoản dùng chung IP vẫn phải chờ nhau ở bucket IP. Tạo nhiều khóa mới có thể gây tranh chấp hàng đếm sức chứa. Xem [kết quả kiểm thử tích hợp](../2026-12-16-ABC-toi-uu.md). Cần phép đo riêng trước khi chốt ngưỡng triển khai. SMTP cục bộ kiểm tra adapter, không thay thế việc xác nhận cấu hình nhà cung cấp và khả năng nhận email thật của môi trường deploy.

## Nâng cấp nhánh C đã công bố lên V12

Trước khi chạy bản mới, dừng các app/worker bản cũ theo quy trình triển khai, sao lưu DB và giữ các khóa hiện có. Chạy migration bình thường; không dùng Flyway repair để thay checksum V10/V11 và không xóa lịch sử Hold. V10 có backfill booking cũ; V12 giữ các lượt này, nên Hold pha 1 còn trong cửa sổ vẫn được tính quota.

V12 đổi biểu diễn SHA-256 từ bytea sang hex và đổi consumed_at thành used_at, giữ nguyên hạn dùng và trạng thái đã dùng. Token cũ chưa hết hạn vẫn xác minh được. Outbox cũ được chuyển sang verification_outbox, giữ delivery ID, ciphertext, thời hạn, attempts, backoff và lease; worker nhận diện payload legacy:v1 và dùng delivery ID làm AES-GCM associated data như bản cũ.

Nếu trước đây dùng EMAIL_VERIFICATION_OUTBOX_KEY, tiếp tục cấp cùng khóa Base64 32 byte đó khi còn mail cũ; cũng có thể dùng app.email.legacy-outbox-key. Nếu trước đây để mặc định, giữ JWT_SECRET cũ để worker suy đúng khóa cũ. EMAIL_OUTBOX_KEY là khóa riêng của payload mới và có thể khác khóa cũ. Không thay các khóa liên quan khi còn hàng đợi chưa gửi xong.

Profile dev-mail cũ vẫn chọn SMTP localhost:1025. Bản hardened giữ route xác minh/resend, trả 202 cho resend qua outbox; các báo cáo nhánh C trước đây ghi 204 là lịch sử. Memory delivery chỉ dùng dev/test, production dùng profile production cùng SMTP thật. Phép đo F5 A+C schema V10 là snapshot trước lần tích hợp Git; V12 là mốc của nhánh C. Bản ghép A/B/C trên main chạy đến V13.
