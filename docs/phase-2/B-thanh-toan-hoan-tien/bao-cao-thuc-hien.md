# Báo cáo thực hiện B · Thanh toán và hoàn tiền thực

Báo cáo ghi những thay đổi thực tế và kết quả đã xác minh. Điền ngày, người thực hiện, commit và liên kết bằng chứng khi cập nhật. Trạng thái tổng hợp nằm trong [bảng theo dõi chung](../04-theo-doi-nghiem-thu.md).

## Thông tin cập nhật

| Trường | Giá trị |
| --- | --- |
| Lần cập nhật gần nhất | 2026-12-08 |
| Người phụ trách | Đang thực hiện (nhánh `phase2-b`) |
| Nhánh hoặc PR | `phase2-b` |
| Commit được kiểm thử | `17e6b66` (working tree chưa commit) |
| Môi trường và cấu hình | Windows 11, Java 21, `PAYMENT_PROVIDER=fake`, `workers.enabled=false`, `redis.enabled=false` |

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
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | BT-02, BT-06 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## B3 · Khởi tạo và đọc trạng thái thanh toán

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | BT-03, BT-04 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## B4 · Webhook và đối soát

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | BT-05, BT-06, BT-07 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## B5 · Worker hoàn tiền và demo sandbox

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | BT-07, BT-08, BT-09 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## Nhật ký thực hiện

Thêm một dòng mỗi lần có thay đổi hoặc kết quả mới. Dùng link đến tệp trong `minh-chung/` nếu cần mô tả chi tiết.

| Ngày | Mã việc | Việc đã làm và kết quả | Người thực hiện | PR hoặc bằng chứng | Việc còn lại |
| --- | --- | --- | --- | --- | --- |
| 2026-12-08 | B1 (và cơ sở B2) | Hoàn thiện `PaymentGateway`, `FakePaymentAdapter`, `PaymentConfig`, `payment-provider-contract.md`, bổ sung B2 repository ports; chạy `BT-01` + `ArchitectureTest` + `OpenApiContractTest` PASS (39/39) | Nostagi | [`2026-12-08-BT-01-lan-01.md`](minh-chung/2026-12-08-BT-01-lan-01.md) | Triển khai B2 (Flyway `V10`, `booking_item`/`booked_seat`, `BT-02`) |
