# Báo cáo thực hiện B · Thanh toán và hoàn tiền thực

> Cập nhật 11/12: [224 test, Redis thật và 8 lượt tải PASS; sandbox/refund thật chưa nghiệm thu](minh-chung/2026-12-11-B-hoan-thien.md). Các bảng ngày 08/12 dưới đây là lịch sử triển khai.

Báo cáo ghi những thay đổi thực tế và kết quả đã xác minh. Điền ngày, người thực hiện, commit và liên kết bằng chứng khi cập nhật. Trạng thái tổng hợp nằm trong [bảng theo dõi chung](../04-theo-doi-nghiem-thu.md).

## Thông tin cập nhật

| Trường | Giá trị |
| --- | --- |
| Lần cập nhật gần nhất | 2026-12-08 |
| Người phụ trách | Đang thực hiện (nhánh `phase2-b`) |
| Nhánh hoặc PR | `phase2-b` |
| Commit được kiểm thử | `73c6383` (working tree chưa commit) |
| Môi trường và cấu hình | Windows 11, Java 21, Docker 28.5.1 (Testcontainers PostgreSQL 17), `PAYMENT_PROVIDER=fake`, `workers.enabled=false`, `redis.enabled=false` |

## B1 · Chốt sandbox và hợp đồng adapter

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Hoàn thành hợp đồng `PaymentGateway`, các DTO/enum/exception trong `business/payment`, `FakePaymentAdapter`, `PaymentConfig` fail-fast, `Clock` bean, cấu hình `application.yml` và tài liệu `payment-provider-contract.md`; chuẩn bị thêm domain records & repository ports cơ sở cho B2 (`PaymentAttemptRepository`, `PaymentEventRepository`, `RefundRequestRepository`). |
| File, API hoặc dữ liệu đã thay đổi | `business/payment/*` (23 files), `persistence/payment/gateway/FakePaymentAdapter.java`, `config/PaymentConfig.java`, `config/BusinessConfig.java`, `application.yml`, `src/test/resources/config/application.yml`, `FakePaymentAdapterTest`, `PaymentConfigTest`, `PaymentStatusTest`, `docs/phase-2/B-thanh-toan-hoan-tien/payment-provider-contract.md`, `docs/approach/04-nhat-ky-trien-khai-b1-va-chuan-bi-b2.md`. |
| Quyết định thiết kế và lý do | Chọn `FakePaymentAdapter` làm mặc định (`fake`) cho demo học hỏi và automated test; giữ `SePayPaymentAdapter` (`sepay`) và mở rộng Redis (`app.payment.redis.enabled`) làm tùy chọn ở B5. Tuân thủ ADR 0001 (`business` không phụ thuộc framework) và chưa inject `Clock` vào controller để không phá `OpenApiContractTest` trước B2/B3. |
| PR và commit | Working tree trên nhánh `phase2-b` (base `17e6b66`) |
| Ca cần đối chiếu | BT-01 |
| Kết quả kiểm thử và ngày chạy | `2026-12-08`: PASS 39/39 tests (`FakePaymentAdapterTest` 6/6, `PaymentConfigTest` 3/3, `PaymentStatusTest` 2/2, `ArchitectureTest` 2/2, `OpenApiContractTest` 5/5, `BookingServiceTest` 21/21). |
| Liên kết bằng chứng | [`2026-12-08-BT-01-lan-01.md`](minh-chung/2026-12-08-BT-01-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Đã sẵn sàng cho review B1; phần `SePayPaymentAdapter` để sang B5 nếu bật Sandbox thật. |
| Bước tiếp theo và người nhận | Triển khai B2 (Flyway `V10`, tách `booking_item`/`booked_seat`, sửa 4 đường xóa vật lý, `BT-02`) sau khi chốt các điểm mở (Redis, SePay Sandbox). |

## B2 · Migration và vòng đời booking

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Hoàn thành Flyway `V10__add_payment_and_booking_history.sql`, tách `booking_item` (lịch sử) khỏi `booked_seat` (chiếm ghế), chấm dứt xóa vật lý `booking` ở 4 đường xử lý, thêm `EXPIRED`/`CANCELLED`/`payment_source`, cài đặt `PaymentAttemptEntity`, `PaymentEventEntity`, `RefundRequestEntity` và 3 `Jpa*Repository` adapters; cập nhật `JpaShowtimeRepository.cancel` phân biệt `GATEWAY` vs `LEGACY_SIMULATED`. |
| File, API hoặc dữ liệu đã thay đổi | `V10__add_payment_and_booking_history.sql`, `BookingStatus`, `BookingRepository`, `BookingService`, `BookingEntity`, `BookingEntityRepository`, `JpaBookingRepository`, `ShowtimeEntityRepository`, `JpaShowtimeRepository`, `persistence/payment/*` (9 files mới), `PaymentMigrationAndPersistenceTest` và 7 file test đồng bộ hành vi lịch sử. |
| Quyết định thiết kế và lý do | Giữ nguyên `V1`–`V9`; dùng CTE `expireLapsedHolds` chuyển `PENDING → EXPIRED` và xóa `booked_seat` nguyên tử; giữ `409 Conflict` khi xóa suất chiếu có lịch sử booking theo ADR 0006 & `07-quyet-dinh-chung-ac-b.md`. |
| PR và commit | Working tree trên nhánh `phase2-b` (HEAD `0ab24ab`) |
| Ca cần đối chiếu | BT-02, BT-06 |
| Kết quả kiểm thử và ngày chạy | `2026-12-08`: `mvn -B verify "-DforkCount=0"` PASS **143/143** tests trên Testcontainers PostgreSQL (`PaymentMigrationAndPersistenceTest` 4/4, `BookingPersistenceTest` 12/12, `ShowtimePersistenceTest` 11/11, `ArchitectureTest` 2/2, `OpenApiContractTest` 5/5). |
| Liên kết bằng chứng | [`2026-12-08-BT-02-lan-01.md`](minh-chung/2026-12-08-BT-02-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Sẵn sàng review B2 (ranh giới transaction & lock ordering A/C). |
| Bước tiếp theo và người nhận | Triển khai B3 (`PaymentService` checkout/get, `PaymentController`, `JpaPaymentTransactionAdapter`, `BT-03`, `BT-04`). |

## B3 · Khởi tạo và đọc trạng thái thanh toán

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Hoàn thành `PaymentService` (`initiatePayment`, `getPayment`, `reconcileAttempt`), `PaymentTransactionPort`, `JpaPaymentTransactionAdapter` (lock ordering `Showtime -> Booking -> PaymentAttempt`, rollback-then-read khi đua unique), `PaymentController` (`POST`/`GET /api/bookings/{id}/payment`), inject `Clock` vào controllers, handler `PAYMENT_NOT_FOUND`, cập nhật OpenAPI (29 operations) và Postman collection/environment. |
| File, API hoặc dữ liệu đã thay đổi | `business/payment/PaymentService.java`, `PaymentTransactionPort.java`, `PaymentSummary.java`, `PrepareAttemptResult.java`, `api/payment/PaymentController.java`, `BookingController.java`, `ShowtimeController.java`, `ApiExceptionHandler.java`, `JpaPaymentTransactionAdapter.java`, `PaymentAttemptEntityRepository.java`, `FakePaymentAdapter.java`, `PaymentConfig.java`, `OpenApiConfig.java`, `OpenApiContractTest.java`, `BookingApiTest.java`, `PaymentApiAndConcurrencyTest.java`, `postman/cinema.postman_*.json`. |
| Quyết định thiết kế và lý do | Tách tuyệt đối Tx1 (`CREATED`) → HTTP `createCheckout` ngoài DB transaction → Tx2 conditional update (`PENDING`/`UNKNOWN`/`FAILED`) không ghi đè trạng thái cuối; trả `201` khi tạo mới và `200` khi tái sử dụng hoặc phục hồi `UNKNOWN`. |
| PR và commit | Working tree trên nhánh `phase2-b` (HEAD `df532db`) |
| Ca cần đối chiếu | BT-03, BT-04 |
| Kết quả kiểm thử và ngày chạy | `2026-12-08`: `mvn -B clean verify "-DforkCount=0"` PASS **146/146** tests trên Testcontainers PostgreSQL (`PaymentApiAndConcurrencyTest` 3/3, `OpenApiContractTest` 5/5, `ArchitectureTest` 2/2, `BookingApiTest` 9/9). |
| Liên kết bằng chứng | [`2026-12-08-BT-03-BT-04-lan-01.md`](minh-chung/2026-12-08-BT-03-BT-04-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Sẵn sàng review B3; xuất lại `docs/openapi.json` tổng hợp sau khi xong B4 webhook. |
| Bước tiếp theo và người nhận | Triển khai B4 (`PaymentWebhookController`, `payment_event` inbox, late payment, `PaymentReconciliationJob`, `BT-05`–`BT-07`). |

## B4 · Webhook và đối soát

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Hoàn thành `PaymentWebhookController` (`POST /api/payments/webhook/{provider}`), mở `permitAll()` trong `SecurityConfig`, xử lý `payment_event` inbox (khử trùng `(provider, event_id)`, chống lùi trạng thái, đối chiếu amount/currency), xử lý late payment (`now == expiresAt`, đã bỏ đơn, ghế thuộc khách khác) tạo `RefundRequest` cùng commit, `PaymentReconciliationJob`, cập nhật OpenAPI (30 operations) và Postman. |
| File, API hoặc dữ liệu đã thay đổi | `WebhookProcessingResult.java`, `PaymentTransactionPort.java`, `PaymentService.java`, `PaymentWebhookController.java`, `ApiExceptionHandler.java`, `JpaPaymentTransactionAdapter.java`, `PaymentAttemptEntityRepository.java`, `PaymentReconciliationJob.java`, `SchedulingConfig.java`, `SecurityConfig.java`, `OpenApiConfig.java`, `OpenApiContractTest.java`, `PaymentWebhookAndReconciliationTest.java`, `postman/cinema.postman_*.json`. |
| Quyết định thiết kế và lý do | Khóa `Showtime (FOR SHARE) -> Booking (FOR UPDATE) -> PaymentAttempt (FOR UPDATE)`, lấy `now` sau khi giữ đủ khóa, bật `clearAutomatically = true, flushAutomatically = true` cho native `@Modifying` updates; dùng chung hàm `confirmOrCreateRefund` cho cả webhook lẫn reconciliation job. |
| PR và commit | Working tree trên nhánh `phase2-b` (HEAD `8e6aed6`) |
| Ca cần đối chiếu | BT-05, BT-06, BT-07 |
| Kết quả kiểm thử và ngày chạy | `2026-12-08`: `mvn -B verify "-DforkCount=0"` PASS **150/150** tests trên Testcontainers PostgreSQL (`PaymentWebhookAndReconciliationTest` 4/4, `PaymentApiAndConcurrencyTest` 3/3, `OpenApiContractTest` 5/5, `ArchitectureTest` 2/2). |
| Liên kết bằng chứng | [`2026-12-08-BT-05-BT-06-BT-07-lan-01.md`](minh-chung/2026-12-08-BT-05-BT-06-BT-07-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Sẵn sàng review B4. |
| Bước tiếp theo và người nhận | Triển khai B5 (`RefundService`, `RefundWorker` claim/lease/retry, `BT-08`, `BT-09`, xuất `docs/openapi.json`). |

## B5 · Worker hoàn tiền và demo sandbox

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Hoàn thành `RefundService` (claim/lease, query-before-retry, exponential backoff), `RefundTransactionPort`, `ClaimedRefund`, `JpaRefundTransactionAdapter` (`FOR UPDATE SKIP LOCKED` + conditional updates theo `lease_token`), `RefundWorker`, cập nhật `.env.example`, `application.yml`, `PaymentConfig`, Postman và kiểm chứng `BT-08` & `BT-09`. |
| File, API hoặc dữ liệu đã thay đổi | `ClaimedRefund.java`, `RefundTransactionPort.java`, `RefundService.java`, `JpaRefundTransactionAdapter.java`, `RefundWorker.java`, `PaymentConfig.java`, `application.yml`, `.env.example`, `RefundWorkerAndEndToEndTest.java`, `postman/cinema.postman_collection.json`. |
| Quyết định thiết kế và lý do | Dùng PostgreSQL `refund_request` làm persistent job store với `lease_token` + `lease_expires_at`; query cổng theo `idempotency_key` cũ trước khi retry; dùng `FakePaymentAdapter` làm demo mặc định và giữ `SePayPaymentAdapter`/Redis làm tùy chọn mở rộng về sau. |
| PR và commit | Working tree trên nhánh `phase2-b` (HEAD `73c6383`) |
| Ca cần đối chiếu | BT-07, BT-08, BT-09 |
| Kết quả kiểm thử và ngày chạy | `2026-12-08`: `mvn -B verify "-DforkCount=0"` PASS **152/152** tests trên Testcontainers PostgreSQL (`RefundWorkerAndEndToEndTest` 2/2, `PaymentWebhookAndReconciliationTest` 4/4, `PaymentApiAndConcurrencyTest` 3/3, `OpenApiContractTest` 5/5, `ArchitectureTest` 2/2). |
| Liên kết bằng chứng | [`2026-12-08-BT-08-BT-09-lan-01.md`](minh-chung/2026-12-08-BT-08-BT-09-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Đã hoàn tất phạm vi Demo `FakePaymentAdapter` cho B1–B5; `SePayPaymentAdapter` thật hoặc Redis chỉ bật thêm nếu bổ sung credentials/hạ tầng tương ứng. |
| Bước tiếp theo và người nhận | Reviewer nghiệm thu B1–B5 và ghép nhánh B với A/C (`INT`). |

## Nhật ký thực hiện

Thêm một dòng mỗi lần có thay đổi hoặc kết quả mới. Dùng link đến tệp trong `minh-chung/` nếu cần mô tả chi tiết.

| Ngày | Mã việc | Việc đã làm và kết quả | Người thực hiện | PR hoặc bằng chứng | Việc còn lại |
| --- | --- | --- | --- | --- | --- |
| 2026-12-08 | B1 (và cơ sở B2) | Hoàn thiện `PaymentGateway`, `FakePaymentAdapter`, `PaymentConfig`, `payment-provider-contract.md`, bổ sung B2 repository ports; chạy `BT-01` + `ArchitectureTest` + `OpenApiContractTest` PASS (39/39) | Nostagi | [`2026-12-08-BT-01-lan-01.md`](minh-chung/2026-12-08-BT-01-lan-01.md) | Triển khai B2 (Flyway `V10`, `booking_item`/`booked_seat`, `BT-02`) |
| 2026-12-08 | B2 | Hoàn thiện `V10`, tách `booking_item`/`booked_seat`, bỏ xóa vật lý `booking`, cài đặt JPA payment/event/refund adapters; chạy `mvn -B verify` PASS 143/143 trên Testcontainers PostgreSQL | Nostagi | [`2026-12-08-BT-02-lan-01.md`](minh-chung/2026-12-08-BT-02-lan-01.md) | Review ranh giới A/C và triển khai B3 (`BT-03`, `BT-04`) |
| 2026-12-08 | B3 | Hoàn thiện `PaymentService`, `JpaPaymentTransactionAdapter`, `PaymentController` (`POST`/`GET /payment`), `Clock`, OpenAPI (29 ops), Postman; `mvn -B clean verify` PASS 146/146 (`BT-03`, `BT-04`) | Nostagi | [`2026-12-08-BT-03-BT-04-lan-01.md`](minh-chung/2026-12-08-BT-03-BT-04-lan-01.md) | Triển khai B4 (Webhook inbox, late payment, reconciliation, `BT-05`–`BT-07`) |
| 2026-12-08 | B4 | Hoàn thiện `PaymentWebhookController`, `payment_event` inbox, late payment, `PaymentReconciliationJob`, OpenAPI (30 ops), Postman; `mvn -B verify` PASS 150/150 (`BT-05`–`BT-07`) | Nostagi | [`2026-12-08-BT-05-BT-06-BT-07-lan-01.md`](minh-chung/2026-12-08-BT-05-BT-06-BT-07-lan-01.md) | Triển khai B5 (`RefundWorker`, `BT-08`, `BT-09`, bàn giao) |
| 2026-12-08 | B5 | Hoàn thiện `RefundService`, `JpaRefundTransactionAdapter`, `RefundWorker`, `.env.example`, Postman; `mvn -B verify` PASS 152/152 (`BT-08`, `BT-09`) | Nostagi | [`2026-12-08-BT-08-BT-09-lan-01.md`](minh-chung/2026-12-08-BT-08-BT-09-lan-01.md) | Reviewer nghiệm thu B1–B5 & tích hợp A/C (`INT`) |
