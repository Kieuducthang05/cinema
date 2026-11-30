# Quyết định triển khai chung cho A C và B

Áp dụng từ ngày 01/12/2026 cho Cinema Booking API, theo phạm vi A/B/C tại [tổng quan pha 2](../tong-quan-du-an-pha-2.vi.md). Người phụ trách A/C dùng các quy tắc dưới đây để làm truy vấn ghế, cache, quota và xác minh email. Người phụ trách B dùng cùng hợp đồng để làm thanh toán, nhả ghế, webhook và hoàn tiền.

Các quy tắc nghiệp vụ và ranh giới tích hợp trong tài liệu này được chốt theo yêu cầu của người giao việc. B ghi nhà cung cấp sandbox và ánh xạ giao thức thực tế vào báo cáo B1. Việc chốt thiết kế chưa xác nhận công việc triển khai hoặc kiểm thử đã hoàn thành. Khi thay đổi một quy tắc chung, hai bên cập nhật tài liệu và ca nghiệm thu liên quan trước khi gộp mã.

## 1. Phạm vi và người chịu trách nhiệm

| Chủ việc | Đầu ra chịu trách nhiệm |
| --- | --- |
| A/C | Truy vấn xem và tranh ghế, cache sơ đồ tĩnh, đo trước/sau, rate limit, quota Hold và xác minh email |
| B | Vòng đời booking và nhả ghế, snapshot ghế/giá, attempt thanh toán, webhook, tra cứu, hoàn tiền, adapter sandbox |
| Cùng duyệt | Transaction tạo/dọn Hold, thứ tự khóa, schema liên quan booking/ghế, truy vấn occupancy và OpenAPI tích hợp |

B có thể bắt đầu migration và hợp đồng adapter giả ngay. Việc tích hợp thật cần cổng cho phép tạo checkout VND, xác minh webhook, tra cứu theo mã tham chiếu và hoàn toàn phần. Nhà cung cấp cụ thể cùng quyền sandbox phải được B ghi trong B1 trước khi nghiệm thu BT-01 và BT-09.

## 2. Quy tắc Hold và tiền thanh toán đến muộn

- Hold kéo dài 10 phút từ khi tạo thành công, chứa 1–8 ghế và mỗi khách có tối đa một Hold còn hiệu lực.
- Một booking chỉ được xác nhận khi đang PENDING, thời điểm xác nhận nhỏ hơn expiresAt, suất SCHEDULED còn chưa bắt đầu và toàn bộ ghế của booking vẫn thuộc booking đó.
- Lấy thời điểm hiện tại **sau khi lấy đủ khóa cần thiết cho quyết định xác nhận**, dùng cùng giá trị trong cập nhật có điều kiện. now bằng expiresAt được coi là hết hạn. Thời gian provider báo đã thu được lưu để đối soát.
- Tiền được xác nhận khi Hold đã hết, khách đã bỏ đơn, suất đã hủy hoặc suất đã bắt đầu thì lưu khoản thu và tạo yêu cầu hoàn toàn bộ. Ghế đã được đơn khác giữ vẫn thuộc đơn đó.
- Giá thanh toán lấy từ snapshot ghế/giá của booking, tính tổng bằng số nguyên VND. Client cung cấp booking ID để chọn đơn. Server quyết định amount và currency.
- Redirect về trang kết quả dẫn khách tra trạng thái. Webhook đã xác minh hoặc kết quả tra cứu cổng qua adapter mới quyết định khoản tiền đã thu.

## 3. Trạng thái và điều kiện chuyển

### Booking

