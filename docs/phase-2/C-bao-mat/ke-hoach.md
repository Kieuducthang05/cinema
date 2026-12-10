# C · Chống lạm dụng và nâng bảo mật

Áp dụng [quyết định chung A/C và B](../07-quyet-dinh-chung-ac-b.md) khi thay đổi dữ liệu ghế, transaction, quota hoặc trạng thái booking.

Thêm hạn mức gọi API, hạn mức tạo Hold và xác minh email trước khi đặt. Rate limit đếm các request vào API. Quota Hold đếm các lượt giữ ghế tạo thành công. Hai giới hạn cần được kiểm thử độc lập.

## Trình tự triển khai

Nhánh tích hợp của phần C trên origin là `phase2-c`. Thực hiện C1 → C2 → C3 theo thứ tự dưới đây. Sau mỗi mốc, chạy các ca tương ứng, cập nhật báo cáo và bảng nghiệm thu, rồi commit và push lên nhánh trước khi chuyển sang mốc sau.

| Mốc | Công việc | Điều kiện hoàn thành |
| --- | --- | --- |
| C1 | Giới hạn theo email, IP và JWT cho login, tạo booking và chuẩn bị bộ đếm riêng cho resend. | CT-01–CT-03 kiểm tra vượt ngưỡng, dùng chung IP, qua cửa sổ, header giả và request đồng thời. Nối route resend trong C3. |
| C2 | Thêm lịch sử Hold độc lập với booking và khóa account trong giao dịch hiện có. | CT-04–CT-05 trên PostgreSQL kiểm tra tạo, bỏ, hết hạn, tranh chấp và rollback. Đối chiếu lại transaction và số migration khi tích hợp B2. |
| C3 | Xác minh email qua token dùng một lần, hàng đợi gửi bền vững và adapter mail; kiểm tra xác minh khi tạo Hold mới. | CT-06–CT-08 trên PostgreSQL và HTTP, bổ sung seed và OpenAPI, chạy toàn bộ `mvn verify`. |

