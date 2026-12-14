# Chạy Cinema với SePay API v2 Sandbox

Cinema, PostgreSQL, Mailpit và SePay CLI chạy trên máy. Chỉ cần kết nối ra Internet để gọi API v2 và nhận sự kiện từ Sandbox. Không cần máy chủ công khai, tunnel hoặc quyền Live. Đây là backend, có thể thử bằng HTTP hoặc [Swagger UI](http://localhost:8080/swagger-ui.html).

## Khởi động lại trên máy đã cấu hình

Từ thư mục gốc, chạy từng lệnh ở một cửa sổ Terminal riêng. Mỗi tiến trình chỉ cần một bản.

```bash
./scripts/run-local.sh
```

```bash
./scripts/sepay-listen.sh
```

Kiểm tra [trạng thái dịch vụ](http://localhost:8080/actuator/health). Dòng `Listening for sandbox events` xác nhận CLI đang chuyển tiếp webhook tới `http://127.0.0.1:8080/api/payments/webhook/sepay`. Nếu CLI tạm ngừng, Cinema vẫn đối soát qua REST API khi worker được bật.

## Kiểm thử một vé

1. Theo [hướng dẫn đặt vé](../booking-walkthrough.vi.md), tạo một suất thử riêng, đăng nhập khách hàng và lấy mã xác minh email trong [Mailpit](http://localhost:8025). Giữ một ghế. Lưu UUID đặt vé từ trường `id`.
2. Với JWT của khách, gọi `POST /api/bookings/{id}/payment`. Lần đầu nhận 201, gọi lại nhận 200 với cùng `attemptId`. Kiểm tra `provider=sepay` và `paymentStatus=PENDING`.
3. Gọi `GET /api/bookings/{id}/payment/qr` với cùng JWT để nhận ảnh PNG. API chỉ phục vụ khi còn giữ ghế, đơn chờ thanh toán và QR còn hạn. Không quét bằng ứng dụng ngân hàng thật.
4. Chạy lệnh sau một lần bằng UUID đặt vé vừa tạo. Script đọc thông tin thanh toán đang chờ từ PostgreSQL rồi gọi trình mô phỏng SePay. Script không ghi trực tiếp vào cơ sở dữ liệu.

   ```bash
   ./scripts/sepay-simulate.sh UUID_DAT_VE
   ```

5. Gọi `GET /api/bookings/{id}/payment`. Sau khi xác minh chữ ký và đối chiếu với SePay, Cinema trả `bookingStatus=CONFIRMED`, `paymentStatus=SUCCEEDED`. Nếu webhook đến muộn, chờ tác vụ đối soát. Trên máy đã cấu hình, tác vụ quét mỗi 10 giây, chọn các lần thanh toán chưa cập nhật trong 20 giây. Không chạy lại mô phỏng khi đang chờ.
6. Dùng JWT quản trị gọi `POST /api/showtimes/{showtimeId}/cancellation` với `{"reason":"EQUIPMENT_FAILURE","note":"Sandbox"}`. Chỉ hủy suất dành riêng cho demo vì thao tác này hủy mọi vé thuộc suất.
7. Dùng JWT khách đọc lại trạng thái thanh toán. Đơn chuyển sang `CANCELLED`, ghế được giải phóng. Tác vụ hoàn chạy mỗi 15 giây với cấu hình hiện tại. Khi hoàn đủ, trạng thái thu vẫn là `SUCCEEDED` và `refund.status=SUCCEEDED`.

Để kiểm tra đối soát độc lập, tạm dừng CLI bằng Ctrl+C trước bước 4 và bật lại sau bước 5. Để thử giao dịch đến muộn, hủy suất sau bước 4 khi Cinema vẫn đang chờ. Cinema phải hoàn tiền và giữ vé ở trạng thái hủy. Xem [biên bản BT-09](2026-12-14-sepay.vi.md).

## Cấu hình trên máy mới

Cần Java 21, Docker Compose và [SePay CLI](https://developer.sepay.vn/vi/agents/cli/cai-dat). Sao chép `.env.example` nếu chưa có `.env`, đặt quyền `chmod 600 .env` và thay các giá trị bí mật mẫu. Không đưa file này vào Git.

- Bật [Test mode](https://developer.sepay.vn/vi/sepay-api/v2/sandbox). Tạo tài khoản VietinBank doanh nghiệp giả lập và API token trong API Access.
- Chạy `sepay login --env sandbox --profile cinema-sandbox --scopes ''`. Để trống mọi quyền Live. Lấy UUID tài khoản từ `sepay --env sandbox -p cinema-sandbox bank-account list`.
- Tạo [webhook chỉ nghe qua CLI](https://developer.sepay.vn/vi/agents/cli/webhook) cho tiền vào của đúng tài khoản, kiểu JSON, xác thực HMAC-SHA256. Dùng khóa riêng cho webhook. Có thể dùng `--secret -` để truyền qua đầu vào chuẩn.

| Biến trong `.env` | Thiết lập |
|---|---|
| `PAYMENT_PROVIDER` | `sepay` để kết nối Sandbox. Cấu hình mẫu dùng `fake` cho kiểm thử ngoại tuyến |
| `SEPAY_SANDBOX_API_TOKEN` | Bearer token Test mode |
| `SEPAY_SANDBOX_BANK_ACCOUNT_ID` | UUID của tài khoản giả lập |
| `SEPAY_SANDBOX_WEBHOOK_SECRET` | Khóa HMAC giống webhook, tối thiểu 16 ký tự |
| `SEPAY_SANDBOX_WEBHOOK_ID` | UUID webhook chỉ nghe dùng để lọc trong CLI |
| `PAYMENT_WORKERS_ENABLED`, `PAYMENT_REDIS_ENABLED` | `true`, `false` |
| `PAYMENT_RECONCILE_STALE_AFTER`, `PAYMENT_RECONCILE_INTERVAL` | `PT20S`, `PT10S` cho demo nhanh |
| `REFUND_WORKER_INTERVAL` | `PT15S` |

URL API cố định ở `https://userapi-sandbox.sepay.vn/v2`. Khi mất phản hồi tạo đơn, worker tìm lại mã và tài khoản ảo. API tra cứu không cấp lại ảnh PNG gốc. Khi đó `checkoutUrl` có thể trống, vẫn có thể mô phỏng nếu đã tìm lại được VA. Không tạo thêm lệnh thanh toán để xử lý kết quả chưa rõ.

Khi QR hết hạn, cả GET và POST trạng thái thanh toán đều trả `checkoutUrl` trống, kể cả khi chưa hết thời gian giữ ghế. Nếu SePay đã cấp mã hoàn và vẫn báo `pending`, Cinema tiếp tục tra cứu theo mã này. Lỗi tạm thời khi tra cứu sẽ được thử lại với thời gian chờ tối đa 15 phút. Không gửi thêm yêu cầu hoàn thủ công trong lúc chờ.

Luồng hoàn tự động áp dụng cho một giao dịch chuyển đủ tiền một lần. Khoản thiếu, nhiều lần chuyển hoặc thông tin không khớp cần được đối chiếu riêng. Cinema chỉ xác nhận đơn khi xác minh được giao dịch đầy đủ. [Hợp đồng tích hợp](B-thanh-toan-hoan-tien/attachments/payment-provider-contract.md).

Dừng hai tiến trình bằng Ctrl+C. Dùng `docker compose --profile dev-mail stop db mailpit` để giữ dữ liệu.
