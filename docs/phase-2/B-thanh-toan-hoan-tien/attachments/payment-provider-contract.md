# Hợp đồng Payment Provider & Adapter (B1)

> **Dự án:** Cinema Booking API (`vn.edu.uet.cinema`)
> **Mốc:** Phase 2 – Nhánh B1 (`B-thanh-toan-hoan-tien`)
> Áp dụng cho cổng giả và [SePay API v2 Sandbox](../../sepay-local.vi.md) từ ngày 14/12/2026.

---

## 1. Lựa chọn Provider

1. **`FakePaymentAdapter` (Mặc định – Bắt buộc, `app.payment.provider=fake`):**
   - Cài đặt xác định (deterministic) trong bộ nhớ, không gọi mạng thật, hỗ trợ đầy đủ 5 thao tác của `PaymentGateway`, chữ ký webhook `HMAC-SHA256` trên raw body, và tiêm lỗi (`TIMEOUT_AFTER_PROVIDER_ACCEPTED`, `TERMINAL_REJECT`, `TIMEOUT_AFTER_PROVIDER_REFUNDED`, `RETRYABLE_ERROR`, `TERMINAL_ERROR`).
   - Phục vụ demo cục bộ và toàn bộ bộ test tự động `BT-01`–`BT-08` trong CI.
2. **`SePayPaymentAdapter`** (`PAYMENT_PROVIDER=sepay`) dùng API v2 Sandbox, mỗi đơn một tài khoản ảo VietinBank. Đơn vị tiền là VND nguyên. Mã đơn gồm CIN và UUID viết hoa bỏ dấu gạch nối. Cinema lưu UUID đơn SePay trong `provider_reference` và UUID giao dịch thu trong `provider_transaction_id`. Xem [bằng chứng BT-09](../../2026-12-14-sepay.vi.md).

---

### Khôi phục checkout sau khi ứng dụng dừng

Từ V14, `CREATED` là lần thanh toán đã lưu và chưa gửi. POST thử lại hoặc tác vụ đối soát nhận quyền gửi bằng một lần cập nhật nguyên tử sang `UNKNOWN`. Transaction này commit trước khi gọi cổng. Yêu cầu dùng lại attempt và merchant reference cũ. Hold hết hạn, đã hủy hoặc suất đã bắt đầu sẽ chặn mở checkout mới.

Khi mất phản hồi tạo đơn, Cinema tìm theo mã đơn, tối đa 10 trang mới nhất, mỗi trang 100 đơn. Khi chỉ khôi phục được VA, bản ghi có thể thiếu ảnh QR. Nếu chưa tìm được, Cinema giữ trạng thái chưa rõ và không gửi lệnh tạo VA lần hai. Cổng fake có thể tạo lại checkout với cùng mã. Sau lỗi gửi hoàn, worker tra cứu bằng mã hoàn hoặc lọc theo UUID đơn. Chỉ gửi lại khi tra cứu cho thấy danh sách rỗng, luôn dùng khóa cũ. Khi đã có mã hoàn và SePay báo `pending`, worker chỉ tra cứu mã này, kể cả khi lượt tra cứu vượt `REFUND_MAX_ATTEMPTS` hoặc gặp lỗi kết nối tạm thời. Khoảng cách giữa hai lần tra cứu tăng dần tới tối đa 15 phút.

## 2. Hợp đồng Outbound Port (`PaymentGateway`)

Đặt tại `vn.edu.uet.cinema.business.payment.PaymentGateway` (thuần Java, không phụ thuộc framework theo ADR 0001):


| Phương thức | Kết quả |
|---|---|
| `providerCode()` | `fake` hoặc `sepay` |
| `createCheckout(command)` | `CheckoutSession` gồm mã đơn, URL API PNG của chủ đơn và hạn thanh toán |
| `queryPayment(merchantReference, providerReference)` | `ProviderPaymentStatus` từ đơn và giao dịch khớp tài khoản, VA, mã và số tiền |
| `verifyAndParseWebhook(request, findAttempt)` | `VerifiedPaymentNotification` sau bước kiểm tra chữ ký và đối chiếu giao dịch |
| `requestRefund(command)` | `RefundGatewayResult` cho toàn bộ giá vé trên đơn SePay, có `X-Idempotency-Key` |
| `queryRefund(command, providerRefundId)` | Kết quả chi tiết theo mã hoàn hoặc danh sách lọc theo đơn nếu thiếu mã hoàn |

### Webhook SePay

`POST /api/payments/webhook/sepay` nhận JSON. Xác thực `X-SePay-Signature` có dạng `sha256=<hex>`, ký HMAC-SHA256 trên timestamp, dấu chấm và body nguyên bản. `X-SePay-Timestamp` tính bằng giây, lệch tối đa 300 giây. Dùng ID sự kiện để chặn trùng. Với đơn đang chờ, đối chiếu chiều tiền, mã tham chiếu, tài khoản nhận, VA và giao dịch có cùng số tiền trước khi xác nhận. Nếu có nhiều giao dịch vào cùng tài khoản ảo, Cinema giữ nguyên trạng thái và lưu mã `SEPAY_MULTIPLE_CREDITS` khi đối soát. API trả 401 nếu chữ ký sai, 400 nếu dữ liệu không hợp lệ, 404 nếu không có đơn và 502 nếu chưa xác minh được với SePay.

## 3. Phân loại lỗi & Chính sách Retry an toàn

Định nghĩa qua `PaymentGatewayException` + `PaymentGatewayErrorType`:


