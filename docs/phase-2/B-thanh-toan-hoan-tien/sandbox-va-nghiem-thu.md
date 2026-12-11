# Hợp đồng SePay và nghiệm thu còn mở

Đối chiếu tài liệu chính thức ngày 11/12/2026. Mock cũ dùng payload/endpoint tự đặt, chưa chứng minh tích hợp thật.

## Hợp đồng đã sửa

- Checkout là form URL-encoded POST trên host pay-sandbox.sepay.vn, chữ ký HMAC-SHA256 Base64 theo thứ tự trường quy định. Không tự theo redirect; chỉ nhận Location /v1/checkout cùng origin rồi lưu/trả URL cho client.
- REST dùng host pgapi-sandbox.sepay.vn và Basic Auth merchant ID/API secret. Tra cứu /v1/order/detail/{order_invoice_number}, đối chiếu invoice, số tiền VND nguyên và giao dịch PAYMENT/APPROVED trong data. 404 giữ UNKNOWN để tránh mở khoản thu khác khi chưa chắc chắn.
- IPN xác thực constant-time bằng X-Secret-Key với khóa riêng, đọc notification_type/order/transaction. Dedup ID dựa trên loại sự kiện và UUID đơn/giao dịch, không dùng timestamp gửi lại. Không lưu dữ liệu thẻ/khách hàng. TRANSACTION_VOID không xác nhận khoản thu hoặc báo refund thành công.
- 429/5xx retry cùng reference; timeout giữ UNKNOWN. Có timeout kết nối/đọc; không đưa response/header nhạy cảm vào thông báo lỗi.

Nguồn: [Sandbox](https://developer.sepay.vn/vi/cong-thanh-toan/sandbox), [form/chữ ký](https://developer.sepay.vn/vi/cong-thanh-toan/API/don-hang/form-thanh-toan), [tra cứu](https://developer.sepay.vn/vi/cong-thanh-toan/API/don-hang/chi-tiet-don-hang), [IPN/hai khóa](https://developer.sepay.vn/vi/cong-thanh-toan/IPN).

## Hoàn tiền thật

Không dùng endpoint /v1/refunds tự đặt trong adapter cũ. Payment Gateway có [void thẻ trước quyết toán](https://developer.sepay.vn/vi/cong-thanh-toan/API/giao-dich/huy-giao-dich); đây không phải hoàn toàn phần cho mọi khoản thu.

[Hoàn tiền API v2](https://developer.sepay.vn/vi/sepay-api/v2/hoan-tien/hoan-tien-giao-dich) thuộc SePay API/VA, dùng Bearer token, ID giao dịch thu hộ và điều kiện tài khoản riêng. Không trộn ID Gateway với ID VA hoặc thay refund bằng void/chuyển tiền tùy ý.

Chưa có merchant/hợp đồng refund được xác minh: adapter Gateway trả FAILED với mã SEPAY_PG_REFUND_REQUIRES_MANUAL_REVIEW; trạng thái cho người vận hành đọc, không báo SUCCEEDED giả. Worker vẫn được kiểm thử đầy đủ với FakePaymentAdapter. Để đóng B5 thật cần SePay xác nhận hợp đồng refund phù hợp hoặc nhóm chốt provider khác hỗ trợ sandbox thu, hoàn và tra cứu idempotent.

## Checklist khi có sandbox

1. Chủ việc tạo/kích hoạt merchant sandbox, lưu API secret và IPN secret riêng qua biến môi trường. Không gửi khóa qua chat/Git/bằng chứng.
2. Cấu hình IPN HTTPS công khai và chạy loadtest/b/sandbox_probe.py.
3. Tài khoản đã xác minh giữ ghế, gọi POST payment, mở checkoutUrl và hoàn tất giao dịch giả lập trên sandbox. Redirect không xác nhận đơn.
4. Lưu invoice/attempt và ID giao dịch đã che; đối chiếu IPN thật, GET payment và API tra cứu. Gửi lại IPN kiểm tra dedup; không ghi header xác thực.
5. Kiểm tra tiền đến trễ/hủy suất sau thu: đúng một refund_request, nhả ghế và giữ lịch sử. Chỉ ghi hoàn thành thật sau khi provider xác nhận và tra cứu lại được kết quả hoàn.
6. Chạy regression, gắn kết quả và người duyệt. Giữ B1/B5 Chờ nghiệm thu khi chưa có bằng chứng sandbox/refund.

Người dùng chọn giữ SePay và chờ xác minh hợp đồng hoàn tiền; chưa đổi provider. Người dùng xác nhận chưa có tài khoản sandbox: thu/hoàn thật **CHƯA CHẠY**, không phải PASS. [Hướng dẫn tải/Redis](../../../loadtest/b/README.vi.md).
