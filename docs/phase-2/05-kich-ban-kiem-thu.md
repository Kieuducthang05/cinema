# Kịch bản kiểm thử nghiệm thu pha 2

Chạy trên database PostgreSQL dùng cho test. Tạo ít nhất hai khách đã xác minh, một khách chưa xác minh, hai suất cùng phòng với giá khác nhau và nhóm ghế trống, giữ, bán. Dùng đồng hồ kiểm soát được cho ca hết hạn và cửa sổ quota. Với test cạnh tranh, đồng bộ hai request tại điểm bắt đầu và kiểm tra DB sau khi cả hai hoàn tất. Dùng adapter giả để điều khiển lỗi và sandbox để xác nhận khả năng tích hợp thật.

Chạy `./mvnw verify` từ repo Cinema với Docker đang chạy cho Testcontainers. Trên PowerShell dùng `.\mvnw.cmd verify`. Với ca hiệu năng, dùng [hướng dẫn load test](../../loadtest/README.vi.md). Ghi commit, profile, câu lệnh, thời điểm và đường dẫn output trong [biên bản](06-bien-ban-ban-giao.md).

## A · Truy vấn, cache và cạnh tranh

| Ca | Chuẩn bị và thao tác | Kết quả bắt buộc và bằng chứng |
| --- | --- | --- |
| AT-01 | Chạy mã gốc theo bộ seed và step đã chọn, lặp cùng cấu hình | Có kết quả thô, phiên bản công cụ, commit, ngưỡng cải thiện và độ dao động baseline |
| AT-02 | Hai khách đồng thời giữ cùng ghế. Lặp với đơn nhiều ghế có một ghế đã bị giữ | Một `201`, một `409` trong ca cùng ghế. Không có dòng ghế trùng hoặc booking ghi một phần |
| AT-03 | Cố đặt tập ghế có ghế bị giữ và ghế trống. Thử thêm trường hợp bên thắng vừa nhả ghế trước khi đọc lại | `409`, danh sách chỉ chứa ghế thuộc request và đang bị chiếm. Danh sách rỗng hợp lệ nếu ghế vừa được nhả. SQL dùng bộ ID yêu cầu |
| AT-04 | Làm nóng cache bằng suất A, xem suất B cùng phòng khác giá. Thay trạng thái ghế và đưa một Hold tới đúng thời điểm hết hạn | ID/thứ tự/loại ghế đúng, giá theo từng suất, trạng thái đọc mới. Đến hạn Hold thì ghế khả dụng nếu chưa có người mới giữ |
| AT-05 | Luồng ghi phòng hợp lệ thay đổi hoặc xóa phòng. So cache rỗng và cache đã nóng. Kiểm tra rollback thao tác ghi | Sau commit, request sau thấy sơ đồ mới hoặc lỗi tài nguyên phù hợp. Không lộ dữ liệu chưa commit. Dung lượng cache không vượt giới hạn đã cấu hình |
| AT-06 | Chạy bản A trên cùng mức tải, seed và cấu hình với AT-01 | Mục tiêu đo đã chốt đạt, có p95 và throughput từng scenario, số liệu SQL mục tiêu và đối chiếu không trùng ghế. Ghi rõ nhiễu, dropped và lỗi ngoài dự kiến |

## B · Trạng thái thanh toán và hoàn tiền

| Ca | Chuẩn bị và thao tác | Kết quả bắt buộc và bằng chứng |
| --- | --- | --- |
| BT-01 | Kiểm tra hợp đồng adapter và quyền sandbox từng thao tác | Có cấu hình mẫu, mã tham chiếu duy nhất, cách kiểm chữ ký, tra cứu, thu và hoàn VND. Ghi phương án retry do cổng hỗ trợ |
| BT-02 | Nâng cấp DB có đơn PENDING, CONFIRMED và REFUNDED pha 1. Chạy tạo DB rỗng riêng. Dọn Hold mới đã có attempt | Migration thành công cả hai đường. Giá và lịch sử giữ được. Đơn pha 1 không tạo lệnh hoàn thật. Ghế hết hạn được nhả và có thể đặt lại |
| BT-03 | Chủ đơn gọi POST hai lần và đồng thời. Khách khác gọi POST/GET với cùng ID | Một attempt và cùng mã cổng. Khách khác `404`. Giá khớp snapshot. Cùng khoản thu xuất hiện một lần ở DB |
| BT-04 | Adapter tạo giao dịch ở cổng rồi giả lập mất phản hồi. Gửi lại POST và chạy đối soát | Tái dùng mã cũ, trả được trạng thái hoặc URL phù hợp. Không mở attempt có khả năng thu tiền thứ hai |
| BT-05 | Gửi sự kiện hợp lệ lặp, sự kiện cũ sau thành công, ID sự kiện khác cho cùng khoản thu. Gửi thêm chữ ký sai, số tiền/currency/tham chiếu sai trên đơn chưa thu | Một lần xác nhận và SOLD. Event lặp/cũ không sinh giao dịch hay lùi trạng thái. Sự kiện sai không xác nhận đơn. Kiểm tra HTTP và hàng DB |
| BT-06 | Webhook đến đúng ranh giới hết hạn hoặc sau khi ghế đã được giữ bởi khách B. Lặp với chủ đơn A đã bỏ Hold | Đơn A giữ được dấu vết thu và một yêu cầu hoàn. Đơn của B và ghế B giữ nguyên. So amount thu và hoàn |
| BT-07 | Cho webhook đã thu và admin hủy suất chạy song song, lặp cả hai thứ tự hoàn tất | Suất CANCELLED, khoản đã thu có đúng một refund request, không có đơn CONFIRMED bị bỏ sót. Không còn Hold chờ chiếm ghế |
| BT-08 | Cổng hoàn thành hoàn tiền nhưng worker mất phản hồi rồi chạy lại. Thử cả worker dừng sau khi claim | Đọc lại mã hoàn cũ hoặc phục hồi claim. Một lần hoàn, trạng thái trong API/DB khớp đối soát. Trạng thái chỉ thành công sau xác nhận |
| BT-09 | Thanh toán một booking ở sandbox rồi hủy suất, theo dõi đến hoàn thành | Có ID thu, ID hoàn, số tiền khớp và chuỗi trạng thái trên sandbox cùng bằng chứng API/DB đã che dữ liệu nhạy cảm |