| `PaymentGatewayErrorType` | Khi nào xảy ra                                                                  | Hành động của `PaymentService` / `RefundService`                                                                                                                                                   |
| --------------------------- | ----------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `TIMEOUT_UNKNOWN`         | Mất phản hồi mạng / read timeout sau khi cổng có thể đã nhận lệnh      | **Không** đánh dấu `FAILED` và **không** tạo mã mới. Đặt `PaymentAttempt → UNKNOWN` (hoặc giữ `RefundRequest` để `queryRefund`), dùng lại `merchantReference` / `idempotencyKey` cũ |
| `RETRYABLE_FAILURE`       | HTTP 5xx, rate limit, lỗi kết nối tạm thời trước khi cổng xử lý         | Cho phép retry có backoff theo chính sách (`max-attempts`), giữ nguyên khóa idempotency                                                                                                         |
| `TERMINAL_FAILURE`        | Cổng từ chối dứt khoát (sai tham số, giao dịch không hợp lệ, hết hạn) | Chuyển `PaymentAttempt → FAILED` hoặc `RefundRequest → FAILED` (chờ vận hành xử lý), không retry tự động                                                                                  |
| `INVALID_PAYLOAD`         | JSON webhook thiếu trường bắt buộc hoặc kiểu dữ liệu sai                 | Từ chối webhook (`400 Bad Request`), không thay đổi trạng thái nghiệp vụ                                                                                                                      |

---

## 4. Mapping trạng thái chuẩn

- **Payment (`PaymentStatus`):**
  - Nhóm còn khả năng thu / đã thu (chặn tạo attempt mới qua partial unique index): `CREATED`, `PENDING`, `UNKNOWN`, `SUCCEEDED`.
  - Nhóm kết thúc cho phép mở attempt mới (nếu Hold còn hiệu lực): `FAILED`, `EXPIRED`.
  - `SUCCEEDED` là trạng thái thu tiền cuối; hoàn tiền nằm ở `RefundRequest`, không làm `PaymentAttempt` lùi trạng thái.
- **Refund (`RefundStatus`):**
  - `REQUESTED` → `PROCESSING` (worker claim có `lease_token` + `lease_expires_at`) → `SUCCEEDED` (chỉ khi cổng xác nhận hoàn tất) hoặc `REQUESTED` (lỗi tạm thời/timeout/lease hết hạn) hoặc `FAILED` (lỗi dứt khoát hoặc hết số lần thử khi chưa có mã hoàn).

---

## 5. Đặc tả giao thức Webhook của `FakePaymentAdapter`

- **Endpoint tiếp nhận của cổng giả:** `POST /api/payments/webhook/fake`
- **Header chữ ký:** `X-Fake-Signature` (không phân biệt hoa/thường tên header).
- **Thuật toán ký & xác minh:** `HMAC-SHA256` (output hex chữ thường) tính trên toàn bộ mảng byte `rawBody` bằng `app.payment.fake.webhook-secret`, so sánh constant-time qua `MessageDigest.isEqual`.
- **Payload JSON chuẩn:**
  ```json
  {
    "eventId": "evt_001",
    "merchantReference": "CIN-001",
    "providerReference": "fake_ref_...",
    "providerTransactionId": "fake_tx_1",
    "status": "SUCCEEDED",
    "amount": 220000,
    "currency": "VND",
    "occurredAt": "2026-12-08T10:02:00Z"
  }
  ```
- **Payload sanitization:** `FakePaymentAdapter` chỉ trích xuất các trường nghiệp vụ tối thiểu vào `sanitizedPayload` để lưu `payment_event`; mọi trường lạ hoặc dữ liệu nhạy cảm đều bị loại bỏ, không lưu secret vào DB/log.

---

## 6. Cấu hình môi trường & Quy tắc Fail-Fast

Khai báo trong `src/main/resources/application.yml` dưới `app.payment.*`:


| Biến môi trường                     | Mặc định                            | Ghi chú                                                                                      |
| ----------------------------------------- | ---------------------------------------- | ----------------------------------------------------------------------------------------------- |
| `PAYMENT_PROVIDER`                      | `fake`                                 | `fake` hoặc `sepay`                                                                          |
| `PAYMENT_RECONCILE_STALE_AFTER`         | `PT2M`                                 | Ngưỡng chọn `CREATED`, `PENDING` và `UNKNOWN` để khôi phục/đối soát                                                    |
| `PAYMENT_RECONCILE_INTERVAL`            | `PT1M`                                 | Chu kỳ job đối soát                                                                       |
| `REFUND_LEASE_DURATION`                 | `PT2M`                                 | Thời hạn lease của `RefundWorker`                                                          |
| `REFUND_MAX_ATTEMPTS`                   | `5`                                    | Số lần thử hoàn tiền tối đa                                                            |
| `REFUND_WORKER_INTERVAL`                | `PT15S`                                | Chu kỳ worker hoàn tiền                                                                    |
| `PAYMENT_WORKERS_ENABLED`               | `true`                                 | Tắt (`false`) trong test profile                                                             |
| `PAYMENT_REDIS_ENABLED`                 | `false`                                | Bật nếu mở rộng Redis cache/lease/queue                                                   |
| `FAKE_PAYMENT_WEBHOOK_SECRET`           | `local-dev-fake-webhook-secret-32b`    | Tối thiểu 16 bytes; test dùng key riêng trong `src/test/resources/config/application.yml` |
| `SEPAY_SANDBOX_BANK_ACCOUNT_ID` | Trống | UUID tài khoản doanh nghiệp VietinBank thử nghiệm |
| `SEPAY_SANDBOX_API_TOKEN` | Trống | Bearer token của Test mode |
| `SEPAY_SANDBOX_WEBHOOK_SECRET` | Trống | Khóa riêng cho HMAC-SHA256 |
| `SEPAY_SANDBOX_WEBHOOK_ID` | Trống | Bộ lọc dùng trong script chuyển tiếp webhook |