| Trạng thái | Ý nghĩa | Đường chuyển |
| --- | --- | --- |
| PENDING | Đơn đang chờ, chỉ giữ ghế khi chưa hết hạn | Sang CONFIRMED khi xác nhận hợp lệ, EXPIRED khi hết Hold, CANCELLED khi bỏ đơn hoặc hủy suất |
| CONFIRMED | Đã xác nhận vé | Sang CANCELLED khi admin hủy suất và tạo yêu cầu hoàn cho khoản đã thu |
| EXPIRED | Hold đã hết, có lịch sử đơn và giá | Khoản thu đến muộn tạo refund, giữ trạng thái booking EXPIRED |
| CANCELLED | Đơn bị bỏ hoặc suất bị hủy | Khoản thu đến muộn tạo refund, giữ trạng thái booking CANCELLED |
| REFUNDED | Trạng thái tương thích cho dữ liệu pha 1 | Đọc được trong dữ liệu cũ. Đơn pha 2 thể hiện kết quả hoàn qua refund riêng |

Chỉ có PENDING còn hạn hoặc CONFIRMED trên suất hợp lệ mới hiển thị chiếm ghế. Việc tính EXPIRED ở API phải đồng bộ với transaction dọn Hold để bản ghi PENDING cũ không chặn khách tạo Hold mới.

### Payment attempt

| Trạng thái | Ý nghĩa |
| --- | --- |
| CREATED | Đã lưu attempt và mã tham chiếu, chuẩn bị gửi cổng |
| PENDING | Cổng ghi nhận giao dịch còn chờ kết quả |
| UNKNOWN | Đã có khả năng gửi sang cổng nhưng mất phản hồi hoặc thông tin mâu thuẫn |
| SUCCEEDED | Cổng đã xác nhận thu đủ số tiền |
| FAILED | Cổng xác nhận giao dịch thất bại cuối cùng |
| EXPIRED | Cổng xác nhận giao dịch hết hạn và không còn khả năng thu |

CREATED/PENDING có thể chuyển sang UNKNOWN khi không rõ kết quả. Kết quả xác thực từ cổng có thể đưa các trạng thái chờ về SUCCEEDED, FAILED hoặc EXPIRED. SUCCEEDED giữ nguyên khi tiền được hoàn, trạng thái refund phản ánh phần hoàn. Webhook cũ không được làm lùi kết quả cuối. Dữ liệu mâu thuẫn cần tra cứu lại cổng.

Một booking có tối đa một attempt ở CREATED/PENDING/UNKNOWN/SUCCEEDED. Chỉ mở attempt tiếp theo khi attempt cũ được cổng xác nhận FAILED hoặc EXPIRED, đồng thời booking còn đủ điều kiện thanh toán. Nếu cổng báo một khoản thu khác ngoài kỳ vọng, lưu dấu vết và đối soát để hoàn khoản dư, không xác nhận thêm vé.

### Refund

| Trạng thái | Ý nghĩa và xử lý |
| --- | --- |
| REQUESTED | Yêu cầu hoàn đã lưu bền vững |
| PROCESSING | Worker đang xử lý hoặc đang đối chiếu kết quả đã gửi |
| SUCCEEDED | Cổng xác nhận đã hoàn toàn bộ |
| FAILED | Lỗi cuối hoặc hết số lần retry, cần người vận hành xử lý |

Một khoản thu chỉ có một refund request toàn phần. Timeout giữ công việc cần đối soát, retry dùng mã hoàn cũ. Lỗi tạm thời được lưu bằng last_error, attempt_count và next_attempt_at. Claim có thời hạn để worker dừng vẫn phục hồi được. Chỉ chuyển sang SUCCEEDED sau khi cổng xác nhận. Mã hoàn ổn định theo refund request trong cả retry tự động lẫn xử lý thủ công.

## 4. Snapshot và dữ liệu chiếm ghế

B triển khai snapshot booking_item lưu booking ID, seat ID, showtime ID và giá chốt. booked_seat tiếp tục biểu diễn quyền chiếm ghế, giữ unique theo showtime_id và seat_id. Khi tạo booking, ghi snapshot, booking và quyền chiếm ghế trong cùng transaction.