Tại thời điểm lập kế hoạch, `origin/phase2-b` còn ở commit tài liệu chung `17e6b66`. C2 và C3 triển khai, kiểm thử trên giao dịch hiện có của phần C. Khi B2 có mã, dùng [thứ tự khóa và ranh giới giao dịch đã thống nhất](../07-quyet-dinh-chung-ac-b.md#5-transaction-và-thứ-tự-khóa) để ghép và chạy lại các ca liên quan trên nhánh tích hợp.

## C1 · Rate limit đăng nhập và đặt vé

| Route | Bộ đếm | Ngưỡng khởi đầu để nghiệm thu |
| --- | --- | --- |
| `POST /api/auth/login` | IP và email đã chuẩn hóa theo đúng `AccountService` | 20 yêu cầu/5 phút/IP và 5 yêu cầu/5 phút/email |
| `POST /api/bookings` | ID khách từ JWT và IP | 10 yêu cầu/phút/khách và 60 yêu cầu/phút/IP |
| Gửi lại email xác minh | ID khách từ JWT và giới hạn bổ sung theo IP nếu cần | 3 yêu cầu/giờ/khách |

Đây là cấu hình thử. Chốt ngưỡng deploy sau khi thử khách dùng chung mạng và tải hợp lệ. Khi một trong các giới hạn bị vượt, trả `429 Too Many Requests`, `Retry-After` theo giây và mã phân biệt `RATE_LIMITED` trong `application/problem+json`. Nếu nhiều bộ đếm chặn, `Retry-After` dùng thời gian cần để mọi giới hạn đang chặn được giải phóng.

1. Chặn login trước bước kiểm tra BCrypt, giữ cùng cách chuẩn hóa email như xác thực và giữ cùng phản hồi giữa email không tồn tại và sai mật khẩu. Dùng khóa bộ đếm đã băm nếu ghi vào kho dùng chung. Giữ mật khẩu và token ngoài log.
2. Đặt vé giới hạn theo người đã được xác thực. Chỉ dùng địa chỉ IP từ proxy đã cấu hình tin cậy. Trong luồng chạy trực tiếp, dùng địa chỉ kết nối. Áp dụng bộ đếm nguyên tử, TTL và giới hạn số khóa để tránh bộ nhớ tăng vô hạn.
3. Môi trường một instance có thể dùng bộ đếm trong ứng dụng. Môi trường nhiều instance cần bộ đếm dùng chung với thao tác nguyên tử. Ghi rõ hành vi khi kho bộ đếm không sẵn sàng trước khi bật profile dùng kho chung.
4. Cấu hình ngưỡng riêng cho test, sandbox và benchmark. Khi đo A, ghi rõ C đang bật theo profile nào. Cập nhật OpenAPI cho `429`, body và header.

## C2 · Hạn mức tạo Hold

Pha 1 giữ tối đa 8 ghế trong một Hold 10 phút và chỉ một đơn `PENDING` còn hiệu lực mỗi khách. Giữ các quy tắc này. Bổ sung hạn mức **3 Hold thành công trên mỗi tài khoản trong 30 phút trượt** làm cấu hình thử.

Một cách triển khai dùng một hàng khóa theo account và lịch sử `hold_created(account_id, booking_id, created_at)` có index theo account và thời gian. Trong transaction tạo Hold, khóa hàng theo account, đếm lượt thành công trong cửa sổ và từ chối khi đủ quota. Nếu còn lượt thì ghi booking, dòng ghế và lịch sử cùng transaction. Booking thua xung đột rollback cả quota. Nếu xóa booking lapsed hoặc abandoned, lịch sử quota vẫn cần tồn tại đến hết cửa sổ. Dọn lịch sử bằng chính sách lưu có đủ dữ liệu cho cửa sổ cấu hình.

- Bỏ, hết hạn hoặc bị hủy đơn vẫn tính lượt trong cửa sổ hiện tại. Khi hết cửa sổ, cho tạo Hold nếu mọi điều kiện khác hợp lệ.
- Trả `429` với mã `HOLD_QUOTA_EXCEEDED` và thời điểm thử lại từ lượt cũ nhất còn tính. `409` tiếp tục biểu diễn tranh ghế hoặc một Hold đang hoạt động.
- Dùng cùng timestamp khi kiểm tra thời hạn và ghi lượt. Thống nhất thứ tự khóa với B, đặc biệt khi hai thao tác chạm account, suất và booking. Người dùng vẫn có thể xem đơn, bỏ Hold hoặc xử lý thanh toán cho đơn đã tạo theo quyền hiện tại.

## C3 · Xác minh email

1. Thêm `email_verified_at` nullable và bảng token có account ID, hash token, hạn dùng và dấu đã dùng. Token ngẫu nhiên đủ entropy, dùng một lần và đề xuất hết hạn sau 30 phút.
2. Đăng ký tạo tài khoản và ghi yêu cầu gửi xác minh bền vững. Gửi qua adapter ngoài transaction lưu account. Chuẩn bị email giả lập trong dev/test. Nếu gửi lỗi, người dùng dùng resend và worker có thể gửi lại theo giới hạn. Bảo vệ token thô trong khâu chuyển mail, giảm thời gian lưu tạm và không log token.
3. Đề xuất `POST /api/auth/email-verification` nhận token. Trong một transaction, khóa hoặc cập nhật có điều kiện token còn hạn và chưa dùng, rồi đánh dấu account. Khi resend, quay vòng token và vô hiệu hóa token cũ trong cùng transaction. Tái sử dụng cơ chế rate limit cho resend.
4. Đề xuất `POST /api/me/email-verification/resend` yêu cầu CUSTOMER. Giữ response xác minh thất bại đồng nhất cho token sai/hết hạn/đã dùng. Ghi rõ phản hồi resend cho tài khoản đã xác minh.
5. Khi tạo Hold, đọc trạng thái xác minh từ DB theo account ID. Trả `403` với mã `EMAIL_NOT_VERIFIED` nếu chưa xác minh. Khách đã đăng nhập có thể dùng JWT hiện tại sau khi xác minh. Cập nhật `GET /api/me` để client biết cần hiển thị bước xác minh.
6. Với tài khoản pha 1, mặc định yêu cầu xác minh ở lần tạo Hold mới. Giữ quyền xem, thanh toán và xử lý các đơn đã tạo. Bổ sung migration và seed test để kịch bản k6 sau tích hợp có khách đã xác minh.

Chạy CT-01 đến CT-08. Kiểm thử HTTP với `AuthenticationApiTest` và `BookingApiTest`, đồng thời dùng PostgreSQL cho quota và tiêu thụ token cạnh tranh. Ghi cấu hình thử thực tế, kết quả trước/sau cửa sổ và hành vi tài khoản dùng chung IP. [Kịch bản kiểm thử](../05-kich-ban-kiem-thu.md)
