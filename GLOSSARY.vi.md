# Cinema Booking

[English](GLOSSARY.md) | Tiếng Việt

Backend cho một chuỗi rạp chiếu phim: Admin công bố phim nào chiếu ở đâu, khách hàng đặt ghế cho một suất chiếu cụ thể.

## Thuật ngữ

### Danh mục

**Rạp**:
Một địa điểm thực tế của chuỗi, xác định bằng tên và địa chỉ.
_Tránh dùng_: chi nhánh, cụm rạp

**Phòng chiếu**:
Một phòng chiếu phim thuộc đúng một rạp, có sơ đồ ghế cố định.
_Tránh dùng_: phòng, rạp

**Ghế**:
Một vị trí cố định trong phòng chiếu, xác định bằng chữ cái của hàng và số ghế (ví dụ `C7`), có một loại ghế.
_Tránh dùng_: chỗ ngồi

**Loại ghế**:
Hạng của ghế (Standard, VIP hoặc Couple), quyết định giá của ghế. Ghế Couple là một đơn vị bán cho hai người.
_Tránh dùng_: hạng ghế

**Phim**:
Một bộ phim mà chuỗi rạp có thể chiếu, với thời lượng đã biết.

**Suất chiếu**:
Một lần chiếu đã lên lịch của một phim, trong một phòng chiếu, vào một giờ bắt đầu cụ thể.
_Tránh dùng_: lịch chiếu, buổi chiếu

**Cancelled**:
Suất chiếu được Admin hủy trước khi kết thúc. Lý do hủy vẫn tra cứu được và phòng có thể nhận suất thay thế. Đơn Pending chuyển sang CANCELLED và nhả ghế. Với đơn đã thanh toán, xem mục Confirmed bên dưới.

**Lý do hủy**:
Lý do một suất chiếu bị Cancelled: một trong Equipment Failure, Power Outage, Emergency hoặc Other, kèm ghi chú. Other bắt buộc có ghi chú, các lý do còn lại có thể bỏ trống. Khách hàng thấy lý do này trên suất chiếu đã bị hủy.

**Giá gốc**:
Giá của ghế Standard trong một suất chiếu; giá ghế VIP và Couple được tính từ giá gốc cộng phụ phí cố định.
_Tránh dùng_: giá vé

### Đặt vé

**Đơn đặt vé**:
Việc một khách hàng đặt một hoặc nhiều ghế cho một suất chiếu. Đơn bắt đầu ở Pending và chuyển sang Confirmed khi đã thanh toán.
_Tránh dùng_: vé, đơn hàng

**Hold**:
Quyền giữ ghế có thời hạn của một đơn Pending; khi Hold hết hạn, các ghế được trả lại.
_Tránh dùng_: khóa ghế

**Pending**:
Đơn đang chờ thanh toán và giữ ghế trong thời hạn Hold. Khi khách bỏ đơn còn lưu ở PENDING, ghế được nhả và lịch sử đơn cùng giá ghế vẫn tra cứu được.

**Expired**:
Đơn Pending có Hold đã hết hạn. Đơn không thể thanh toán nữa và không còn giữ ghế.

**Confirmed**:
Đơn đã thanh toán. Khi rạp hủy suất, đơn qua cổng chuyển sang CANCELLED. Hệ thống lập yêu cầu hoàn cho giao dịch thu tiền thành công. Khách theo dõi tiến độ qua API thanh toán.

**Refunded**:
Trạng thái đơn cũ dùng cho thanh toán giả lập pha 1 khi hủy suất. Với đơn qua cổng, yêu cầu hoàn có trạng thái riêng và chuyển sang SUCCEEDED khi có xác nhận hoàn tiền.

### Con người

**Tài khoản**:
Danh tính đăng nhập (email và mật khẩu) của một khách hàng hoặc một Admin; role cho biết đó là ai.
_Tránh dùng_: người dùng, hồ sơ

**Khách hàng**:
Người đã đăng ký và đặt ghế cho các suất chiếu.
_Tránh dùng_: người dùng, thành viên

**Admin**:
Nhân viên quản lý rạp, phòng chiếu, phim và suất chiếu. Admin được tạo từ bên ngoài hệ thống, không bao giờ tự đăng ký.
_Tránh dùng_: quản lý, nhân viên vận hành