Khi bỏ hoặc hết Hold, chuyển trạng thái booking và xóa quyền chiếm ghế trong cùng commit. Khi hủy suất, chuyển các đơn liên quan sang trạng thái phù hợp, nhả quyền chiếm ghế và tạo yêu cầu hoàn cho khoản đã thu. Snapshot vẫn giữ đủ giá và ghế để truy ngược giao dịch.

B rà tất cả đường đang xóa booking trong JpaBookingRepository và ShowtimeEntityRepository. Đổi sang bảo toàn lịch sử cho pha 2. Xóa suất có booking lịch sử trả 409 theo hợp đồng quản trị để giữ dữ liệu đối soát. A cập nhật truy vấn occupancy theo các quy tắc trên, nhận seatIds để thu hẹp đường đọc sau tranh ghế.

Migration backfill snapshot từ booked_seat hiện có. Không thể khôi phục các booking pha 1 đã bị xóa trước migration. Gắn nguồn thanh toán LEGACY_SIMULATED cho booking pha 1 hiện còn để adapter cổng chỉ xử lý khoản thu có mã provider thực tế. Mọi thay đổi dùng migration Flyway mới.

## 5. Transaction và thứ tự khóa

Thứ tự chung là **suất chiếu → tài khoản hoặc hàng quota của tài khoản → booking → payment attempt → refund request**. Luồng chỉ khóa những đối tượng cần dùng và tuân theo thứ tự này. Nếu phải khóa nhiều hàng cùng loại, sắp ID tăng dần. Ghi dòng quyền chiếm ghế theo seat ID tăng dần như baseline.

| Luồng | Phạm vi cần nguyên tử |
| --- | --- |
| Tạo Hold | Kiểm tra suất, khóa tài khoản/quota, dọn Hold lapsed liên quan, kiểm tra quota và một Hold còn hạn, ghi booking/snapshot/ghế/quota |
| Bỏ hoặc hết Hold | Chuyển trạng thái và nhả ghế cùng commit |
| Tạo attempt | Kiểm tra quyền sở hữu, Hold, trạng thái suất và attempt đang tồn tại, ghi attempt/mã tham chiếu rồi commit |
| Ghi kết quả thu | Khử trùng sự kiện, cập nhật attempt và xác nhận vé hoặc tạo refund cùng commit |
| Hủy suất | Khóa suất để tuần tự với tạo/xác nhận, cập nhật đơn, nhả ghế và tạo refund cùng commit |
| Worker hoàn | Claim công việc ngắn, gọi HTTP ngoài transaction, ghi kết quả bằng transaction ngắn |

Dọn Hold lapsed có thể chạm nhiều khách và đơn. B/C rà toàn bộ tập tài nguyên trước khi khóa, tránh lấy account/booking rồi quay lại khóa một suất khác. Retry deadlock phải rollback và chạy transaction mới. Quy tắc này cần test trên PostgreSQL thực tế.

Gọi HTTP tạo checkout, tra cứu, hoàn tiền hoặc gửi email sau khi commit dữ liệu chuẩn bị. Khi cần xác định thứ tự khóa, đọc không khóa để tìm ID rồi lấy khóa theo thứ tự và kiểm tra lại điều kiện. API xem ghế và cache dùng đường đọc phù hợp, không giữ khóa của luồng thanh toán.

## 6. Hợp đồng API cho B

| API | Kết quả |
| --- | --- |
| POST /api/bookings/{id}/payment | CUSTOMER và chủ đơn. Tạo attempt mới trả 201, lấy lại attempt trả 200. Đơn thiếu hoặc của người khác trả 404. Không đủ điều kiện tạo attempt mới trả 409 |
| GET /api/bookings/{id}/payment | Chủ đơn đọc snapshot trạng thái booking, payment và refund. Không có attempt trả 404 với code PAYMENT_NOT_FOUND. Chủ đơn có attempt đọc được sau khi Hold hết |
| POST /api/payments/webhook/{provider} | Route riêng nhận webhook. Kiểm tra chữ ký và dữ liệu theo cổng. ACK theo hợp đồng cổng sau khi xử lý commit hoặc lưu inbox bền vững để worker xử lý |
| POST /api/showtimes/{id}/cancellation | ADMIN hủy suất và tạo công việc hoàn trong DB. Response thể hiện suất đã hủy. Trạng thái hoàn từng khoản đọc qua API trạng thái thanh toán |

