# A · Tối ưu đặt và xem ghế

Áp dụng [quyết định chung A/C và B](../07-quyet-dinh-chung-ac-b.md) khi thay đổi dữ liệu ghế, transaction, quota hoặc trạng thái booking.

Mục tiêu là giảm chi phí đọc sơ đồ ghế và xử lý yêu cầu thua tranh chấp. PostgreSQL tiếp tục quyết định ghế nào được giữ. Các API trọng tâm là `GET /api/showtimes/{id}/seats` và `POST /api/bookings`.

## A1 · Thiết lập phép đo

- Chạy `browse` để tạo tải đọc sơ đồ, `contention` để đo chi phí khi ghế đã bị giữ, `race` để đo tranh ghế trống. Dùng `book` để kiểm tra luồng đặt vé hồi quy trên mốc A với thanh toán pha 1.
- Ghi commit, phiên bản Java/PostgreSQL/k6, CPU/RAM, cấu hình pool, hash seed, mức tải và thời lượng. Dùng database test mới, seed một lần. Chạy baseline và phiên bản cải tiến ít nhất hai lần với tải, warm-up, seed và công cụ giống nhau. Tách kết quả khi cache rỗng với cache đã được làm nóng.
- Ghi p95 từng endpoint, workflow/s, dropped iterations, lỗi ngoài dự kiến và `409` theo lý do. Lấy số lần gọi, tổng thời gian và thời gian trung bình của SQL đọc ghế. Khi cần phân tích, dùng execution plan trên database test và lưu dữ liệu thô. Xem [hướng dẫn load test](../../../loadtest/README.vi.md).
- Giữ tiêu chí một step đạt của baseline. p95 ≤ 200 ms, lỗi ngoài dự kiến ≤ 1%, checks ≥ 99%, không dropped iteration và đạt ≥ 95% tốc độ mục tiêu. Báo cáo riêng throughput cao nhất còn đạt. `409` do tranh ghế là kết quả kỳ vọng ở `race` và `contention`. Xem [báo cáo baseline](../../loadtest-baseline.vi.md).

Bảng dưới là số đo lịch sử của A4 ngày 02/12, giữ để truy nguyên. Kết quả mới nhất: [F5 ngày 11/12](minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md) và [biên bản](minh-chung/2026-12-11-A4-F5-bien-ban.md); ngưỡng đã chốt bên trên không thay đổi.

| Scenario và step | p95 trước / sau | workflow/s trước / sau | SQL mục tiêu calls và ms trước / sau | Minh chứng |
| --- | --- | --- | --- | --- |
| browse · 100 | 13.37–22.71 → 14.55–19.58 ms | 100.02–100.02 → 100.00–100.02 | SQL layout calls 6001.00–6001.00 → 0.00–0.00 | [A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) |
| contention · 100 | 31.09–33.39 → 68.58–69.00 ms | 100.02–100.02 → 100.02–100.02 | SQL layout calls 6002.00–6002.00 → 1.00–1.00; conflict mean ms 0.15–0.16 → 0.07–0.07 | [A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) |
| race · 100 | 53.38–60.04 → 98.25–191.19 ms | 100.00–100.02 → 100.00–100.02 | SQL layout calls 6001.00–6002.00 → 1.00–1.00; conflict mean ms 0.13–0.14 → 0.08–0.08 | [A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) |
| book · 100 | 54.24–110.45 → 134.09–206.04 ms | 100.02–100.02 → 100.00–100.00 | SQL layout calls 6013.00–6013.00 → 0.00–0.00 | [A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) |

Chọn một step chung cho mỗi scenario khi so p95 và một chỉ số chính để duyệt kết quả A2/A3. Ghi ngưỡng cải thiện trước khi chạy bản sau. Nếu chưa vượt nhiễu giữa hai lần baseline, ghi số đo và giữ A4 ở trạng thái Chờ nghiệm thu.

## A2 · Tối ưu truy vấn trên đường tranh ghế

- Trong `BookingEntityRepository`, thêm phép đọc chỉ lấy các ghế chiếm dụng thuộc suất và tập `seatIds` của request. Mỗi request tối đa 8 ghế.
- Trong `JpaBookingRepository`, sau rollback vì `uq_booked_seat_showtime_seat`, gọi phép đọc này để dựng danh sách ghế xung đột. Giữ truy vấn toàn suất cho `JpaSeatOccupancyReader`.
- Xác định ghế chiếm dụng bằng booking đã xác nhận hoặc Hold `PENDING` còn hạn. Khi tích hợp B, các đơn hết hạn, đã hủy hoặc đã hoàn tiền không được tính. Đồng bộ timestamp đánh giá Hold với thời điểm đọc. Ghế đã nhả giữa lúc INSERT thất bại và lúc đọc có thể cho danh sách xung đột rỗng.
- Kiểm tra execution plan với index hiện có trước khi thêm index. Nếu cần index mới, thêm migration Flyway và ghi tác động lên đường ghi.
- Giữ hai ràng buộc `uq_booked_seat_showtime_seat` và `uq_booking_customer_pending`. Một đơn nhiều ghế phải thành công toàn bộ hoặc rollback toàn bộ.

## A3 · Cache sơ đồ ghế tĩnh

Cache theo `auditoriumId` một danh sách bất biến gồm seat ID, hàng, số ghế, nhãn và loại ghế. Đặt giới hạn số phòng và TTL cấu hình được. `ShowtimeService.pricedSeats` dùng danh sách này để tính giá theo `basePrice` của suất. `seatMap` ghép trạng thái ghế đọc từ PostgreSQL tại mỗi request. Cache chỉ dùng sau khi đã xác định phòng/suất hợp lệ theo luồng API.

Đặt cache ở adapter hoặc lớp nối cấu hình để `business` giữ được tính độc lập framework. Khi cập nhật hoặc xóa phòng thành công, vô hiệu hóa khóa sau commit. Khi thêm đường thay đổi sơ đồ, thêm vô hiệu hóa cùng thay đổi đó. Kiểm tra thứ tự ghế, giá Standard/VIP/Couple, trạng thái giữa hai suất cùng phòng và Hold đến đúng hạn. Endpoint đặt vé quyết định bằng transaction DB dù client vừa xem trạng thái AVAILABLE.

## A4 · Nghiệm thu hiệu năng và tính đúng

- Chạy AT-01 đến AT-06. Đính kèm `summary.json`, câu SQL hoặc execution plan đã dùng, báo cáo và `verification.txt` nếu chạy notebook.
- Dùng test PostgreSQL hiện có như `BookingPersistenceTest`, `JpaBookingRepositoryTest` và `ShowtimeApiTest` làm điểm mở rộng. Xác nhận API trả danh sách xung đột đúng và không lưu đơn dở dang.
- Chạy A riêng trên commit trước khi bật B/C. Khi kiểm tra bản tích hợp, seed tài khoản test đã xác minh và báo cáo 429 theo cấu hình C. Dùng adapter thanh toán giả cho phép đo tích hợp để tách chi phí cổng khỏi đường xử lý nội bộ.
