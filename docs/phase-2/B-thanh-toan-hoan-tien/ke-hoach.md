# B · Thanh toán và hoàn tiền thực

Tích hợp một cổng thanh toán cho VND, dùng sandbox để nghiệm thu. Dùng trang thanh toán của cổng. `BookingService.pay` hiện xác nhận Hold ngay, còn `JpaShowtimeRepository.cancel` đổi trạng thái đơn trực tiếp khi hủy suất. Cả hai đường xử lý sẽ đổi trong mục B.

## B1 · Chọn sandbox và định nghĩa adapter

- Kiểm tra sandbox tạo checkout có mã tham chiếu duy nhất, xác minh webhook, tra cứu giao dịch và hoàn toàn phần. Ghi cách retry an toàn cho cả thu lẫn hoàn và cách phân biệt giao dịch đang chờ, kết quả cuối và dữ liệu chưa rõ. Ưu tiên nhà cung cấp hỗ trợ tra cứu theo mã cục bộ đã gửi.
- Định nghĩa port tạo checkout, tra cứu khoản thu, yêu cầu hoàn, tra cứu hoàn và quy tắc chuẩn hóa sự kiện. Dùng adapter giả trả kết quả xác định để test lỗi và retry. Cấu hình thông tin sandbox và khóa xác minh qua môi trường.
- Chính sách đề xuất cho pha này dùng **thời điểm transaction xác nhận ghế trong hệ thống** để kiểm tra Hold. Nếu tại thời điểm đó Hold đã hết, đơn đã hủy hoặc suất đã hủy, ghi nhận đã thu rồi hoàn tiền. Dùng đồng hồ test để kiểm tra chính xác ranh giới `now == expiresAt`. Chốt chính sách này trong issue B1 trước khi làm UI và sandbox.

## B2 · Migration và vòng đời booking

| Dữ liệu | Thông tin cần lưu và quy tắc |
| --- | --- |
| `payment_attempt` | FK đến booking, provider, mã tham chiếu nội bộ duy nhất, ID phía cổng duy nhất trong provider khi có, số tiền chốt từ đơn, currency, trạng thái và timestamp. Unique có điều kiện để một đơn chỉ có một attempt còn khả năng thu tiền hoặc đã thu |
| `payment_event` | Provider, event ID, tham chiếu attempt, loại, thời điểm nhận và kết quả xử lý. Unique theo provider và event ID. Cổng thiếu event ID cần quy tắc định danh ổn định theo hợp đồng sandbox |
| `refund_request` | FK đến khoản thu, mã hoàn ổn định, số tiền VND, lý do, trạng thái, số lần retry, thời điểm thử lại và ID hoàn từ cổng. Một yêu cầu hoàn toàn phần mỗi khoản thu |
| Booking và ghế | Lưu lịch sử đơn có attempt bằng trạng thái phù hợp. Tách snapshot ghế/giá khỏi dòng đang chiếm ghế nếu cần xóa dòng chiếm khi nhả Hold. Giữ các ràng buộc xác nhận đúng ghế của đúng suất |

Chọn tên trạng thái cụ thể trước migration. Mô hình đề xuất cho attempt là `CREATED → PENDING → SUCCEEDED/FAILED/EXPIRED`, có trạng thái chưa rõ khi mất phản hồi. Khóa attempt ở nhóm còn khả năng thu hoặc chưa đối chiếu. Chỉ chuyển sang failed/expired cuối khi cổng xác nhận trạng thái đó. Refund có `REQUESTED → PROCESSING → SUCCEEDED`, lưu lỗi và thời điểm thử lại. Booking vẫn thể hiện vòng đời vé. Trạng thái hoàn tiền phản ánh kết quả đã đối soát từ cổng.

- Dùng migration Flyway mới, không sửa V1–V9. Xác định cách đọc đơn `CONFIRMED` và `REFUNDED` pha 1 không có giao dịch cổng. Không tạo lệnh hoàn tiền thật cho dữ liệu thanh toán giả.
- Rà bốn luồng có thể xóa booking: dọn Hold lapsed khi đặt, khách bỏ đơn, admin hủy suất và admin xóa suất. Giữ được dữ liệu của mọi attempt đã tạo. Nếu lưu lịch sử tạo FK cản xóa suất, trả lỗi xung đột rõ ràng và giữ suất để tra cứu.
- Khi hết hạn/bỏ đơn, chuyển trạng thái và nhả ghế trong cùng commit. Đơn giữ ghế hết hạn không cản quota một Hold còn hiệu lực. Cập nhật truy vấn dọn, index bảo vệ `PENDING` và truy vấn occupancy cùng nhau. Kiểm tra tạo mới từ DB rỗng và nâng cấp DB có dữ liệu pha 1.

## B3 · API khởi tạo và trạng thái