Response payment thống nhất các trường bookingId, bookingStatus, attemptId, paymentStatus, amount, currency, checkoutUrl nullable và refund nullable. Refund có refundId, status, amount. B ghi mẫu JSON cùng HTTP code vào OpenAPI trước khi tích hợp client.

Với attempt đã SUCCEEDED, POST trả kết quả hiện có kể cả khi Hold cũ đã hết. Với CREATED/PENDING/UNKNOWN đã tồn tại, trả đúng attempt để tiếp tục tra cứu. Chỉ kiểm tra đủ điều kiện Hold khi tạo mới hoặc xác nhận vé. Email chưa xác minh và quota tạo Hold không chặn việc đọc hoặc xử lý attempt của đơn đã tạo.

## 7. Chống xử lý trùng và đối soát

- Mã tham chiếu được tạo và commit trước lần gọi cổng đầu tiên. POST đồng thời dựa vào unique constraint để chọn một attempt. Sau lỗi unique phải đọc lại trong transaction mới.
- Event được định danh theo provider và event ID hoặc định danh ổn định được ghi trong hợp đồng adapter. Unique event chặn xử lý lại. Hai event khác ID cho cùng khoản thu vẫn phải đi qua cập nhật trạng thái có điều kiện.
- Mỗi sự kiện thu kiểm tra mã giao dịch, mã tham chiếu, tài khoản nhận, số tiền và currency. Sự kiện sai được từ chối hoặc đưa vào đối soát theo hợp đồng cổng.
- Worker đối soát các attempt UNKNOWN/PENDING quá hạn và refund chưa có kết quả chắc chắn. Tra cứu rồi áp dụng qua cùng luồng chuyển trạng thái như webhook.
- Khi có inbox, một event chỉ được đánh dấu xử lý xong cùng commit với tác động nghiệp vụ. Worker lỗi phải nhận lại event chưa hoàn thành.

## 8. Hợp đồng A và C để B tích hợp

A cache sơ đồ ghế tĩnh theo phòng, tính giá theo suất và ghép trạng thái mới từ DB. B giữ snapshot số tiền đã chốt ở thời điểm tạo booking. A đo riêng trước khi bật B/C, bản tích hợp dùng adapter giả cho phép đo chi phí nội bộ.

C dùng cấu hình khởi đầu sau để demo và nghiệm thu. Các ngưỡng là cấu hình có thể điều chỉnh khi có kết quả thử.

| Giới hạn | Giá trị |
| --- | --- |
| Đăng nhập theo email chuẩn hóa | 5 yêu cầu / 5 phút |
| Đăng nhập theo IP | 20 yêu cầu / 5 phút |
| Tạo booking theo khách | 10 yêu cầu / phút |
| Tạo booking theo IP | 60 yêu cầu / phút |
| Hold tạo thành công theo khách | 3 lượt / cửa sổ trượt 30 phút |
| Gửi lại email xác minh | 3 lượt / giờ |
| Token xác minh | Dùng một lần, hạn 30 phút |

Quota chỉ tăng cùng commit tạo Hold thành công. Đơn bị bỏ hoặc hết hạn vẫn tính lượt trong cửa sổ. Request rollback không tiêu lượt. Khách chưa xác minh nhận 403 EMAIL_NOT_VERIFIED khi tạo Hold mới, vượt hạn mức nhận 429 và Retry-After. B tiếp tục kiểm tra chủ đơn khi thanh toán. Khách cũ xác minh trước khi tạo Hold mới, các thao tác được phép với đơn đã tạo tiếp tục dùng theo trạng thái.

