# Nhật ký triển khai B3 – Checkout API, Idempotency & Trạng thái `UNKNOWN`

> **Dự án:** Cinema Booking API (`vn.edu.uet.cinema`)  
> **Nhánh làm việc:** `phase2-b` (HEAD `df532db` + thay đổi B3)  
> **Phạm vi:** Hoàn thành **B3** – Chuyển `POST /api/bookings/{id}/payment` sang tạo/tái sử dụng `PaymentAttempt`, bổ sung `GET /api/bookings/{id}/payment`, xử lý idempotency đồng thời + timeout `UNKNOWN`, đồng bộ `Clock`, OpenAPI (`29` operations), Postman và kiểm chứng `BT-03` & `BT-04` trên PostgreSQL Testcontainers.  
> **Ngày ghi nhận:** `2026-12-08`

---

## 1. Các ràng buộc kiến trúc & hợp đồng đã tuân thủ

1. **ADR 0001 (`ArchitectureTest`) – `business` layer hoàn toàn framework-free:**
   - `PaymentService`, `PaymentTransactionPort`, `PaymentSummary`, `PrepareAttemptResult` trong `business/payment` chỉ import `java.*` và `vn.edu.uet.cinema.business.*`.
   - Toàn bộ transaction management (`TransactionOperations`, `JdbcTemplate`), JPA repository và conditional SQL updates nằm ở `persistence/payment/JpaPaymentTransactionAdapter`.
2. **Tách biệt DB Transaction và HTTP I/O + Thứ tự khóa toàn cục:**
   - *Tx 1 (`prepareAttempt`):* kiểm tra quyền sở hữu (`404` nếu thiếu/khác khách); nếu đã có attempt đang hoạt động (`CREATED`, `PENDING`, `UNKNOWN`, `SUCCEEDED`) thì trả lại ngay (`created = false`) kể cả khi Hold đã hết. Nếu chưa có: khóa `Showtime (FOR SHARE)` → `Booking (FOR UPDATE)`, kiểm tra `PENDING` & `now < expiresAt` & `now < startsAt`, tính `amount` từ tổng `booking_item.price` (`currency = VND`), lưu `PaymentAttempt(CREATED)` + `merchantReference = "CIN-" + attemptId` và commit. Va chạm `uq_payment_attempt_booking_active` khi đua đồng thời được bắt sau rollback và đọc lại attempt thắng cuộc.
   - *Ngoài DB Transaction:* gọi `PaymentGateway.createCheckout(...)` (hoặc `queryPayment(...)` khi retry attempt `UNKNOWN`).
   - *Tx 2 (`recordCheckout*`):* conditional update chỉ chuyển trạng thái trong nhóm `{CREATED, PENDING, UNKNOWN}`, tuyệt đối không ghi đè trạng thái cuối (`SUCCEEDED`, `FAILED`, `EXPIRED`).
3. **RFC 9457 Problem Details & OpenAPI (`OpenApiContractTest`):**
   - `ApiExceptionHandler` xử lý `PaymentNotFoundException` trả `404` kèm `"code": "PAYMENT_NOT_FOUND"`.
   - `OpenApiConfig` và `OpenApiContractTest` cập nhật lên **29 operations** (`18` secured), `POST /api/bookings/{id}/payment` cho phép tập thành công `200` & `201`, thêm ví dụ `paymentNotFound` và trường `code` trong `ValidationProblem`.
4. **Kiểm soát thời gian (`Clock`):**
   - `BookingController`, `ShowtimeController` và `PaymentController` đều inject `java.time.Clock` bean thay cho `Instant.now()`.
5. **Flyway `V1`–`V10` giữ nguyên:** Không sửa bất kỳ migration nào.

---

## 2. Danh mục file đã tạo và cập nhật trong B3

### 2.1. Mã nguồn chính (`src/main`)

| Nhóm | File | Thay đổi chính |
|---|---|---|
| **Business Payment** | `business/payment/PaymentSummary.java`, `PrepareAttemptResult.java` | Domain records kết quả checkout và tổng hợp trạng thái thanh toán/hoàn tiền |
| | `business/payment/PaymentTransactionPort.java` | Outbound port cho Tx1 (`prepareAttempt`), Tx2 (`recordCheckout*`), `loadPaymentSummary`, `findAttemptById` |
| | `business/payment/PaymentService.java` | Điều phối `initiatePayment`, `getPayment`, `reconcileAttempt` ngoài DB transaction |
| **API & Error** | `api/payment/PaymentController.java` | `POST /api/bookings/{id}/payment` (`201`/`200`) và `GET /api/bookings/{id}/payment` (`200`/`404`) |
| | `api/booking/BookingController.java` | Bỏ `pay(...)` giả lập cũ (đã chuyển sang `PaymentController`); inject `Clock` |
| | `api/showtime/ShowtimeController.java` | Inject `Clock` thay `Instant.now()` |
| | `api/ApiExceptionHandler.java` | Thêm handler `PaymentNotFoundException` (`404` + `code: "PAYMENT_NOT_FOUND"`) |
| **Persistence & Gateway** | `persistence/payment/JpaPaymentTransactionAdapter.java` | Hiện thực `PaymentTransactionPort` với global lock ordering và rollback-then-read |
| | `persistence/payment/PaymentAttemptEntityRepository.java` | Thêm `markPending`, `markUnknown`, `markTerminalFailure` conditional updates |
| | `persistence/payment/gateway/FakePaymentAdapter.java` | Bổ sung `setNextCheckoutBehavior(...)` phục vụ tiêm timeout `BT-04` |
| **Config** | `config/PaymentConfig.java`, `config/OpenApiConfig.java` | Wire `PaymentService`; cập nhật OpenAPI `GET /api/bookings/{id}/payment` và `PAYMENT_NOT_FOUND` |

