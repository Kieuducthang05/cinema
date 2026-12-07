# Báo cáo thực hiện C · Chống lạm dụng và nâng bảo mật

Báo cáo ghi những thay đổi thực tế và kết quả đã xác minh. Điền ngày, người thực hiện, commit và liên kết bằng chứng khi cập nhật. Trạng thái tổng hợp nằm trong [bảng theo dõi chung](../04-theo-doi-nghiem-thu.md).

## Thông tin cập nhật

| Trường | Giá trị |
| --- | --- |
| Lần cập nhật gần nhất | 2026-12-07 |
| Người phụ trách | Codex thực hiện trên nhánh C |
| Nhánh hoặc PR | `phase2-c` |
| Commit được kiểm thử | Xem tệp minh chứng theo từng mốc |
| Môi trường và cấu hình | Windows, Java 21, Maven, Docker và PostgreSQL 17 Testcontainers |

## C1 · Rate limit đăng nhập và đặt vé

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Đã bật rate limit login và tạo booking, có bộ đếm riêng cho resend. |
| File, API hoặc dữ liệu đã thay đổi | `ApiRateLimiter`, `AccountController`, cấu hình MVC, Problem Details và OpenAPI. |
| Quyết định thiết kế và lý do | Cửa sổ cố định theo khóa, kiểm tra nguyên tử trong một JVM, băm email đã chuẩn hóa. |
| PR và commit | Commit C1 trên nhánh `phase2-c`, truy theo [tệp minh chứng](minh-chung/2026-12-07-C1-lan-01.md). |
| Ca cần đối chiếu | CT-01, CT-02, CT-03 |
| Kết quả kiểm thử và ngày chạy | 2026-12-07 · 36/36 test PASS. Bộ đếm resend đạt ở C1 và route resend đạt trong [kiểm thử C3](minh-chung/2026-12-07-C3-lan-01.md). |
| Liên kết bằng chứng | [C1 · CT-01–CT-03](minh-chung/2026-12-07-C1-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chờ người duyệt. Kiểm tra cấu hình proxy trước khi dùng ở môi trường triển khai. |
| Bước tiếp theo và người nhận | Nhóm dự án đối chiếu tiêu chí khi nghiệm thu. |

## C2 · Hạn mức tạo Hold

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Đã áp dụng quota Hold trượt trên PostgreSQL và dọn lịch sử theo thời hạn lưu. |
| File, API hoặc dữ liệu đã thay đổi | Migration V10, transaction của `JpaBookingRepository`, cấu hình quota và OpenAPI booking. |
| Quyết định thiết kế và lý do | Khóa suất rồi khóa hàng account bằng FOR NO KEY UPDATE. Booking, ghế và lượt quota commit cùng giao dịch. |
| PR và commit | Commit C2 trên nhánh `phase2-c`, truy theo [tệp minh chứng](minh-chung/2026-12-07-C2-lan-01.md). |
| Ca cần đối chiếu | CT-04, CT-05 |
| Kết quả kiểm thử và ngày chạy | 2026-12-07 · 36/36 test PASS, có kiểm tra cạnh tranh và rollback trên PostgreSQL. |
| Liên kết bằng chứng | [C2 · CT-04–CT-05](minh-chung/2026-12-07-C2-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chờ nghiệm thu và chạy lại với giao dịch B2 sau khi tích hợp. |
| Bước tiếp theo và người nhận | Nhóm dự án đối chiếu tiêu chí khi nghiệm thu. |

## C3 · Xác minh email

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Đã thêm xác minh email, gửi lại mã và kiểm tra email trong giao dịch tạo Hold. |
| File, API hoặc dữ liệu đã thay đổi | V11, hai API xác minh, emailVerified ở GET /api/me, worker SMTP và seed k6. |
| Quyết định thiết kế và lý do | Token 256 bit dùng một lần. Bảng token lưu SHA-256. Outbox mã hóa AES-GCM, gửi sau commit. |
| PR và commit | Commit C3 trên nhánh `phase2-c`, truy theo [tệp minh chứng](minh-chung/2026-12-07-C3-lan-01.md). |
| Ca cần đối chiếu | CT-06, CT-07, CT-08 |
| Kết quả kiểm thử và ngày chạy | 2026-12-07 · 141/141 test Maven PASS. Kiểm tra bổ sung SMTP cục bộ, nâng cấp dữ liệu và seed đều đạt. |
| Liên kết bằng chứng | [C3 · CT-06–CT-08](minh-chung/2026-12-07-C3-lan-01.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chờ nghiệm thu. SMTP đã thử với trình nhận cục bộ, cấu hình relay môi trường triển khai cần kiểm chứng. |
| Bước tiếp theo và người nhận | Nhóm dự án đối chiếu tiêu chí khi nghiệm thu. |

## Nhật ký thực hiện

Thêm một dòng mỗi lần có thay đổi hoặc kết quả mới. Dùng link đến tệp trong `minh-chung/` nếu cần mô tả chi tiết.

| Ngày | Mã việc | Việc đã làm và kết quả | Người thực hiện | PR hoặc bằng chứng | Việc còn lại |
| --- | --- | --- | --- | --- | --- |
| 2026-12-07 | C1 | Đã bật rate limit login và tạo booking, có bộ đếm riêng cho resend. | Codex | [Minh chứng](minh-chung/2026-12-07-C1-lan-01.md) | Chờ người duyệt. Kiểm tra cấu hình proxy trước khi dùng ở môi trường triển khai. |
| 2026-12-07 | C2 | Đã áp dụng quota Hold trượt trên PostgreSQL và dọn lịch sử theo thời hạn lưu. | Codex | [Minh chứng](minh-chung/2026-12-07-C2-lan-01.md) | Chờ nghiệm thu và chạy lại với giao dịch B2 sau khi tích hợp. |
| 2026-12-07 | C3 | Đã thêm xác minh email, gửi lại mã và kiểm tra email trong giao dịch tạo Hold. | Codex | [Minh chứng](minh-chung/2026-12-07-C3-lan-01.md) | Chờ nghiệm thu. SMTP đã thử với trình nhận cục bộ, cấu hình relay môi trường triển khai cần kiểm chứng. |
