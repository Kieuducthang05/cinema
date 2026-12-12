# Hợp đồng Payment Provider & Adapter (B1)

> **Dự án:** Cinema Booking API (`vn.edu.uet.cinema`)
> **Mốc:** Phase 2 – Nhánh B1 (`B-thanh-toan-hoan-tien`)
> **Trạng thái:** Hoàn thành đặc tả hợp đồng & `FakePaymentAdapter`; `SePayPaymentAdapter` (Sandbox tùy chọn) dự kiến hoàn thiện ở B5.

---

## 1. Lựa chọn Provider

1. **`FakePaymentAdapter` (Mặc định – Bắt buộc, `app.payment.provider=fake`):**
   - Cài đặt xác định (deterministic) trong bộ nhớ, không gọi mạng thật, hỗ trợ đầy đủ 5 thao tác của `PaymentGateway`, chữ ký webhook `HMAC-SHA256` trên raw body, và tiêm lỗi (`TIMEOUT_AFTER_PROVIDER_ACCEPTED`, `TERMINAL_REJECT`, `TIMEOUT_AFTER_PROVIDER_REFUNDED`, `RETRYABLE_ERROR`, `TERMINAL_ERROR`).
   - Phục vụ demo cục bộ và toàn bộ bộ test tự động `BT-01`–`BT-08` trong CI.
2. **`SePayPaymentAdapter` (Tùy chọn mở rộng ở B5, `app.payment.provider=sepay`):**
   - Sử dụng **SePay Payment Gateway Sandbox** (`https://pay-sandbox.sepay.vn`) làm giải pháp demo khởi đầu nếu cần kiểm chứng hosted checkout và IPN thật mà không cần hồ sơ merchant doanh nghiệp.
   - Yêu cầu `SEPAY_MERCHANT_ID` và `SEPAY_SECRET_KEY` qua biến môi trường; `PaymentConfig` fail-fast nếu cấu hình `provider=sepay` mà thiếu credentials.
   - *Lưu ý phạm vi:* Nếu gói SePay Sandbox tại thời điểm chạy B5 chưa cung cấp API refund tự động tương ứng, phần hoàn tiền trên Sandbox được đối chiếu theo hợp đồng refund hoặc fallback mô phỏng trên cùng interface `PaymentGateway` và ghi rõ trong biên bản `BT-09`.

---

### Khôi phục checkout sau khi ứng dụng dừng

Từ V14, `CREATED` là lần thanh toán đã lưu và chưa gửi. POST thử lại hoặc tác vụ đối soát nhận quyền gửi bằng một lần cập nhật nguyên tử sang `UNKNOWN`. Transaction này commit trước khi gọi cổng. Yêu cầu dùng lại attempt và merchant reference cũ. Hold hết hạn, đã hủy hoặc suất đã bắt đầu sẽ chặn mở checkout mới.

Với lần gửi chưa rõ kết quả, hệ thống tra cứu cổng trước. Cổng fake hỗ trợ tạo lại cùng checkout theo merchant reference. Với SePay, phản hồi 404 khi tra cứu giữ trạng thái chưa rõ và hệ thống tiếp tục đối soát. Tự động gửi lại khi chưa rõ kết quả cần cam kết idempotency từ cổng. Khi nâng cấp, dừng các instance V13 trước migration. V14 chuyển các dòng `CREATED` cũ sang `UNKNOWN` vì V13 có thể đã gửi yêu cầu.

## 2. Hợp đồng Outbound Port (`PaymentGateway`)

Đặt tại `vn.edu.uet.cinema.business.payment.PaymentGateway` (thuần Java, không phụ thuộc framework theo ADR 0001):