## 9. Trình tự B bắt đầu thực hiện

| Mốc | Đầu ra và bước tiếp theo |
| --- | --- |
| B1 | Ghi tên sandbox, thông tin quyền truy cập, hợp đồng tạo/tra cứu/hoàn, cách xác minh webhook và ánh xạ mã lỗi. Tạo adapter giả theo cùng hợp đồng |
| B2 | Migration snapshot/booking/attempt/event/refund, model và mapping. Test nâng cấp dữ liệu pha 1, nhả ghế và giữ lịch sử |
| B3 | API tạo và đọc attempt, kiểm tra chủ đơn, tạo checkout cùng mã ổn định và xử lý timeout |
| B4 | Inbox/webhook, xác nhận hoặc tạo refund khi đến muộn, tra cứu và test cạnh tranh với hủy suất |
| B5 | Worker hoàn tiền có claim phục hồi, retry/đối soát và demo sandbox |

B làm thay đổi transaction tạo/dọn Hold trong PR B2. A/C cùng review ranh giới, truy vấn và thứ tự khóa. Sau khi hợp đồng B2 ổn định, C2 gắn quota vào transaction đó. Nhóm cấp số migration theo thứ tự trên nhánh tích hợp hiện hành, tránh cấp cố định cùng một số ở hai nhánh.

Cập nhật [báo cáo B](B-thanh-toan-hoan-tien/bao-cao-thuc-hien.md) sau mỗi mốc. Người A/C cập nhật báo cáo phần tương ứng. [Bảng theo dõi](04-theo-doi-nghiem-thu.md) giữ trạng thái theo kết quả thực tế.

## 10. Kiểm chứng bắt buộc và điều kiện bàn giao

| Tình huống | Kết quả phải chứng minh | Ca hiện có |
| --- | --- | --- |
| POST đồng thời, mất phản hồi tạo checkout | Một attempt đang có khả năng thu, cùng mã tham chiếu | BT-03, BT-04 |
| Webhook lặp, đảo thứ tự hoặc khác event ID cho cùng khoản thu | Một lần xác nhận, trạng thái cuối không bị lùi | BT-05 |
| Đợi khóa đến đúng thời điểm hết hạn, thu sau Hold hoặc sau khách bỏ đơn | Ghi nhận thu và một refund, quyền ghế của khách khác được giữ | BT-06 |
| Webhook thu đồng thời với hủy suất | Suất CANCELLED, mọi khoản đã thu có một yêu cầu hoàn | BT-07 |
| Worker dừng hoặc mất phản hồi sau khi cổng đã hoàn | Phục hồi claim, tra cứu theo mã cũ, một lần hoàn | BT-08 |
| Nâng cấp dữ liệu cũ và dọn Hold pha 2 | Snapshot còn đủ, legacy không tạo lệnh hoàn thật | BT-02 |
| Giữ ghế qua kiểm tra C rồi thanh toán, nhận lại webhook và hủy suất | Một luồng đầu cuối đúng quyền và đúng khoản thu/hoàn | BT-09, IT-02 |

Dùng đồng hồ test kiểm soát được cho thời hạn. Ca cạnh tranh dùng PostgreSQL và kiểm tra dữ liệu sau khi mọi request kết thúc. Lưu HTTP, snapshot DB, mã cổng và kết quả đối soát đã che thông tin nhạy cảm. Chạy full verify và ArchitectureTest trên commit bàn giao.

Cổng và tài khoản sandbox là thông tin kỹ thuật B phải bổ sung vào B1. Khi chưa có sandbox, adapter giả cho phép làm B2–B4 và test lỗi. B5 cần minh chứng thu/hoàn từ sandbox để đánh dấu hoàn thành. [Bộ ca kiểm thử](05-kich-ban-kiem-thu.md)
