# Bộ tài liệu triển khai pha 2 của Cinema Booking API

Phạm vi theo mục 5 của [Tổng quan dự án](../tong-quan-du-an-pha-2.vi.md). Mốc mã đối chiếu là `736f0f4` trong dự án Cinema Booking API. Bộ này dùng để mở issue, triển khai và nghiệm thu ba hạng mục đã chọn.

| Tài liệu | Dùng khi nào |
| --- | --- |
| [A · Tối ưu đặt và xem ghế](A-toi-uu-ghe/README.md) | Đo baseline, sửa truy vấn, cache sơ đồ, kiểm tra cạnh tranh |
| [B · Thanh toán và hoàn tiền thực](B-thanh-toan-hoan-tien/README.md) | Chọn sandbox, viết hợp đồng adapter, làm webhook, đối soát và hoàn tiền |
| [C · Chống lạm dụng và nâng bảo mật](C-bao-mat/README.md) | Cấu hình rate limit, hạn mức Hold và xác minh email |
| [Bảng theo dõi công việc](04-theo-doi-nghiem-thu.md) | Gán người phụ trách, lưu PR và bằng chứng, xác định việc còn thiếu |
| [Kịch bản kiểm thử nghiệm thu](05-kich-ban-kiem-thu.md) | Chuẩn bị dữ liệu, chạy test, so kết quả HTTP, DB và sandbox |
| [Mẫu biên bản bàn giao](06-bien-ban-ban-giao.md) | Chốt theo commit cho từng mốc và ghi danh sách việc còn mở |

## Quyết định đã chốt

[Quyết định chung A/C và B](07-quyet-dinh-chung-ac-b.md) quy định trạng thái, thời hạn, khóa, API và tương thích dữ liệu cũ. B bổ sung cổng sandbox vào B1.

## Bắt đầu cùng nhau

1. Mở **A1** để đo baseline, **B1** để chốt sandbox và **C1** để triển khai rate limit. Gán người thực hiện và người duyệt trong bảng theo dõi.
2. Trước khi B/C cùng sửa luồng đặt vé, thống nhất trạng thái booking, thứ tự khóa và migration. B quản lý vòng đời Hold khi thanh toán. C ghi quota trong cùng transaction tạo Hold. A giữ truy vấn trạng thái ghế tương thích với vòng đời mới.
3. Dùng cùng mã việc trong issue, PR và biên bản. Ví dụ issue A2 gắn kết quả AT-03 và AT-04 từ bộ test. Bảng theo dõi là nơi cập nhật trạng thái tổng hợp.
4. Chạy nghiệm thu trên commit định bàn giao. Các mẫu khởi tạo với trạng thái **Chưa có bằng chứng**, nghĩa là nhóm còn cần gắn kết quả để xác nhận tiến độ.

## Thông tin triển khai và cấu hình khởi đầu

| Lựa chọn | Mặc định đề xuất | Chỗ cập nhật |
| --- | --- | --- |
| Mục tiêu hiệu năng A | Chốt mức cải thiện sau khi đo A1. Khi đo lại dùng cùng tập dữ liệu, mức tải và tiêu chuẩn baseline | Issue A1 và biên bản |
| Cổng thanh toán | Một sandbox có tạo giao dịch VND, xác minh webhook, tra cứu và hoàn tiền toàn phần | Issue B1 |
| Tiền về muộn | Đã chốt xử lý theo thời điểm sau khi lấy đủ khóa. Sau hạn Hold, hủy đơn/suất hoặc suất bắt đầu thì ghi khoản thu và hoàn toàn bộ | Quyết định chung, mục 2 |
| Ngưỡng C | Dùng cấu hình thử trong tài liệu C. Chốt ngưỡng demo sau khi thử luồng khách hợp lệ và nhiều khách cùng mạng | Issue C1/C2 |
| Email cũ | Khách đăng ký trước migration cần xác minh trước Hold mới. Giữ quyền xử lý booking đã tạo | Issue C3 |

Mỗi thư mục A/B/C có kế hoạch, báo cáo thực hiện và nơi lưu bằng chứng. Cập nhật báo cáo trong phần tương ứng rồi gắn liên kết vào bảng theo dõi chung. Thư mục này được tổ chức để lưu tại `docs/phase-2/` của dự án Cinema Booking API.
