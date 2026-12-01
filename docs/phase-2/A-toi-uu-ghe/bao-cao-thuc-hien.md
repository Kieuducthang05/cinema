# Báo cáo thực hiện A · Tối ưu đặt và xem ghế

Báo cáo ghi những thay đổi thực tế và kết quả đã xác minh. Điền ngày, người thực hiện, commit và liên kết bằng chứng khi cập nhật. Trạng thái tổng hợp nằm trong [bảng theo dõi chung](../04-theo-doi-nghiem-thu.md).

## Thông tin cập nhật

| Trường | Giá trị |
| --- | --- |
| Lần cập nhật gần nhất | 01/12/2026 |
| Người phụ trách | Chủ việc A/C, chạy đo Codex |
| Nhánh hoặc PR | phase2-a |
| Commit được kiểm thử | 188a54cdc8da5433a96de8fcab089a3526cbcd88 cho A2, mốc A1 lưu riêng bên dưới |
| Môi trường và cấu hình | Windows, Java 21, PostgreSQL 17.11, k6 v2.3.0. Chi tiết trong bằng chứng A1 và A2 |

## A1 · Đo baseline

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Verify, 2 lượt baseline browse/contention/race/book, thống kê SQL và telemetry, đối chiếu DB và checksum |
| File, API hoặc dữ liệu đã thay đổi | Thêm loadtest/a1-baseline.mjs, hướng dẫn chạy lại và báo cáo minh chứng |
| Quyết định thiết kế và lý do | Cùng snapshot seed, profile có giới hạn CPU/RAM, chọn tải 100 workflow/giây để so A2/A3. SQL rows/call và calls/workflow là chỉ số chính |
| PR và commit | Nhánh phase2-a, commit ứng dụng được đo 17e6b66 |
| Ca cần đối chiếu | AT-01 |
| Kết quả kiểm thử và ngày chạy | 01/12/2026. 128 test PASS, 37 step, 616.491 request được đo, 18 kiểm tra SQL PASS. Book giữ lại có 100% checks |
| Liên kết bằng chứng | [Báo cáo A1](minh-chung/2026-12-01-A1-baseline.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chờ người phụ trách duyệt mốc so sánh. Ghi nhận dao động p95 trên máy dùng chung. Lỗi offset bộ đo đã sửa và số liệu book cũ đã được thay thế |
| Bước tiếp theo và người nhận | Người phụ trách A/C duyệt AT-01, sau đó dùng mốc SQL để thực hiện A2 |

## A2 · Tối ưu truy vấn tranh ghế

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Truy vấn theo showtimeId và seatIds sau rollback, đọc thời điểm hiện tại, giữ thứ tự lỗi và đồng bộ điều kiện ghế đang bị chiếm |
| File, API hoặc dữ liệu đã thay đổi | BookingEntityRepository, JpaBookingRepository, Clock trong BusinessConfig, 5 test mới và 2 ca được bổ sung, chế độ chọn scenario/container của runner |
| Quyết định thiết kế và lý do | Trả UUID của tập ghế yêu cầu, dùng index unique hiện có, cùng seed/profile A1 và hai lượt tại tải 100 |
| PR và commit | Nhánh phase2-a, mã A2 188a54c |
| Ca cần đối chiếu | AT-02, AT-03 |
| Kết quả kiểm thử và ngày chạy | 01/12/2026. 133 test PASS, 8 step và 36.005 request được đo, 8 đối chiếu SQL PASS. Giảm 89,12% rows/call trong contention, đạt giới hạn p95 tại 100 |
| Liên kết bằng chứng | [Báo cáo A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chủ việc A/C đã nghiệm thu AT-02/AT-03 ngày 01/12/2026 trong chat. Kết quả độ trễ thuộc môi trường đo dùng chung |
| Bước tiếp theo và người nhận | Tiếp theo A3 theo kế hoạch cache sơ đồ tĩnh trên phase2-a |

## A3 · Cache sơ đồ ghế tĩnh

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | AT-04, AT-05 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## A4 · Đo lại và nghiệm thu

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | AT-06 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## Nhật ký thực hiện

Thêm một dòng mỗi lần có thay đổi hoặc kết quả mới. Dùng link đến tệp trong `minh-chung/` nếu cần mô tả chi tiết.

| Ngày | Mã việc | Việc đã làm và kết quả | Người thực hiện | PR hoặc bằng chứng | Việc còn lại |
| --- | --- | --- | --- | --- | --- |
| 01/12/2026 | A1 | Đã chạy verify và hai lượt baseline, đối chiếu 32.995 vé với DB cuối lượt | Codex | [Báo cáo](minh-chung/2026-12-01-A1-baseline.md) | Chờ nghiệm thu AT-01 |
| 01/12/2026 | A2 | Thu hẹp SQL và giữ đúng xung đột, giảm 89,12% rows/call tại tải 100 | Codex | [Báo cáo A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) | Chờ nghiệm thu AT-02/AT-03 |
| 01/12/2026 | A2 | Chủ việc A/C xác nhận nghiệm thu task A2 trong chat | Chủ việc A/C | [Báo cáo A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) | Hoàn thành A2, tiếp theo A3 |