### 2.2. Kiểm thử & Postman (`src/test`, `postman`)

- Tạo mới: `src/test/java/vn/edu/uet/cinema/api/payment/PaymentApiAndConcurrencyTest.java` (3 tests cho `BT-03` & `BT-04`).
- Cập nhật: `OpenApiContractTest.java` (29 operations, `Clock` bean, `PaymentService` mock), `BookingApiTest.java` (đồng bộ `POST /api/bookings/{id}/payment` theo B3).
- Cập nhật: `postman/cinema.postman_environment.json` (`showtimeDate = 2026-12-20`, biến payment) và `postman/cinema.postman_collection.json` (sửa description B2, cập nhật `Pay for My Booking`, thêm `Get Payment Status` và `404 PAYMENT_NOT_FOUND`).

---

## 3. Hướng dẫn kiểm tra kết quả thực thi (Tái kiểm tra thủ công)

### 3.1. Chạy toàn bộ test suite (Testcontainers PostgreSQL)

```powershell
mvn -B clean verify "-DforkCount=0"
```

**Kết quả kỳ vọng:** `BUILD SUCCESS` — **146 tests, 0 failures, 0 errors, 0 skipped**.

### 3.2. Chạy riêng bộ test B3 (`BT-03` & `BT-04`)

```powershell
mvn -o -B test "-DforkCount=0" "-Dtest=PaymentApiAndConcurrencyTest,OpenApiContractTest,ArchitectureTest"
```

Kiểm chứng:
- `bt03ConcurrentAndRepeatedCheckoutCreateExactlyOneAttemptAndProtectOwnership`: `GET` trước khi có attempt trả `404` (`code = PAYMENT_NOT_FOUND`), khách khác trả `404`, 2 thread đồng thời tạo đúng 1 `payment_attempt` (1 `201` + 1 `200`, cùng `attemptId` & `merchantReference`).
- `bt03GetRemainsReadableAfterHoldExpiryWhileNewCheckoutIsRejected`: Hold hết hạn chưa có attempt gọi `POST` trả `409`; Hold hết hạn đã có attempt gọi `GET` trả `200` (`bookingStatus = EXPIRED`).
- `bt04CheckoutTimeoutTransitionsToUnknownAndRetriesReuseSameReference`: `TIMEOUT_AFTER_PROVIDER_ACCEPTED` → `UNKNOWN`; gọi lại `POST` tái dùng cùng `merchantReference` và phục hồi `PENDING`; `reconcileAttempt` chuyển `EXPIRED`.

### 3.3. Kiểm tra nhanh qua Postman

1. Import `postman/cinema.postman_collection.json` và `postman/cinema.postman_environment.json`.
2. Chạy `ADMIN Flow` để tạo cinema/auditorium/movie/showtime (`2026-12-20`), rồi chạy `USER Flow → 5. Bookings (Customer)`:
   - `Book Seats` → `Get Payment Status - No Attempt Yet (404 PAYMENT_NOT_FOUND)` → `Pay for My Booking (201)` → gọi lại `Pay for My Booking (200, cùng attemptId)` → `Get Payment Status (200)`.

---

## 4. Kế hoạch tiếp tục triển khai B4 (PR 4)

1. **Webhook Endpoint & Security:** Tạo `PaymentWebhookController` (`POST /api/payments/webhook/{provider}` đọc raw `byte[]` body + headers), mở `permitAll()` trong `SecurityConfig`, cập nhật `OpenApiConfig` & `OpenApiContractTest` (29 → 30 operations).
2. **Event Inbox & Late Payment:** Bổ sung xử lý `handleWebhook(provider, rawRequest, now)` trong `PaymentService` & `JpaPaymentTransactionAdapter` (khử trùng `(provider, event_id)`, khóa `Showtime FOR SHARE → Booking FOR UPDATE → PaymentAttempt FOR UPDATE`, `now == expiresAt` tính là hết hạn, tạo `RefundRequest(LATE_PAYMENT)` nếu Hold hết hạn/đã bỏ/suất hủy mà không chiếm lại `booked_seat`).
3. **Reconciliation Job:** Tạo `PaymentReconciliationJob` (`@Scheduled` khi `app.payment.workers.enabled=true`) quét các attempt `UNKNOWN`/`PENDING` quá hạn `reconcile-stale-after` và gọi `PaymentService.reconcileAttempt(...)`.
4. **Kiểm chứng `BT-05`, `BT-06`, `BT-07`:** Webhook lặp/sai thứ tự/sai chữ ký/sai tiền, late payment đúng mốc `expiresAt` và khi ghế đã có khách B, race webhook vs Admin hủy suất theo cả 2 thứ tự commit.