| Method                                                                       | Đầu vào                                                                                                                                         | Đầu ra                                                                                                                                                            | Ý nghĩa nghiệp vụ                                                                                  |
| ------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| `providerCode()`                                                             | —                                                                                                                                                 | `String` (`"fake"`, `"sepay"`)                                                                                                                                      | Định danh nhà cung cấp dùng cho định tuyến webhook và cột `provider`                         |
| `createCheckout(command)`                                                    | `CreateCheckoutCommand` (`paymentAttemptId`, `merchantReference`, `amount` VND, `currency`, `description`, `returnUrl`, `webhookUrl`, `expiresAt`) | `CheckoutSession` (`provider`, `merchantReference`, `providerReference`, `checkoutUrl`, `checkoutExpiresAt`)                                                        | Tạo phiên thanh toán tại cổng **ngoài DB transaction**. Idempotent theo `merchantReference`      |
| `queryPayment(merchantReference, providerReference)`                         | `merchantReference`, `providerReference`                                                                                                           | `ProviderPaymentStatus` (trạng thái chuẩn hóa, `providerTransactionId`, `amount`, `currency`, `providerPaidAt`, mã lỗi)                                       | Đối soát giao dịch `UNKNOWN` hoặc `PENDING` quá hạn                                             |
| `verifyAndParseWebhook(request)`                                             | `RawWebhookRequest` (`provider`, `byte[] rawBody`, `Map<String, String> headers`)                                                                  | `VerifiedPaymentNotification` (`eventId`, `merchantReference`, `providerTransactionId`, `normalizedStatus`, `amount`, `currency`, `occurredAt`, `sanitizedPayload`) | Xác minh chữ ký trên raw body + headers; ném `InvalidWebhookSignatureException` nếu sai chữ ký |
| `requestRefund(command)`                                                     | `RefundCommand` (`refundRequestId`, `idempotencyKey`, `merchantReference`, `providerTransactionId`, `amount`, `currency`, `reason`)                | `RefundGatewayResult` (`normalizedStatus`, `providerRefundId`, `retryable`, `errorCode`, `errorMessage`)                                                            | Gửi yêu cầu hoàn tiền toàn phần **ngoài DB transaction**, idempotent theo `idempotencyKey`     |
| `queryRefund(refundIdempotencyKey, providerRefundId, providerTransactionId)` | `refundIdempotencyKey`, `providerRefundId`, `providerTransactionId`                                                                                | `RefundGatewayResult`                                                                                                                                               | Tra cứu kết quả hoàn tiền cũ trước khi retry khi gặp timeout                                  |

---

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
  - `REQUESTED` → `PROCESSING` (worker claim có `lease_token` + `lease_expires_at`) → `SUCCEEDED` (chỉ khi cổng xác nhận hoàn tất) hoặc `REQUESTED` (lỗi tạm thời/timeout/lease hết hạn) hoặc `FAILED` (lỗi cuối/hết `max-attempts`).

---

## 5. Đặc tả giao thức Webhook của `FakePaymentAdapter`

- **Endpoint tiếp nhận (sẽ mở ở B4):** `POST /api/payments/webhook/fake`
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
| `PAYMENT_RETURN_URL`                    | `http://localhost:8080/payment-result` | URL redirect sau checkout                                                                     |
| `PAYMENT_WEBHOOK_BASE_URL`              | `http://localhost:8080`                | Base URL callback webhook                                                                     |
| `PAYMENT_RECONCILE_STALE_AFTER`         | `PT2M`                                 | Ngưỡng chọn `CREATED`, `PENDING` và `UNKNOWN` để khôi phục/đối soát                                                    |
| `PAYMENT_RECONCILE_INTERVAL`            | `PT1M`                                 | Chu kỳ job đối soát                                                                       |
| `REFUND_LEASE_DURATION`                 | `PT2M`                                 | Thời hạn lease của `RefundWorker`                                                          |
| `REFUND_MAX_ATTEMPTS`                   | `5`                                    | Số lần thử hoàn tiền tối đa                                                            |
| `REFUND_WORKER_INTERVAL`                | `PT15S`                                | Chu kỳ worker hoàn tiền                                                                    |
| `PAYMENT_WORKERS_ENABLED`               | `true`                                 | Tắt (`false`) trong test profile                                                             |
| `PAYMENT_REDIS_ENABLED`                 | `false`                                | Bật nếu mở rộng Redis cache/lease/queue                                                   |
| `FAKE_PAYMENT_WEBHOOK_SECRET`           | `local-dev-fake-webhook-secret-32b`    | Tối thiểu 16 bytes; test dùng key riêng trong `src/test/resources/config/application.yml` |
| `SEPAY_SANDBOX_BASE_URL`                | `https://pay-sandbox.sepay.vn`         | Chỉ dùng khi `PAYMENT_PROVIDER=sepay`                                                       |
| `SEPAY_MERCHANT_ID`, `SEPAY_SECRET_KEY` | *(rỗng — không đặt default)*      | **Bắt buộc** nếu `PAYMENT_PROVIDER=sepay`, `PaymentConfig` fail-fast khi thiếu            |
