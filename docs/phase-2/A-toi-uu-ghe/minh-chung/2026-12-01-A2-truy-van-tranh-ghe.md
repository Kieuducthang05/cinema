# Kết quả A2 thu hẹp truy vấn xung đột ghế

Đã thực hiện A2 trên nhánh phase2-a và kiểm thử commit `188a54cdc8da5433a96de8fcab089a3526cbcd88`. Gate Maven verify có 133 test PASS. Hai lượt đo sau thay đổi cùng dùng snapshot đầu vào của A1. AT-02 và AT-03 có bằng chứng thực thi, chủ việc A/C đã xác nhận nghiệm thu công việc ngày 01/12/2026 trong chat.

## Thay đổi đã thực hiện

- BookingEntityRepository thêm findOccupiedSeatIds nhận showtimeId, tập seatIds và thời điểm đọc. SQL lọc tập ghế trước khi trả UUID về ứng dụng.
- JpaBookingRepository gọi truy vấn mới sau khi transaction insert thất bại đã rollback. Danh sách lỗi giữ thứ tự ghế theo request. Clock UTC được tiêm qua cấu hình để đọc hạn Hold tại lúc tra xung đột.
- Cả truy vấn toàn suất và truy vấn xung đột dùng điều kiện CONFIRMED hoặc PENDING còn hạn. Đơn REFUNDED được loại khỏi trạng thái chiếm ghế dù expiresAt còn trong tương lai.
- Tận dụng ràng buộc unique theo showtime_id và seat_id hiện có. Execution plan được lưu để kiểm tra lựa chọn của PostgreSQL.

## Kiểm thử tính đúng

| Ca | Bằng chứng | Kết quả |
| --- | --- | --- |
| AT-02 · Cạnh tranh cùng ghế | BookingPersistenceTest với 10 luồng, hai thứ tự ghế ngược nhau | Một bên thắng, bên thua báo đúng ghế xung đột |
| AT-02 · Đơn nhiều ghế thất bại | losingAMultiSeatBookingRollsBackItsFreeSeatsAndPendingBooking và API test lấy lại ghế trống sau 409 | Booking thua không tồn tại, ghế trống đặt lại được |
| AT-03 · SQL chỉ lấy ghế yêu cầu | conflictQueryReturnsOnlyOccupiedRequestedSeatsOfItsShowtime | Loại ghế ngoài request, ghế trống và suất khác |
| AT-03 · Thứ tự phản hồi | conflictQueriesOnlyRequestedSeatsAndKeepsRequestOrder | Kết quả theo thứ tự request dù DB trả thứ tự khác |
| AT-03 · Hết hạn và hoàn tiền | conflictAndSeatMapQueriesExcludeExpiredAndRefundedButKeepConfirmedSeats | Đúng ranh giới hết hạn, ghế CONFIRMED vẫn SOLD, REFUNDED không chiếm ghế |
| AT-03 · Ghế được nhả trước lần đọc | conflictReadUsesCurrentTimeAndCanReportSeatsAlreadyReleased và SQL sau deletePending | Danh sách xung đột có thể rỗng, timestamp mới được dùng |
| Hồi quy và kiến trúc | Maven verify, API và ArchitectureTest | 133 test, 0 failure, 0 error, 0 skipped |

Các ca đồng thời và rollback chạy với PostgreSQL Testcontainers. Nhánh thời gian và thứ tự kết quả được kiểm tra bằng mock có Clock cố định. Case nhả ghế có thêm phép đọc SQL trên PostgreSQL sau khi xóa Hold.

## Điều kiện phép đo

| Thuộc tính | Giá trị |
| --- | --- |
| Thời gian theo Asia/Bangkok | 01/12/2026 11:41:50 đến 01/12/2026 11:57:39 |
| Kịch bản | contention và race, 2 lượt, warm-up 50 rồi đo 50 và 100 workflow/giây, 60 giây mỗi step |
| Java và Hikari | Java 21, heap 512–1536 MB, ActiveProcessorCount=4, affinity CPU 0–3, Hikari tối đa 10 |
| PostgreSQL và k6 | PostgreSQL 17.11, quota 2 CPU/1536 MB, k6 v2.3.0 trên CPU 4–5 |
| Snapshot đầu vào SHA-256 | `d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77` |
| Commit A1 | `17e6b66ad0bda127113173d917faa91c47b98abc` |
| JAR A2 SHA-256 | `3b56efdb921fdcd5dfe4630ec5f5662d19663d8c6ffca074080b9c61bb42bf04` |