## C · Rate limit, quota và xác minh email

| Ca | Chuẩn bị và thao tác | Kết quả bắt buộc và bằng chứng |
| --- | --- | --- |
| CT-01 | Đăng nhập dưới ngưỡng, gửi quá ngưỡng theo email/IP, sau đó đi qua cửa sổ | Dưới ngưỡng giữ phản hồi login hiện có. Vượt ngưỡng trả `429`, Retry-After hợp lệ. Sau cửa sổ login hoạt động |
| CT-02 | Gửi nhiều request đặt vé bằng cùng JWT, sau đó dùng nhiều khách chung IP. Đổi IP hoặc thử từ khách hợp lệ độc lập | Ngưỡng khách và IP hoạt động theo cấu hình. Khách hợp lệ chưa vượt ngưỡng vẫn đặt được. Chèn forwarded header từ kết nối không tin cậy không đổi bucket |
| CT-03 | Đồng thời gửi nhiều request vào bucket còn một lượt và thử giới hạn resend riêng | Số request qua bộ đếm không vượt phần còn lại. Login, đặt vé và resend có bucket riêng và đúng định dạng lỗi |
| CT-04 | Trong cửa sổ quota, tạo rồi bỏ Hold liên tiếp đến hết quota. Chuyển đồng hồ qua cửa sổ | Hold bị bỏ vẫn tính lượt. Lượt vượt trả `429 HOLD_QUOTA_EXCEEDED`. Sau cửa sổ tạo được Hold nếu ghế còn trống |
| CT-05 | Đồng thời tạo Hold ở lượt quota cuối. Tạo request lỗi do tranh ghế hoặc lỗi lưu và chạy lại | Một lượt thành công tối đa, không có bản ghi quota của booking rollback. Một khách vẫn chỉ có tối đa một Hold còn hiệu lực |
| CT-06 | Đăng ký, login, thử giữ ghế trước xác minh. Dùng email test xác minh rồi thử lại cùng JWT | Trước xác minh nhận `403 EMAIL_NOT_VERIFIED`, sau đó giữ ghế được. API tài khoản hiển thị trạng thái đúng |
| CT-07 | Kiểm tra token hết hạn, dùng lại, hai request dùng cùng token, resend rồi dùng token trước đó | Chỉ một lần xác minh thành công. Token cũ hết quyền, resend vượt ngưỡng nhận `429`. Không ghi token thô vào log |
| CT-08 | Dùng khách cũ chưa xác minh có booking pha 1. Thử tạo Hold mới, xem và xử lý booking cũ theo trạng thái | Hold mới bị chặn trước xác minh. Booking cũ đọc được, các thao tác được phép vẫn dùng được |

## Tích hợp và bàn giao

| Ca | Chuẩn bị và thao tác | Kết quả bắt buộc và bằng chứng |
| --- | --- | --- |
| IT-01 | Chạy full verify trên commit bàn giao, chạy migration trên DB rỗng và bản sao dữ liệu pha 1, kiểm tra OpenAPI | Log CI/verify PASS. OpenAPI đúng route, trạng thái, body và header thực tế. ArchitectureTest vẫn đạt |
| IT-02 | Xác minh email, giữ ghế, mở checkout, nhận webhook, xem SOLD, gửi lại webhook, hủy suất và chờ hoàn | Đi được đầu cuối. Đối chiếu mỗi booking có đúng khoản thu/hoàn, một lần giữ ghế thành công và không trùng ghế |
| IT-03 | Chạy tranh ghế và vượt quota riêng. Chạy phép đo tích hợp với seed đã xác minh và profile đã ghi | Kiểm tra A/C đều đúng. Báo cáo phân biệt `409` dự kiến, `429` do hạn mức và lỗi ngoài kỳ vọng |

Ở mỗi lần thử lại, giữ kết quả cũ để truy nguyên. Gắn kết quả mới vào đúng commit và ghi lý do đổi từ FAIL sang PASS.