| API đề xuất | Hành vi |
| --- | --- |
| `POST /api/bookings/{id}/payment` | Xác thực CUSTOMER và quyền sở hữu. Hold còn hiệu lực, suất hợp lệ thì tạo attempt hoặc trả attempt hiện tại. `201` khi tạo, `200` khi trả lại. Nếu chỉ mới ghi yêu cầu và đang chuẩn bị checkout, response có trạng thái chờ và client có thể poll |
| `GET /api/bookings/{id}/payment` | Đọc trạng thái thu và hoàn, ID attempt và URL checkout nếu còn hợp lệ. Đơn người khác trả `404` |
| `POST /api/payments/webhook/{provider}` | Route riêng cho nhà cung cấp. Xác minh theo hợp đồng cổng trước khi xử lý và chỉ ACK sau commit hoặc sau khi lưu bền vững vào inbox để xử lý. Response tuân theo hợp đồng cổng |

- Lấy số tiền và currency từ booking đã chốt. Không nhận giá do client gửi. Commit attempt và mã tham chiếu trước khi gọi cổng. Gọi HTTP ngoài DB transaction. Hai lần POST đồng thời phải lấy lại cùng attempt. Xử lý va chạm unique sau rollback bằng lần đọc mới.
- Gọi cổng với cùng mã khi timeout. Tra cứu mã cũ trước khi mở attempt khác. Không để phản hồi tạo checkout đến muộn ghi đè kết quả webhook đã thành công.
- Cập nhật OpenAPI và client dùng payment endpoint vì pha 1 trả về booking xác nhận ngay. Redirect về trang kết quả chỉ dẫn khách đọc trạng thái.

## B4 · Webhook, xác nhận và đối soát

1. Xác minh chữ ký trên dữ liệu theo yêu cầu cổng. Đối chiếu tài khoản nhận, mã provider, mã nội bộ, amount và currency. Thiếu dữ liệu hoặc data không khớp cần lưu lý do phù hợp và tra cứu khi cần.
2. Trong một DB transaction, khử trùng event và ghi chuyển trạng thái bằng cập nhật có điều kiện. Sự kiện cũ hoặc lặp không làm lùi trạng thái. Hai event khác ID cho cùng khoản thu cũng chỉ xác nhận đơn một lần. Cùng một thứ tự khóa cho mọi luồng ghi, đề xuất suất → booking → attempt → refund. Rà cùng luồng dọn Hold và quota để tránh trật thứ tự.
3. Khi cổng xác nhận đã thu, kiểm tra lại Hold, trạng thái suất và đúng ghế. Nếu hợp lệ thì xác nhận booking và chuyển ghế sang SOLD. Nếu không hợp lệ thì lưu khoản thu và tạo refund request trong cùng commit. Ghế đã được khách khác giữ tiếp tục thuộc booking mới.
4. Tạo job đối soát các attempt chờ lâu hoặc có kết quả mâu thuẫn. Tra cứu ở ngoài transaction rồi đưa kết quả vào cùng luồng chuyển trạng thái. Ghi log bằng ID nội bộ và ID cổng. Giữ khóa, token, dữ liệu thẻ và dữ liệu cá nhân ngoài log.

## B5 · Hoàn tiền và demo sandbox

- Admin hủy suất qua `POST /api/showtimes/{id}/cancellation`. Trong DB transaction, đặt suất thành CANCELLED, nhả đơn chờ và tạo yêu cầu hoàn cho khoản đã thu. Callback thu đến sau cùng đi qua quy tắc hoàn tiền ở B4.
- Worker nhận refund request bằng một lần claim nguyên tử có thời hạn hoặc trạng thái có thể phục hồi. Commit claim, gọi cổng ngoài DB transaction và ghi kết quả. Dùng cùng mã hoàn khi thử lại. Nếu mất phản hồi, tra cứu giao dịch hoàn trước khi thử lại. Thất bại có lịch retry giới hạn và trạng thái cho người vận hành xem.
- Chỉ báo hoàn tất sau khi cổng xác nhận. Với đơn xác nhận bị hủy, có thể hiển thị đang hoàn qua trạng thái refund riêng. Trả trạng thái đang hoàn hoặc thất bại trong API trạng thái.
- Chạy BT-01 đến BT-09. Giữ ID giao dịch sandbox đã che dữ liệu nhạy cảm, kết quả tra cứu, trạng thái trước/sau và kết quả retry. Chuẩn bị một đơn đã thu rồi hủy suất và một đơn thu sau khi Hold hết. [Kịch bản kiểm thử](../05-kich-ban-kiem-thu.md)

Mã cần đọc nằm trong `BookingController`, `BookingService`, `BookingEntityRepository`, `JpaBookingRepository`, `ShowtimeEntityRepository`, `JpaShowtimeRepository` và `SecurityConfig`. Giữ nghiệp vụ và port trong `business`, HTTP trong `api`, lưu trữ trong `persistence` và cấu hình adapter ở rìa ứng dụng.