Đã kiểm tra image PostgreSQL, k6, CPU, heap, pool, thời lượng, seed và ID suất của các step trùng với A1. Hai kịch bản này được chọn để kiểm tra trực tiếp đường xung đột A2. A1 có thêm browse/book trước hoặc sau các kịch bản này. Máy dùng chung vẫn có dao động, nên số liệu thời gian được giữ theo từng lượt. Snapshot xuất lại có hash riêng vì bước chuẩn bị quay vòng mật khẩu Admin test và pg_dump sinh lại dump. input-snapshot.json ghi checksum của snapshot đầu vào đã phục hồi.

## Đối chiếu tại 100 workflow mỗi giây

| Lượt | Scenario | Rows/call A1 → A2 | Giảm dòng trả về | Mean SQL ms A1 → A2 | P95 ms A1 → A2 | P95 giới hạn ms |
| --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | 9.187 → 1.000 | 89.12% | 0.1501 → 0.0592 | 33.39 → 26.82 | 36.73 |
| run-1 | race | 1.036 → 1.000 | 3.44% | 0.1282 → 0.0742 | 60.04 → 36.48 | 66.04 |
| run-2 | contention | 9.187 → 1.000 | 89.12% | 0.1559 → 0.0631 | 31.09 → 28.97 | 36.73 |
| run-2 | race | 1.047 → 0.999 | 4.55% | 0.1411 → 0.0721 | 53.38 → 28.82 | 66.04 |

Rows/call là số dòng SQL trả về cho ứng dụng. Calls và thời gian được lấy từ pg_stat_statements cho từng step. P95 lấy từ HTTP phase:load. Mục tiêu A2 là giảm ít nhất 80% rows/call trong contention, cùng guardrail p95 tối đa 110% giá trị cao nhất của hai lượt A1 ở cùng tải. Kết quả đạt các tiêu chí này trong hai lượt đã đo.

## Tất cả step A2

| Lượt | Scenario | Tải mục tiêu | Đạt workflow/s | P95 ms | Lỗi ngoài kỳ vọng | Dropped | Kiểm tra SQL |
| --- | --- | --- | --- | --- | --- | --- | --- |
| run-1 | contention | 50 | 50.00 | 35.07 | 0% | 0 | PASS |
| run-1 | contention | 100 | 100.00 | 26.82 | 0% | 0 | PASS |
| run-1 | race | 50 | 50.02 | 52.56 | 0% | 0 | PASS |
| run-1 | race | 100 | 100.02 | 36.48 | 0% | 0 | PASS |
| run-2 | contention | 50 | 50.02 | 35.48 | 0% | 0 | PASS |
| run-2 | contention | 100 | 100.02 | 28.97 | 0% | 0 | PASS |
| run-2 | race | 50 | 50.00 | 42.22 | 0% | 0 | PASS |
| run-2 | race | 100 | 100.02 | 28.82 | 0% | 0 | PASS |

Tổng cộng 8 step đo, 36.005 request phase:load, 100% checks, 0 lỗi HTTP ngoài kỳ vọng và 0 dropped. Tám phép đối chiếu PostgreSQL khớp số ghế với số đơn tạo trừ số đơn bỏ, mọi 409 được phân loại và không có nhóm ghế trùng. Throughput contention/race bao gồm lượt thử trả 409 hợp lệ.

## Bằng chứng và tích hợp

Execution plan truy vấn mới dùng uq_booked_seat_showtime_seat rồi booking_pkey. Trong mẫu chẩn đoán cùng suất và thời điểm, truy vấn toàn suất trả 10 dòng, truy vấn một ghế trả 1 dòng. Kịch bản race lượt 2 cũng ghi nhận một phản hồi xung đột rỗng hợp lệ khi ghế đã được nhả trước lúc đọc lại. Đối soát DB cuối lượt khớp 30 booking và 30 dòng ghế còn giữ từ contention, không có nhóm ghế trùng.

Dữ liệu thô ở `loadtest/results/a1/2026-12-01T04-41-50-378Z`. Gói bằng chứng có environment.json, comparison.json, summary.json, statements.csv, telemetry.json, verification.json, log verify và manifest SHA-256. Execution plan được lấy sau các lượt đo để xem đường truy cập, số liệu thời gian baseline ở bảng dùng thống kê trong step.

B cần giữ cùng quy tắc trạng thái ghế khi mở rộng vòng đời booking. Clock UTC được khai báo tại BusinessConfig, adapter xung đột đã dùng Clock này. [Báo cáo thực hiện A](../bao-cao-thuc-hien.md) và [quyết định chung](../../07-quyet-dinh-chung-ac-b.md) tiếp tục là nơi phối hợp.

Chủ việc A/C đã chốt nghiệm thu AT-02, AT-03 và kết quả A2 ngày 01/12/2026 trong chat. Trạng thái công việc là Hoàn thành. Tiếp theo là A3 cache sơ đồ ghế tĩnh trên phase2-a.
